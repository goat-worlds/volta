/**
 * Le porte-char se loue au kilomètre ; tous les autres engins, à l'heure.
 *
 * Même règle que le serveur (domain/TarifPorteChar.java), qui recalcule et
 * fige le prix : ce qui s'affiche ici est ce qui sera payé.
 */
import { normaliserVille } from './villes'

export const CATEGORIE_PORTE_CHAR = 'c-porte-char'
/** Tarif proposé à la création d'un porte-char, en FCFA par km. */
export const TARIF_KM_DEFAUT = 2300
export const MINIMUM_HORS_ABIDJAN = 250_000
export const KM_MAX = 5000

export const estPorteChar = (categoryId: string | null | undefined) => categoryId === CATEGORIE_PORTE_CHAR
/** L'unité du prix affiché : « km » ou « heure ». */
export const uniteDuPrix = (categoryId: string | null | undefined) => (estPorteChar(categoryId) ? 'km' : 'heure')

/**
 * Le prix et le minimum après un changement de catégorie : 2 300 F proposés
 * pour un porte-char, retirés si l'on choisit finalement un autre engin.
 */
export function prixApresCategorie<T extends { categoryId: string; pricePerDay: string; priceFloor: string }>(f: T, categoryId: string): T {
  const defaut = String(TARIF_KM_DEFAUT)
  if (estPorteChar(categoryId) === estPorteChar(f.categoryId)) return { ...f, categoryId }
  return estPorteChar(categoryId)
    ? { ...f, categoryId, pricePerDay: defaut, priceFloor: defaut }
    : { ...f, categoryId, pricePerDay: '', priceFloor: '' }
}

const COMMUNES = new Set([
  'abobo', 'adjame', 'attecoube', 'cocody', 'koumassi', 'marcory', 'plateau', 'port bouet', 'treichville', 'yopougon',
])

export function dansAbidjan(lieu: string): boolean {
  const cle = normaliserVille(lieu)
  return cle === 'abidjan' || cle.startsWith('abidjan ') || cle.endsWith(' abidjan') || COMMUNES.has(cle)
}

/** Nul tant que le trajet n'est pas complet. */
export function prixTransport(tarif: number, km: number, quantite: number, depart: string, arrivee: string) {
  if (!Number.isInteger(km) || km < 1 || km > KM_MAX || !depart.trim() || !arrivee.trim()) return null
  const sousTotal = tarif * km * quantite
  const horsAbidjan = !dansAbidjan(depart) || !dansAbidjan(arrivee)
  const frais = horsAbidjan ? Math.max(0, MINIMUM_HORS_ABIDJAN * quantite - sousTotal) : 0
  return { sousTotal, frais, total: sousTotal + frais }
}
