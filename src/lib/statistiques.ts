import type { AdminRequestView } from '../services/requests'
import type { PurchaseRequest } from '../store/types'
import type { IntentId, RequestStatus } from '../types/domain'

/**
 * Les chiffres de l'espace Statistiques, calculés sur les vrais dossiers.
 *
 * Demandes du site et commandes Volta Market sont ramenées à une même ligne :
 * les tuiles, les graphiques et l'export lisent tous ces lignes-là, si bien
 * qu'un total affiché en haut se retrouve toujours en bas.
 */
export interface LigneStat {
  reference: string
  /** Jour de dépôt, AAAA-MM-JJ. */
  jour: string
  service: string
  etape: Etape
  ville: string
  engin: string
  /** Le client a commandé, et la commande n'a pas été annulée. */
  commande: boolean
  /** Montant de la commande en FCFA ; 0 tant que rien n'est commandé. */
  montant: number
}

export const ETAPES = [
  'Reçue', 'En traitement', 'Prix envoyé', 'Confirmée', 'En cours', 'Terminée', 'Clôturée sans suite',
] as const
export type Etape = (typeof ETAPES)[number]

const ETAPE_DEMANDE: Partial<Record<RequestStatus, Etape>> = {
  RECEIVED: 'Reçue',
  QUALIFYING: 'En traitement',
  SEARCHING: 'En traitement',
  QUOTE_DRAFT: 'En traitement',
  QUOTE_SENT: 'Prix envoyé',
  VALIDATED: 'Confirmée',
  MATCHED: 'Confirmée',
  MISSION: 'En cours',
  DONE: 'Terminée',
  CLOSED: 'Clôturée sans suite',
}

const ETAPE_ACHAT: Record<PurchaseRequest['status'], Etape> = {
  RECEIVED: 'Reçue',
  QUALIFYING: 'En traitement',
  AVAILABILITY_CHECK: 'En traitement',
  COMMERCIAL_REVIEW: 'En traitement',
  OFFER: 'Prix envoyé',
  NEGOTIATION: 'Prix envoyé',
  VALIDATED: 'Confirmée',
  SOLD: 'En cours',
  DELIVERED: 'Terminée',
  CLOSED: 'Clôturée sans suite',
}

/** Libellés courts : ceux de l'accueil sont des phrases, illisibles sur un axe. */
const SERVICE: Partial<Record<IntentId, string>> = {
  RENT_EQUIPMENT: 'Location d’engin',
  FLEET_NEED: 'Flotte pour projet',
  BUILD_BASE_LIFE: 'Projet de construction',
  BUY_PARTS: 'Pièces de rechange',
  MAINTAIN_EQUIPMENT: 'Maintenance',
  FIND_TECHNICIAN: 'Techniciens et opérateurs',
  TRAIN_TEAM: 'Formation',
  BUY_EQUIPMENT: 'Achat d’engin',
  OFFER_EQUIPMENT: 'Mise en location',
  JOIN_TECHNICAL_TEAM: 'Candidature',
  LIST_CATALOG: 'Catalogue entreprise',
  BECOME_GOLD: 'Partenaire Gold',
  GROW_SALES: 'Développement des ventes',
}

/** « ABIDJAN », « abidjan » et « Abidjan, Côte d'Ivoire » sont la même ville. */
export function nomVille(brut: string | null | undefined): string {
  const v = (brut ?? '').split(',')[0].trim().replace(/\s+/g, ' ')
  if (!v) return 'Non précisée'
  return v.toLocaleLowerCase('fr').replace(/(^|[\s-])(\p{L})/gu, (_m, a: string, b: string) => a + b.toLocaleUpperCase('fr'))
}

export function lignesStat(demandes: AdminRequestView[], achats: PurchaseRequest[]): LigneStat[] {
  const lignes: LigneStat[] = []
  for (const r of demandes) {
    // Code jamais saisi : la demande n'est jamais arrivée chez VOLTA.
    const etape = ETAPE_DEMANDE[r.status]
    if (!etape) continue
    const commande = r.status !== 'CLOSED' && (Boolean(r.orderedAt) || r.status === 'MISSION' || r.status === 'DONE')
    lignes.push({
      reference: r.reference,
      jour: r.createdAt.slice(0, 10),
      service: SERVICE[r.intent] ?? 'Autre',
      etape,
      ville: nomVille(r.location || r.contact?.city),
      engin: r.payload?.equipmentName?.trim() ?? '',
      commande,
      montant: commande ? (r.pricing?.total ?? r.offerAmount ?? 0) : 0,
    })
  }
  for (const p of achats) {
    const etape = ETAPE_ACHAT[p.status] ?? 'En traitement'
    const commande = etape === 'Confirmée' || etape === 'En cours' || etape === 'Terminée'
    lignes.push({
      reference: p.reference,
      jour: p.createdAt.slice(0, 10),
      service: 'Volta Market',
      etape,
      ville: nomVille(p.contactCity),
      engin: p.listingTitle?.trim() ?? '',
      commande,
      montant: commande ? (p.offerAmount ?? 0) : 0,
    })
  }
  return lignes.sort((a, b) => b.jour.localeCompare(a.jour))
}

