import { useState } from 'react'
import { Link } from 'react-router-dom'
import { AlertCircle, Eye, Pencil, Plus, Send, ShoppingBag, Star, Tag, Trash2, Undo2 } from 'lucide-react'
import { useLiveResource } from '../../store/useLiveResource'
import { useToast } from '../../components/feedback/Toaster'
import { Button, Card, EmptyState, LiveBadge, PageTitle, StatCard, fmtPrice } from '../../components/ui'
import ConfirmModal, { type Confirmation } from '../../components/ConfirmModal'
import ListingFormModal from '../../components/market/ListingFormModal'
import { LISTING_CONDITION, LISTING_STATUS, PURCHASE_STAGE } from '../../lib/statuses'
import {
  deleteListing,
  submitListing,
  withdrawListing,
} from '../../services/market'
import type { PurchaseRequest, SaleListing } from '../../store/types'
import VerrouDossier from '../../components/supplier/VerrouDossier'

/**
 * Espace fournisseur — Vendre sur Volta Market.
 *
 * Le fournisseur rédige une annonce, éventuellement à partir d'un engin de son
 * parc, la soumet, et suit son examen. Il voit les demandes d'offre reçues sur
 * ses annonces — leur nombre et leur avancement, pas les coordonnées de
 * l'acheteur : c'est Génie Sélect qui traite.
 */

