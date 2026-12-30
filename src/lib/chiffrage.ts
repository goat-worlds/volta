/**
 * Le calcul d'une proposition, préparé depuis la demande.
 *
 * Quantités, durée et prix catalogue sont déjà connus : celui qui chiffre les
 * vérifie au lieu de les recopier. Le détail produit ici est le texte que
 * lisent ensuite le client, l'expression du besoin et le contrat.
 */
import type { AdminRequestView } from '../services/requests'
import type { Category, Equipment } from '../store/types'
import { estPorteChar } from './porteChar'

/** Une journée de chantier, la même que pour les commandes du catalogue. */
export const HEURES_PAR_JOUR = 8

const JOURS_PAR_UNITE = { jours: 1, semaines: 7, mois: 30 } as const
export type UniteDuree = keyof typeof JOURS_PAR_UNITE

/** « 5 mois », « 12mois », « 2 semaine », « 1 an » : le nombre et son unité, ou null. */
export function lireDuree(texte: string | undefined): { n: number; unite: UniteDuree } | null {
  const m = /(\d+)\s*(jour|semaine|mois)/i.exec(texte ?? '')
  if (!m) {
    const ans = /(\d+)\s*ans?(?![a-zà-ÿ])/i.exec(texte ?? '')
    return ans ? { n: Number(ans[1]) * 12, unite: 'mois' } : null
  }
  const u = m[2].toLowerCase()
  return { n: Number(m[1]), unite: u === 'jour' ? 'jours' : u === 'semaine' ? 'semaines' : 'mois' }
}

/** « Pelle hydraulique;Grue », ou « 2 Pelle hydraulique;1 Grue » dans les demandes de fin décembre 2026. */
export function lireCompteurs(texte: string | undefined): { n: number; label: string }[] {
  return (texte ?? '').split(';').filter(Boolean).map((x) => {
    const m = /^(\d+) (.+)$/.exec(x)
    return m ? { n: Number(m[1]), label: m[2] } : { n: 1, label: x }
  })
}

/** Le nombre de jours : période du formulaire bornes incluses, sinon durée annoncée, sinon 1. */
export function joursDe(p: Record<string, string>): number {
  const debut = Date.parse(p.startDate ?? '')
  const fin = Date.parse(p.endDate ?? '')
  if (!Number.isNaN(debut) && !Number.isNaN(fin) && fin >= debut) {
    return Math.round((fin - debut) / 86_400_000) + 1
  }
  const d = lireDuree(p.duration) ?? lireDuree(p.duree)
  return d ? Math.max(1, d.n * JOURS_PAR_UNITE[d.unite]) : 1
}

export type UnitePrix = 'heure' | 'km' | 'jour' | 'unité' | 'personne' | 'forfait'

export interface Ligne {
  label: string
  quantite: string
  prix: string
  unite: UnitePrix
  /** Kilomètres du trajet, pour un prix au km. */
  km?: string
  /** D'où vient le prix prérempli ; absent s'il est à saisir. */
  source?: string
  /** Peut rester sans prix : elle n'est alors pas facturée. */
  facultative?: boolean
}

const racine = (s: string) =>
  s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().trim().split(/\s+/)[0]?.replace(/s$/, '') ?? ''

/**
 * « 2 pelles, 3 camions bennes » : la quantité écrite pour cet engin, sinon null.
 * Seul le premier mot est comparé ; ce qui n'est pas reconnu reste à 1, à
 * corriger par celui qui chiffre.
 */
export function quantiteEcrite(label: string, texte: string | undefined): number | null {
  const mot = racine(label)
  if (!mot) return null
  for (const [, n, suite] of (texte ?? '').matchAll(/(\d+)\s*(?:x\s+)?(\p{L}+)/gu)) {
    if (racine(suite) === mot && Number(n) > 0) return Number(n)
  }
  return null
}

