import type { AdminRequestView } from '../services/requests'

export interface FiltreDemandes {
  texte: string
  annee: string
  du: string
  au: string
}

export const SANS_FILTRE: FiltreDemandes = { texte: '', annee: '', du: '', au: '' }

export const filtreActif = (f: FiltreDemandes) => Boolean(f.texte.trim() || f.annee || f.du || f.au)

const plier = (s?: string | null) =>
  (s ?? '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase()
const serrer = (s?: string | null) => plier(s).replace(/[^a-z0-9]/g, '')

/** « DEM-26-0028 », « dem 28 », « 0028 » ou « 28 » désignent le même dossier. */
function parReference(reference: string, texte: string): boolean {
  const saisi = serrer(texte)
  if (/^dem\d*$/.test(saisi) && serrer(reference).startsWith(saisi)) return true
  const m = /^(?:dem\W*)?(?:(\d{2})\W+)?(\d{1,4})$/.exec(plier(texte).trim())
  if (!m) return false
  const [, an = '', numero = ''] = reference.split('-')
  return numero.includes(m[2]) && (!m[1] || an === m[1])
}

/** Les dates sont celles du dépôt ; Abidjan vit à l'heure UTC, celle du serveur. */
export function filtrerDemandes(demandes: AdminRequestView[], f: FiltreDemandes): AdminRequestView[] {
  const mots = plier(f.texte).split(/\s+/).filter(Boolean)
  const chiffres = f.texte.replace(/\D/g, '')
  // Bornes saisies à l'envers : l'intention est claire, on les remet dans l'ordre.
  const [du, au] = f.du && f.au && f.du > f.au ? [f.au, f.du] : [f.du, f.au]
  return demandes.filter((r) => {
    const jour = r.createdAt.slice(0, 10)
    if (f.annee && !jour.startsWith(f.annee)) return false
    if ((du && jour < du) || (au && jour > au)) return false
    if (mots.length === 0 || parReference(r.reference, f.texte)) return true
    if (/^[\d\s+.-]+$/.test(f.texte) && chiffres.length >= 5) return serrer(r.contact.phone).includes(chiffres)
    const fiche = plier([r.subject, r.contact.name, r.contact.company, r.contact.email].join(' '))
    return mots.every((m) => fiche.includes(m))
  })
}

export const anneesDe = (demandes: AdminRequestView[]) =>
  [...new Set(demandes.map((r) => r.createdAt.slice(0, 4)))].sort().reverse()