const JOUR_MS = 86_400_000
const versJour = (ms: number) => new Date(ms).toISOString().slice(0, 10)
const versMs = (jour: string) => Date.parse(`${jour}T00:00:00Z`)
/** La Côte d'Ivoire est à l'heure UTC : le jour UTC est le jour local. */
export const aujourdhui = () => versJour(Date.now())
export const reculer = (jour: string, n: number) => versJour(versMs(jour) - n * JOUR_MS)

export interface Point {
  cle: string
  /** Libellé court, sous l'axe. */
  court: string
  /** Libellé complet, dans l'infobulle et le tableau. */
  long: string
  valeur: number
}

const fmt = (jour: string, o: Intl.DateTimeFormatOptions) =>
  new Date(versMs(jour)).toLocaleDateString('fr-FR', { timeZone: 'UTC', ...o })

/**
 * Une série continue du premier au dernier jour, vides compris : un jour sans
 * demande est une information. Le pas grandit avec la durée affichée.
 */
export function serie(lignes: LigneStat[], debut: string, fin: string, valeur: (l: LigneStat) => number): Point[] {
  const jours = Math.round((versMs(fin) - versMs(debut)) / JOUR_MS) + 1
  const pas = jours <= 31 ? 'jour' : jours <= 120 ? 'semaine' : 'mois'
  const cleDe = (jour: string) => {
    if (pas === 'jour') return jour
    if (pas === 'mois') return jour.slice(0, 7) + '-01'
    return reculer(jour, (new Date(versMs(jour)).getUTCDay() + 6) % 7)
  }
  const points = new Map<string, Point>()
  for (let i = 0; i < jours; i++) {
    const cle = cleDe(reculer(debut, -i))
    if (points.has(cle)) continue
    points.set(cle, {
      cle,
      court: pas === 'mois' ? fmt(cle, { month: 'short', year: '2-digit' }) : fmt(cle, { day: 'numeric', month: 'short' }),
      long:
        pas === 'mois'
          ? fmt(cle, { month: 'long', year: 'numeric' })
          : (pas === 'semaine' ? 'Semaine du ' : '') + fmt(cle, { day: 'numeric', month: 'long', year: 'numeric' }),
      valeur: 0,
    })
  }
  for (const l of lignes) {
    const p = points.get(cleDe(l.jour))
    if (p) p.valeur += valeur(l)
  }
  return [...points.values()]
}

export interface Part {
  nom: string
  valeur: number
}

/** Compte par nom, du plus grand au plus petit ; au-delà de `max`, le reste devient « Autres ». */
export function repartition(noms: string[], max = 8): Part[] {
  const compte = new Map<string, number>()
  for (const n of noms) compte.set(n, (compte.get(n) ?? 0) + 1)
  const parts = [...compte].map(([nom, valeur]) => ({ nom, valeur }))
    .sort((a, b) => b.valeur - a.valeur || a.nom.localeCompare(b.nom, 'fr'))
  if (parts.length <= max) return parts
  const reste = parts.slice(max - 1).reduce((s, p) => s + p.valeur, 0)
  return [...parts.slice(0, max - 1), { nom: 'Autres', valeur: reste }]
}

/**
 * Le fichier d'analyse. Point-virgule et BOM : Excel en français l'ouvre sans
 * réglage. Aucune coordonnée de client : un fichier d'analyse circule.
 */
export function csv(lignes: LigneStat[]): string {
  const cellule = (v: string | number) => {
    let t = String(v)
    // Un texte saisi par un visiteur ne doit pas devenir une formule.
    if (typeof v === 'string' && /^[=+\-@\t\r]/.test(t)) t = `'${t}`
    return /[;"\n\r]/.test(t) ? `"${t.replace(/"/g, '""')}"` : t
  }
  const tete = ['Référence', 'Date', 'Service', 'Étape', 'Ville', 'Engin', 'Commandée', 'Montant FCFA']
  const corps = lignes.map((l) => [
    l.reference, l.jour, l.service, l.etape, l.ville, l.engin, l.commande ? 'oui' : 'non', l.montant,
  ])
  return '\uFEFF' + [tete, ...corps].map((r) => r.map(cellule).join(';')).join('\r\n')
}
