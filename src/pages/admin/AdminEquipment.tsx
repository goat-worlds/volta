import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { Pencil, Plus, Send, Trash2 } from 'lucide-react'
import ConfirmModal, { type Confirmation } from '../../components/ConfirmModal'
import EquipmentFormModal from '../../components/equipment/EquipmentFormModal'
import { apiDelete } from '../../store/api'
import { useStore } from '../../store/StoreContext'
import { Button, Card, EmptyState, LevelBadge, Modal, PageTitle, StatusBadge, fmtPrice } from '../../components/ui'
import { derniereInspection, rapportDe } from '../../lib/inspections'
import { useToast } from '../../components/feedback/Toaster'
import InspectionReview from '../../components/Admin/InspectionReview'
import EquipmentDecision from '../../components/Admin/EquipmentDecision'
import type { Equipment } from '../../store/types'
import { DocumentList } from '../../components/supplier/FileUploaders'
import ManagementModeSelect from '../../components/Admin/ManagementModeSelect'
import { uniteDuPrix } from '../../lib/porteChar'

/**
 * Les engins, rangés par qui doit agir.
 *
 * <h2>Pourquoi segmenter</h2>
 *
 * La page listait tout le parc dans un seul tableau, du brouillon d'un
 * fournisseur à l'engin publié depuis un an. Pour trouver ce qui attendait une
 * décision, il fallait lire la colonne « Statut » ligne par ligne, ou choisir
 * le bon filtre dans un menu de dix entrées — c'est-à-dire savoir d'avance ce
 * qu'on cherche.
 *
 * Les quatre segments répondent à la seule question que l'écran doit trancher
 * d'un regard : chez qui est la balle. Ce qui attend VOLTA vient en premier,
 * avec son décompte ; ce qui est déjà en ligne ferme la liste.
 *
 * Le filtre reste, pour qui cherche un statut précis. Il écrase alors les
 * segments : chercher « dépublié » et obtenir quatre sections dont trois vides
 * serait une réponse plus confuse que la question.
 */
const SEGMENTS: { titre: string; aide: string; statuts: string[]; urgent?: boolean }[] = [
  {
    titre: 'À décider',
    aide: 'Le rapport est là. VOLTA attribue la catégorie, publie ou renvoie au fournisseur.',
    statuts: ['REPORT_SUBMITTED', 'PENDING_ADMIN_REVIEW'],
    urgent: true,
  },
  {
    titre: 'En cours de vérification',
    aide: 'Soumis par le fournisseur, assigné ou en cours d’inspection sur le terrain.',
    statuts: ['SUBMITTED', 'PENDING_INSPECTION', 'INSPECTION_IN_PROGRESS'],
  },
  {
    titre: 'Au catalogue',
    aide: 'Référencés et publiés : visibles des clients.',
    statuts: ['REFERENCED', 'PUBLISHED'],
  },
  {
    titre: 'Chez le fournisseur',
    aide: 'Brouillons, corrections demandées, refus et dépublications — la balle n’est pas chez nous.',
    statuts: ['DRAFT', 'CORRECTIONS_REQUESTED', 'REJECTED', 'UNPUBLISHED'],
  },
]