export default function SupplierListings() {
  const toast = useToast()
  const listings = useLiveResource<SaleListing[]>('/market/listings/mine')
  const requests = useLiveResource<PurchaseRequest[]>('/market/requests')

  /** « nouvelle », une annonce à corriger, ou rien. */
  const [editing, setEditing] = useState<SaleListing | 'nouvelle' | null>(null)
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null)
  const [busy, setBusy] = useState<string | null>(null)

  const rows = listings.data ?? []
  const offers = requests.data ?? []

  const act = async (id: string, action: (id: string) => Promise<SaleListing>, ok: string) => {
    setBusy(id)
    try {
      const updated = await action(id)
      listings.patch((current) => (current ?? []).map((l) => (l.id === id ? updated : l)))
      toast.success(ok)
    } catch (err) {
      toast.fromError(err, 'Action refusée')
    } finally {
      setBusy(null)
    }
  }

  const supprimer = (l: SaleListing) =>
    setConfirmation({
      title: 'Supprimer l’annonce',
      message: `« ${l.title} » sera effacée définitivement.`,
      confirmLabel: 'Supprimer',
      action: async () => {
        try {
          await deleteListing(l.id)
          listings.patch((c) => (c ?? []).filter((x) => x.id !== l.id))
          toast.success('Annonce supprimée')
        } catch (err) {
          toast.fromError(err, 'Suppression refusée')
          throw err
        }
      },
    })

  const online = rows.filter((l) => l.status === 'PUBLISHED').length
  const openOffers = offers.filter((o) => o.status !== 'CLOSED').length

  return (
    <div>
      <VerrouDossier sujet='market' />

      <PageTitle
        title="Vendre sur Volta Market"
        subtitle="Vos annonces sont examinées par l’équipe VOLTA avant publication. Les acheteurs passent par VOLTA."
        actions={
          <Button onClick={() => setEditing('nouvelle')}>
            <Plus size={16} />
            Nouvelle annonce
          </Button>
        }
      />

      <div className="mb-6 grid gap-4 sm:grid-cols-3">
        <StatCard label="Annonces en ligne" value={online} icon={Tag} />
        <StatCard label="Demandes d’offre en cours" value={openOffers} icon={ShoppingBag} />
        <StatCard
          label="Mises en avant"
          value={rows.filter((l) => l.featured).length}
          icon={Star}
          accent="text-btp-600"
        />
      </div>

      {listings.error ? (
        <EmptyState icon={AlertCircle} title="Vos annonces n’ont pas pu être chargées." />
      ) : rows.length === 0 && !listings.loading ? (
        <EmptyState
          icon={Tag}
          title="Aucune annonce"
          subtitle="Mettez un engin en vente : l’équipe VOLTA l’examine, le publie et peut le mettre en avant."
        />
      ) : (
        <div className="space-y-4">
          {rows.map((l) => {
            const status = LISTING_STATUS[l.status] ?? { label: l.status, className: 'bg-slate-100 text-slate-700' }
            const mine = offers.filter((o) => o.listingId === l.id)
            return (
              <Card key={l.id} className="overflow-hidden">
                <div className="flex flex-col gap-4 p-4 sm:flex-row">
                  <img loading="lazy"
                    src={l.photos[0] || '/images/placeholders/equipment.svg'}
                    alt=""
                    className="h-32 w-full shrink-0 rounded-lg object-cover sm:w-44"
                  />
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-mono text-xs text-slate-400">{l.reference}</span>
                      <LiveBadge value={l.status} className={status.className}>
                        {status.label}
                      </LiveBadge>
                      {l.featured && (
                        <span className="inline-flex items-center gap-1 rounded-full bg-btp-100 px-2.5 py-0.5 text-xs font-bold text-btp-800">
                          <Star size={11} fill="currentColor" /> Mise en avant
                        </span>
                      )}
                    </div>
                    <h3 className="mt-1 text-lg font-bold text-acier-900">{l.title}</h3>
                    <p className="text-sm text-slate-500">
                      {LISTING_CONDITION[l.condition]} · {l.location} ·{' '}
                      <span className="font-semibold text-acier-900">{fmtPrice(l.askingPrice)}</span>
                      {l.negotiable && ' (à négocier)'}
                    </p>
                    {l.status === 'REJECTED' && l.reviewNote && (
                      <p className="mt-2 rounded-lg bg-red-50 px-3 py-2 text-sm text-red-800">
                        <span className="font-semibold">À corriger :</span> {l.reviewNote}
                      </p>
                    )}
                    {mine.length > 0 && (
                      <div className="mt-3 flex flex-wrap gap-2">
                        {mine.map((o) => (
                          <span
                            key={o.id}
                            className={`rounded-full px-2.5 py-0.5 text-xs font-semibold ${PURCHASE_STAGE[o.status]?.className ?? 'bg-slate-100'}`}
                          >
                            {o.reference} · {PURCHASE_STAGE[o.status]?.label ?? o.status}
                          </span>
                        ))}
                      </div>
                    )}
                  </div>
                  <div className="flex shrink-0 flex-row flex-wrap gap-2 sm:flex-col">
                    {(l.status === 'DRAFT' || l.status === 'WITHDRAWN') && (
                      <Button size="sm" disabled={busy === l.id} onClick={() => act(l.id, submitListing, 'Annonce soumise à l’équipe VOLTA')}>
                        <Send size={14} /> Soumettre
                      </Button>
                    )}
                    {l.status === 'PUBLISHED' && (
                      <>
                        <Link
                          to={`/market/${l.id}`}
                          className="inline-flex items-center justify-center gap-2 rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-semibold text-acier-800 hover:bg-slate-50"
                        >
                          <Eye size={14} /> Voir en ligne
                        </Link>
                        <Button size="sm" tone="secondary" disabled={busy === l.id} onClick={() => act(l.id, withdrawListing, 'Annonce retirée')}>
                          <Undo2 size={14} /> Retirer
                        </Button>
                      </>
                    )}
                    {['DRAFT', 'REJECTED', 'WITHDRAWN'].includes(l.status) && (
                      <>
                        <Button size="sm" tone="secondary" onClick={() => setEditing(l)}>
                          <Pencil size={14} /> Modifier
                        </Button>
                        <Button size="sm" tone="ghost" onClick={() => supprimer(l)}>
                          <Trash2 size={14} /> Supprimer
                        </Button>
                      </>
                    )}
                    {l.status === 'REJECTED' && (
                      <Button size="sm" disabled={busy === l.id} onClick={() => act(l.id, submitListing, 'Annonce resoumise')}>
                        <Send size={14} /> Resoumettre
                      </Button>
                    )}
                  </div>
                </div>
              </Card>
            )
          })}
        </div>
      )}

      <ListingFormModal
        open={editing !== null}
        listing={editing && editing !== 'nouvelle' ? editing : undefined}
        onClose={() => setEditing(null)}
        onSaved={(l) =>
          listings.patch((c) => ((c ?? []).some((x) => x.id === l.id) ? (c ?? []).map((x) => (x.id === l.id ? l : x)) : [l, ...(c ?? [])]))
        }
      />
      <ConfirmModal confirmation={confirmation} onClose={() => setConfirmation(null)} />
    </div>
  )
}