/** Le prix à l'heure le plus bas du catalogue pour cet engin ou sa famille. */
function prixCatalogue(label: string, equipment: Equipment[], categories: Category[]) {
  const mot = racine(label)
  if (!mot) return null
  const famille = new Set(categories.filter((c) => racine(c.name) === mot).map((c) => c.id))
  const trouves = equipment
    .filter((e) => e.status === 'PUBLISHED' && e.pricePerDay > 0)
    .filter((e) => famille.has(e.categoryId) || (e.model && label.toLowerCase().includes(e.model.toLowerCase())))
    .sort((a, b) => a.pricePerDay - b.pricePerDay)
  return trouves[0] ?? null
}

export function lignesDe(r: AdminRequestView, equipment: Equipment[], categories: Category[]): Ligne[] {
  const p = r.payload
  const engin = (label: string, n: number): Ligne => {
    const e = prixCatalogue(label, equipment, categories)
    return {
      label, quantite: String(n), unite: racine(label) === 'porte-char' || estPorteChar(e?.categoryId) ? 'km' : 'heure',
      prix: e ? String(e.pricePerDay) : '',
      source: e ? `Prix catalogue : ${e.name}` : undefined,
    }
  }
  const n = (v: string | undefined) => String(Math.max(1, Number(v) || 1))
  switch (r.intent) {
    case 'RENT_EQUIPMENT':
      return [engin(p.equipmentType || r.subject, Number(p.quantity) || 1)]
    case 'FLEET_NEED':
      return lireCompteurs(p.engins).map((x) => {
        const label = x.label === 'Autres équipements' ? p.autresEngins || x.label : x.label
        return engin(label, quantiteEcrite(label, p.quantites) ?? x.n)
      })
    case 'FIND_TECHNICIAN':
      return [{ label: p.trade || 'Technicien', quantite: n(p.quantity), prix: '', unite: 'jour' }]
    case 'MAINTAIN_EQUIPMENT':
      return [
        { label: 'Main d’œuvre et déplacement', quantite: '1', prix: '', unite: 'forfait' },
        { label: 'Pièces', quantite: '1', prix: '', unite: 'forfait', facultative: true },
      ]
    case 'BUY_PARTS':
      return [{ label: p.partName || 'Pièce', quantite: n(p.quantity), prix: '', unite: 'unité' }]
    case 'TRAIN_TEAM':
      return [{ label: `Formation ${p.domaineAutre || p.domaine || ''}`.trim(), quantite: n(p.headcount), prix: '', unite: 'personne' }]
    case 'BUILD_BASE_LIFE':
      return [{ label: `Projet : ${p.projectTypeAutre || p.projectType || 'construction'}`, quantite: '1', prix: '', unite: 'forfait' }]
    default:
      return [{ label: r.subject, quantite: '1', prix: '', unite: 'forfait' }]
  }
}

export const compteEnJours = (l: Ligne) => l.unite === 'heure' || l.unite === 'jour'

export function totalLigne(l: Ligne, jours: number): number {
  const duree = l.unite === 'heure' ? HEURES_PAR_JOUR * jours : l.unite === 'jour' ? jours : l.unite === 'km' ? Number(l.km) || 0 : 1
  return (Number(l.quantite) || 0) * (Number(l.prix) || 0) * duree
}

const fcfa = (x: number) => `${Math.round(x).toLocaleString('fr-FR').replace(/\s/g, ' ')} FCFA`

/** Le calcul en clair, une ligne par poste facturé. */
export function detailDe(lignes: Ligne[], jours: number, frais: number): string {
  const j = `${jours} jour${jours > 1 ? 's' : ''}`
  const out = lignes.filter((l) => totalLigne(l, jours) > 0).map((l) => {
    const duree = l.unite === 'heure' ? ` × ${HEURES_PAR_JOUR} h × ${j}` : l.unite === 'jour' ? ` × ${j}` : l.unite === 'km' ? ` × ${l.km} km` : ''
    const par = l.unite === 'forfait' ? '' : `/${l.unite}`
    const q = l.unite === 'forfait' ? '' : `${l.quantite} × `
    const calcul = l.unite === 'forfait' ? '' : `${fcfa(Number(l.prix))}${par}${duree} = `
    return `${q}${l.label} : ${calcul}${fcfa(totalLigne(l, jours))}`
  })
  if (frais > 0) out.push(`Transport et autres frais : ${fcfa(frais)}`)
  return out.join('\n')
}
