import { useState } from 'react'
import { Link } from 'react-router-dom'
import { ClipboardCheck, Gavel, Inbox, UserCheck, UserPlus } from 'lucide-react'
import { useStore } from '../../store/StoreContext'
import { Card, EmptyState, PageTitle, StatusBadge } from '../../components/ui'
import { derniereInspection, estOuverte, nomTechnicien, rapportDe } from '../../lib/inspections'
import { useToast } from '../../components/feedback/Toaster'

const LABEL = { ASSIGNED: 'Assignée', IN_PROGRESS: 'En cours', DONE: 'Terminée', CANCELLED: 'Annulée' } as const

/**
 * Le poste de pilotage des vérifications.
 *
 * L'écran se contentait de lister les inspections déjà créées et renvoyait
 * l'administrateur vers la page Engins pour agir — il fallait y filtrer par
 * statut puis ouvrir chaque fiche. Or c'est ici que la question se pose :
 * qu'est-ce qui attend une équipe, qu'est-ce qui tourne, qu'est-ce qui attend
 * ma décision. Les trois files sont donc réunies, et l'assignation se fait sur
 * place.
 */
export default function AdminInspections() {
  const { inspections, equipment, users, reports, assignInspection, reassignInspection } = useStore()
  const [teamByEquipment, setTeamByEquipment] = useState<Record<string, string>>({})
  const [busy, setBusy] = useState<string | null>(null)
  const toast = useToast()

  const technicalTeams = users.filter((u) => u.role === 'TECHNICAL' && !u.suspendedAt)
  const awaiting = equipment.filter((e) => e.status === 'SUBMITTED')
  const toDecide = equipment.filter((e) => e.status === 'PENDING_ADMIN_REVIEW')

  /**
   * Le technicien choisi pour un engin. Seul dans l'équipe, il
   * est proposé d'office ; sinon l'administration choisit, sans nom par défaut
   * qu'un clic trop rapide confierait à la mauvaise personne.
   */
  const teamFor = (equipmentId: string) => {
    const chosen = teamByEquipment[equipmentId]
    if (technicalTeams.some((t) => t.id === chosen)) return chosen
    return technicalTeams.length === 1 ? technicalTeams[0].id : ''
  }

  const reassign = async (inspectionId: string, reference: string) => {
    const teamId = teamByEquipment[inspectionId]
    if (!teamId) return
    setBusy(inspectionId)
    try {
      await reassignInspection(inspectionId, teamId)
      setTeamByEquipment((p) => ({ ...p, [inspectionId]: '' }))
      toast.success('Mission réattribuée', `${reference} confiée à ${nomTechnicien(technicalTeams.find((t) => t.id === teamId))}.`)
    } catch (error) {
      toast.fromError(error, 'Réattribution refusée')
    } finally {
      setBusy(null)
    }
  }

  const assign = async (equipmentId: string, name: string) => {
    const teamId = teamFor(equipmentId)
    if (!teamId) return
    setBusy(equipmentId)
    try {
      await assignInspection(equipmentId, teamId)
      toast.success('Inspection assignée', `${name} confié à ${nomTechnicien(technicalTeams.find((t) => t.id === teamId))}.`)
    } catch (error) {
      toast.fromError(error, 'Assignation refusée')
    } finally {
      setBusy(null)
    }
  }

  const supplierOf = (supplierId: string) => {
    const supplier = users.find((u) => u.id === supplierId)
    return supplier?.company || supplier?.name || '—'
  }

  return (
    <div className="space-y-8">
      <PageTitle
        title="Vérifications"
        subtitle="Assignez les engins soumis, suivez les inspections, tranchez les rapports."
        actions={
          <Link
            to="/admin/users?nouveau=TECHNICAL"
            className="inline-flex items-center gap-2 rounded-lg border border-slate-300 bg-white px-4 py-2 text-sm font-semibold text-acier-900 transition hover:border-btp-400"
          >
            <UserPlus size={15} />
            Créer un technicien
          </Link>
        }
      />

      <section>
        <h2 className="mb-3 flex items-center gap-2 text-sm font-bold uppercase tracking-wide text-slate-500">
          <UserCheck size={15} />
          En attente d’assignation
          {awaiting.length > 0 && (
            <span className="rounded-full bg-btp-500 px-2 py-0.5 text-xs font-bold text-white">
              {awaiting.length}
            </span>
          )}
        </h2>

        {awaiting.length === 0 ? (
          <EmptyState
            icon={Inbox}
            title="Rien à assigner"
            subtitle="Les engins soumis par les fournisseurs apparaîtront ici."
          />
        ) : (
          <div className="grid gap-3">
            {awaiting.map((e) => (
              <Card key={e.id} className="flex flex-col gap-4 p-4 sm:flex-row sm:items-center">
                <img loading="lazy" src={e.photos[0] || '/images/placeholders/equipment.svg'} alt={e.name} className="h-16 w-24 shrink-0 rounded-lg object-cover" />
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-semibold text-acier-900">{e.name}</span>
                    <span className="rounded bg-slate-100 px-1.5 py-0.5 font-mono text-[11px] text-slate-500">
                      {e.reference}
                    </span>
                    <StatusBadge status={e.status} />
                  </div>
                  <div className="mt-1 text-xs text-slate-500">
                    {e.brand} {e.model}{e.year ? ` · ${e.year}` : ''} · soumis par {supplierOf(e.supplierId)}
                  </div>
                </div>
                <div className="flex shrink-0 flex-col gap-2 sm:flex-row sm:items-center">
                  <select
                    value={teamFor(e.id)}
                    onChange={(ev) => setTeamByEquipment((p) => ({ ...p, [e.id]: ev.target.value }))}
                    className="rounded-lg border border-slate-300 p-2 text-sm"
                    aria-label={`Technicien pour ${e.name}`}
                  >
                    <option value="">{technicalTeams.length === 0 ? 'Aucun technicien actif' : 'Choisir un technicien…'}</option>
                    {technicalTeams.map((t) => (
                      <option key={t.id} value={t.id}>{nomTechnicien(t)}</option>
                    ))}
                  </select>
                  <button
                    onClick={() => assign(e.id, e.name)}
                    disabled={busy === e.id || !teamFor(e.id)}
                    className="rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-indigo-700 disabled:opacity-50"
                  >
                    {busy === e.id ? 'Assignation…' : 'Assigner'}
                  </button>
                </div>
              </Card>
            ))}
          </div>
        )}
      </section>

      <section>
        <h2 className="mb-3 flex items-center gap-2 text-sm font-bold uppercase tracking-wide text-slate-500">
          <ClipboardCheck size={15} />
          Suivi des inspections
        </h2>

        {inspections.length === 0 ? (
          <EmptyState title="Aucune inspection" subtitle="Les missions assignées apparaîtront ici." />
        ) : (
          <Card className="overflow-x-auto">
            <table className="volta-table w-full text-sm">
              <thead className="border-b border-slate-200 bg-slate-50 text-left text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-3">Mission</th>
                  <th className="px-4 py-3">Engin</th>
                  <th className="px-4 py-3">Équipe technique</th>
                  <th className="px-4 py-3">Assignée le</th>
                  <th className="px-4 py-3">Inspection</th>
                  <th className="px-4 py-3">Statut engin</th>
                  <th className="px-4 py-3">Confier à un autre</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {inspections.map((i) => {
                  const eq = equipment.find((e) => e.id === i.equipmentId)
                  const team = users.find((u) => u.id === i.technicalTeamId)
                  const filled = i.checklist.filter((c) => c.result !== null).length
                  return (
                    <tr key={i.id}>
                      <td data-label="Mission" className="px-4 py-3 font-mono text-xs text-slate-500">{i.reference}</td>
                      <td data-label="Engin" className="px-4 py-3 font-medium text-acier-900">{eq?.name ?? '—'}</td>
                      <td data-label="Équipe technique" className="px-4 py-3">
                        {nomTechnicien(team)}
                        {team?.suspendedAt && (
                          <span className="ml-1.5 rounded-full bg-red-100 px-2 py-0.5 text-xs font-semibold text-red-700">Suspendu</span>
                        )}
                      </td>
                      <td data-label="Assignée le" className="px-4 py-3 text-slate-600">{i.assignedAt}</td>
                      <td data-label="Inspection" className="px-4 py-3">
                        <span className="rounded-full bg-slate-100 px-2.5 py-0.5 text-xs font-medium text-slate-600">
                          {LABEL[i.status]}
                        </span>
                        {i.checklist.length > 0 && (
                          <span className="ml-2 text-xs text-slate-400">
                            {filled}/{i.checklist.length}
                          </span>
                        )}
                      </td>
                      <td data-label="Statut engin" className="px-4 py-3">{eq && <StatusBadge status={eq.status} />}</td>
                      <td data-label="Confier à un autre" className="px-4 py-3">
                        {estOuverte(i) && technicalTeams.some((t) => t.id !== i.technicalTeamId) ? (
                          <div className="flex items-center gap-2">
                            <select
                              value={teamByEquipment[i.id] ?? ''}
                              onChange={(ev) => setTeamByEquipment((p) => ({ ...p, [i.id]: ev.target.value }))}
                              className="min-w-0 max-w-[11rem] rounded-lg border border-slate-300 p-1.5 text-sm"
                              aria-label={`Nouveau technicien pour ${i.reference}`}
                            >
                              <option value="">Choisir…</option>
                              {technicalTeams.filter((t) => t.id !== i.technicalTeamId).map((t) => (
                                <option key={t.id} value={t.id}>{nomTechnicien(t)}</option>
                              ))}
                            </select>
                            {teamByEquipment[i.id] && (
                              <button
                                onClick={() => void reassign(i.id, i.reference)}
                                disabled={busy === i.id}
                                className="rounded-lg bg-indigo-600 px-3 py-1.5 text-sm font-semibold text-white transition hover:bg-indigo-700 disabled:opacity-50"
                              >
                                Confier
                              </button>
                            )}
                          </div>
                        ) : (
                          <span className="text-slate-400">—</span>
                        )}
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </Card>
        )}
      </section>

      <section>
        <h2 className="mb-3 flex items-center gap-2 text-sm font-bold uppercase tracking-wide text-slate-500">
          <Gavel size={15} />
          Rapports à trancher
          {toDecide.length > 0 && (
            <span className="rounded-full bg-purple-600 px-2 py-0.5 text-xs font-bold text-white">
              {toDecide.length}
            </span>
          )}
        </h2>

        {toDecide.length === 0 ? (
          <EmptyState
            icon={Gavel}
            title="Aucune décision en attente"
            subtitle="Les rapports transmis par les équipes techniques apparaîtront ici."
          />
        ) : (
          <div className="grid gap-3">
            {toDecide.map((e) => {
              const report = rapportDe(derniereInspection(inspections, e.id), reports)
              return (
                <Card key={e.id} className="flex flex-col gap-4 p-4 sm:flex-row sm:items-center">
                  <img loading="lazy" src={e.photos[0] || '/images/placeholders/equipment.svg'} alt={e.name} className="h-16 w-24 shrink-0 rounded-lg object-cover" />
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-semibold text-acier-900">{e.name}</span>
                      <StatusBadge status={e.status} />
                    </div>
                    <p className="mt-1 line-clamp-2 text-xs text-slate-500">
                      {report?.summary ?? 'Rapport transmis, en attente de lecture.'}
                    </p>
                  </div>
                  {/* La décision — niveau, refus, corrections — se prend sur la
                      fiche, où le rapport complet est affiché. */}
                  <Link
                    to={`/admin/equipment?engin=${encodeURIComponent(e.id)}`}
                    className="shrink-0 rounded-lg bg-purple-600 px-4 py-2 text-center text-sm font-semibold text-white transition hover:bg-purple-700"
                  >
                    Ouvrir la décision
                  </Link>
                </Card>
              )
            })}
          </div>
        )}
      </section>

    </div>
  )
}