export default function AdminEquipment() {
  const {
    equipment,
    users,
    categories,
    reports,
    inspections,
    submitEquipment,
    reload,
  } = useStore()
  // L'engin ouvert vit dans l'adresse : le tableau de bord et la page
  // Vérification mènent droit à sa fiche.
  const [params, setParams] = useSearchParams()
  const selectedId = params.get('engin')
  const setSelectedId = (id: string | null) => setParams(id ? { engin: id } : {}, { replace: true })
  const [editing, setEditing] = useState<Equipment | 'nouveau' | null>(null)
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null)
  const toast = useToast()
  const [filter, setFilter] = useState('')

  const selected: Equipment | undefined = equipment.find((e) => e.id === selectedId)
  const inspection = selected ? derniereInspection(inspections, selected.id) : undefined
  const report = rapportDe(inspection, reports)
  const inspector = inspection ? users.find((u) => u.id === inspection.technicalTeamId) : undefined

  const showToast = (m: string) => toast.success(m)

  const supprimer = (e: Equipment) =>
    setConfirmation({
      title: `Supprimer ${e.name}`,
      message: 'La fiche est effacée définitivement. Un engin déjà inspecté, demandé ou publié ne se supprime pas.',
      confirmLabel: 'Supprimer',
      action: async () => {
        try {
          await apiDelete(`/equipment/${e.id}`)
          await reload()
          setSelectedId(null)
          toast.success('Engin supprimé', e.name)
        } catch (err) {
          toast.fromError(err, 'Suppression refusée')
          throw err
        }
      },
    })

  const soumettre = async (e: Equipment) => {
    try {
      await submitEquipment(e.id)
      toast.success('Engin soumis', 'Il attend maintenant un technicien, dans Vérification.')
    } catch (err) {
      toast.fromError(err, 'Soumission refusée')
    }
  }

  const filtered = filter ? equipment.filter((e) => e.status === filter) : equipment

  /**
   * Un segment de la liste.
   *
   * Déclaré ici et non à part : il lit le catalogue, l'annuaire et les
   * catégories du magasin, et les lui passer en paramètres ferait six
   * arguments pour un tableau qui ne sert qu'à cet écran.
   */
  const Tableau = ({ rows }: { rows: Equipment[] }) => (
    <Card className="overflow-x-auto">
      <table className="volta-table w-full text-sm">
        <thead className="border-b border-slate-200 bg-slate-50 text-left text-xs uppercase text-slate-500">
          <tr>
            <th className="px-4 py-3">Engin</th>
            <th className="px-4 py-3">Fournisseur</th>
            <th className="px-4 py-3">Prix</th>
            <th className="px-4 py-3">Statut</th>
            <th className="px-4 py-3">Niveau</th>
            <th className="px-4 py-3">Action</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {rows.map((e) => (
            <tr key={e.id} className="hover:bg-slate-50">
              <td data-label="Engin" className="px-4 py-3">
                <div className="flex items-center gap-3">
                  <img
                    loading="lazy"
                    src={e.photos[0] || '/images/placeholders/equipment.svg'}
                    alt=""
                    className="h-10 w-14 rounded object-cover"
                  />
                  <div>
                    <div className="font-medium">{e.name}</div>
                    <div className="text-xs text-slate-400">
                      {categories.find((c) => c.id === e.categoryId)?.name}
                    </div>
                  </div>
                </div>
              </td>
              <td data-label="Fournisseur" className="px-4 py-3">{users.find((u) => u.id === e.supplierId)?.company}</td>
              <td data-label="Prix" className="px-4 py-3">{fmtPrice(e.pricePerDay)} / {uniteDuPrix(e.categoryId)}</td>
              <td data-label="Statut" className="px-4 py-3">
                <StatusBadge status={e.status} />
              </td>
              <td data-label="Niveau" className="px-4 py-3">
                <LevelBadge level={e.level} />
                {!e.level && <span className="text-xs text-slate-400">—</span>}
              </td>
              <td data-label="Action" className="px-4 py-3">
                <button
                  onClick={() => setSelectedId(e.id)}
                  className="rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-indigo-700"
                >
                  Ouvrir
                </button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  )

  return (
    <div>
      <PageTitle
        title="Engins"
        subtitle="Tous les engins référencés ou en cours de traitement."
        actions={
          <div className="flex w-full flex-wrap gap-2 sm:w-auto">
          <select aria-label="Filtrer par statut" value={filter} onChange={(e) => setFilter(e.target.value)} className="min-w-0 flex-1 rounded-lg border border-slate-300 bg-white p-2 text-sm">
            <option value="">Tous les statuts</option>
            <option value="SUBMITTED">Soumis</option>
            <option value="PENDING_INSPECTION">À vérifier</option>
            <option value="INSPECTION_IN_PROGRESS">Vérification en cours</option>
            <option value="PENDING_ADMIN_REVIEW">En attente de décision</option>
            <option value="REFERENCED">Référencé</option>
            <option value="PUBLISHED">Publié</option>
            <option value="REJECTED">Refusé</option>
            <option value="CORRECTIONS_REQUESTED">Corrections demandées</option>
            <option value="UNPUBLISHED">Dépublié</option>
            <option value="DRAFT">Brouillon</option>
          </select>
          <Button onClick={() => setEditing('nouveau')}>
            <Plus size={16} />
            Nouvel engin
          </Button>
          </div>
        }
      />
      {filter ? (
        filtered.length === 0 ? (
          <EmptyState title="Aucun engin pour ce filtre" />
        ) : (
          <Tableau rows={filtered} />
        )
      ) : (
        <div className="space-y-8">
          {SEGMENTS.map((seg) => {
            const rows = equipment.filter((e) => seg.statuts.includes(e.status))
            if (rows.length === 0) return null
            return (
              <section key={seg.titre}>
                <div className="mb-3 flex flex-wrap items-baseline gap-x-3 gap-y-1">
                  <h2 className="text-sm font-semibold uppercase tracking-wider text-slate-500">
                    {seg.titre}
                  </h2>
                  <span
                    className={`rounded-full px-2 py-0.5 text-xs font-bold ${
                      seg.urgent ? 'bg-amber-100 text-amber-800' : 'bg-slate-100 text-slate-600'
                    }`}
                  >
                    {rows.length}
                  </span>
                  <span className="text-xs text-slate-500">{seg.aide}</span>
                </div>
                <Tableau rows={rows} />
              </section>
            )
          })}
          {equipment.length === 0 && <EmptyState title="Aucun engin référencé" />}
        </div>
      )}

      <Modal open={!!selected && editing === null && confirmation === null} onClose={() => setSelectedId(null)} title={selected?.name ?? ''} size="large">
        {selected && (
          <div className="grid gap-4">
            <div className="flex gap-2">
              {selected.photos.slice(0, 3).map((p, i) => (
                <img loading="lazy" key={i} src={p} alt="" className="h-20 w-28 rounded-lg object-cover" />
              ))}
            </div>
            <div className="grid gap-x-4 gap-y-1.5 text-sm sm:grid-cols-2">
              <div><span className="text-slate-500">Statut :</span> <StatusBadge status={selected.status} /></div>
              <div><span className="text-slate-500">Niveau :</span> <LevelBadge level={selected.level} />{!selected.level && '—'}</div>
              <div><span className="text-slate-500">Propriétaire :</span> {users.find((u) => u.id === selected.supplierId)?.company}</div>
              <div><span className="text-slate-500">Localisation :</span> {selected.location}</div>
              <div><span className="text-slate-500">Marque / modèle :</span> {selected.brand} {selected.model}</div>
              <div><span className="text-slate-500">Année :</span> {selected.year || '—'}</div>
              <div><span className="text-slate-500">État déclaré :</span> {selected.declaredCondition}</div>
              <div><span className="text-slate-500">Prix / {uniteDuPrix(selected.categoryId)} :</span> {fmtPrice(selected.pricePerDay)}</div>
            </div>
            <ManagementModeSelect
              key={selected.id}
              equipment={selected}
              ownerIsSupplier={users.find((u) => u.id === selected.supplierId)?.role === 'SUPPLIER'}
            />
            <div className="text-sm">
              <span className="text-slate-500">Documents :</span>{' '}
              <DocumentList documents={selected.documents} />
            </div>

            {selected.status === 'PENDING_ADMIN_REVIEW' && (
              <div className="rounded-lg bg-slate-50 p-4">
                <div className="mb-3 text-sm font-semibold">Constats d'inspection</div>
                <InspectionReview inspection={inspection} report={report} inspector={inspector} />
              </div>
            )}

            <EquipmentDecision equipment={selected} onDone={showToast} />

            <div className="flex flex-wrap gap-2 border-t border-slate-100 pt-4">
              {(selected.status === 'DRAFT' || selected.status === 'CORRECTIONS_REQUESTED') && (
                <Button size="sm" onClick={() => void soumettre(selected)}>
                  <Send size={14} /> Soumettre à la vérification
                </Button>
              )}
              <Button size="sm" tone="secondary" onClick={() => setEditing(selected)}>
                <Pencil size={14} /> Modifier la fiche
              </Button>
              <Button size="sm" tone="ghost" onClick={() => supprimer(selected)}>
                <Trash2 size={14} /> Supprimer
              </Button>
            </div>
          </div>
        )}
      </Modal>
      <EquipmentFormModal
        open={editing !== null}
        equipment={editing && editing !== 'nouveau' ? editing : undefined}
        onClose={() => setEditing(null)}
        onSaved={showToast}
      />
      <ConfirmModal confirmation={confirmation} onClose={() => setConfirmation(null)} />
    </div>
  )
}
