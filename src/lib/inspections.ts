import type { Inspection, Report, User } from '../store/types'

/** La dernière inspection d'un engin, par numéro : c'est elle qui fait foi après des corrections. */
export function derniereInspection(inspections: Inspection[], equipmentId: string): Inspection | undefined {
  return inspections
    .filter((i) => i.equipmentId === equipmentId && i.status !== 'CANCELLED')
    .sort((a, b) => (b.reference ?? '').localeCompare(a.reference ?? '', 'fr', { numeric: true }))[0]
}

/** Le rapport de cette inspection ; aucun tant qu'elle n'est pas transmise. */
export function rapportDe(inspection: Inspection | undefined, reports: Report[]): Report | undefined {
  return inspection && reports.find((r) => r.inspectionId === inspection.id)
}

export const estOuverte = (i: Inspection) => i.status === 'ASSIGNED' || i.status === 'IN_PROGRESS'

/** Le nom d'abord : deux techniciens peuvent porter la même société. */
export const nomTechnicien = (u: User | undefined) =>
  u ? [u.name, u.company].filter(Boolean).join(' — ') : '—'
