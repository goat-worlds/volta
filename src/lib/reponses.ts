import { fmtDay } from '../components/ui'
import type { AdminRequestView } from '../services/requests'
import { journeyFor } from './journeys'

/** Champs retirés des formulaires, encore présents dans les demandes déjà déposées. */
const ANCIENS: Record<string, string> = {
  category: 'Catégorie', urgency: 'Urgence', duree: 'Durée',
  villeDepart: 'Départ', villeArrivee: 'Arrivée', km: 'Kilomètres',
  duration: 'Durée', quantity: 'Quantité', hours: 'Heures', equipmentName: 'Engin', message: 'Message',
}

/** Réponses du formulaire, hors coordonnées (montrées à part) et fichiers (en pièces jointes). */
export function reponsesDe(request: AdminRequestView): [string, string][] {
  const champs = new Map(journeyFor(request.intent)?.steps.flatMap((s) => s.fields).map((f) => [f.name, f]) ?? [])
  return Object.entries(request.payload)
    // Le nom de l'engin suffit quand il est là ; son identifiant interne ne s'affiche pas.
    .filter(([key]) => !(key === 'equipmentId' && request.payload.equipmentName))
    .filter(([key, value]) => value && !key.startsWith('contact') && champs.get(key)?.kind !== 'file')
    .map(([key, value]) => [
      champs.get(key)?.label ?? ANCIENS[key] ?? key,
      champs.get(key)?.kind === 'date' ? fmtDay(value) : value.replaceAll(';', ', '),
    ])
}
