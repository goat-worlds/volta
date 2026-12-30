import { Link } from 'react-router-dom'
import { useStore } from '../../store/StoreContext'
import { Card, EmptyState, PageTitle, StatusBadge } from '../../components/ui'
import { estOuverte, rapportDe } from '../../lib/inspections'
import type { Inspection } from '../../store/types'

const INSPECTION_LABEL = {
  ASSIGNED: 'À inspecter',
  IN_PROGRESS: 'En cours',
  DONE: 'Rapport envoyé',
  CANCELLED: 'Annulée',
} as const

export default function TechnicalMissions() {
  const { inspections, equipment, reports, users, currentUser } = useStore()
  const mine = inspections.filter((i) => i.technicalTeamId === currentUser?.id && i.status !== 'CANCELLED')

  const aFaire = mine.filter(estOuverte)
  const envoyees = mine
    .filter((i) => i.status === 'DONE')
    .sort((a, b) => (b.reference ?? '').localeCompare(a.reference ?? '', 'fr', { numeric: true }))

  const carte = (i: Inspection) => {
    const eq = equipment.find((e) => e.id === i.equipmentId)
    const rapport = rapportDe(i, reports)
    const supplier = users.find((u) => u.id === eq?.supplierId)
    return (
      <Card key={i.id} className="flex flex-col gap-4 p-4 sm:flex-row sm:items-center">
        <img loading="lazy" src={eq?.photos[0] || '/images/placeholders/equipment.svg'} alt={eq?.name} className="h-20 w-32 rounded-lg object-cover" />
        <div className="flex-1">
          <div className="flex flex-wrap items-center gap-2">
            <span className="font-semibold">{eq?.name}</span>
            {eq && <StatusBadge status={eq.status} />}
            <span className="rounded-full bg-slate-100 px-2.5 py-0.5 text-xs font-medium text-slate-600">
              {INSPECTION_LABEL[i.status]}
            </span>
          </div>
          <div className="mt-1 text-xs text-slate-500">
            {eq?.location ? `Lieu : ${eq.location} · ` : ''}{supplier?.company ? `Propriétaire : ${supplier.company} · ` : ''}Assignée le {i.assignedAt}
            {rapport ? ` · Rapport transmis le ${rapport.submittedAt}` : ''}
          </div>
        </div>
        <Link
          to={`/technical/inspection/${i.id}`}
          className="rounded-lg bg-emerald-600 px-4 py-2 text-sm font-semibold text-white hover:bg-emerald-700"
        >
          {i.status === 'DONE' ? 'Voir le rapport' : 'Ouvrir l\'inspection'}
        </Link>
      </Card>
    )
  }

  return (
    <div>
      <PageTitle title="Missions" subtitle="Les vérifications confiées par VOLTA et vos rapports envoyés." />
      <h2 className="mb-3 font-bold text-acier-900">À faire ({aFaire.length})</h2>
      {aFaire.length === 0 ? (
        <EmptyState title="Aucune mission en attente" subtitle="Les missions assignées par VOLTA apparaîtront ici." />
      ) : (
        <div className="grid gap-4">{aFaire.map(carte)}</div>
      )}
      <h2 className="mb-1 mt-8 font-bold text-acier-900">Historique des rapports ({envoyees.length})</h2>
      <p className="mb-3 text-sm text-slate-500">Un rapport envoyé se relit, il ne se modifie plus.</p>
      {envoyees.length === 0 ? (
        <EmptyState title="Aucun rapport envoyé" subtitle="Vos rapports resteront consultables ici." />
      ) : (
        <div className="grid gap-4">{envoyees.map(carte)}</div>
      )}
    </div>
  )
}
