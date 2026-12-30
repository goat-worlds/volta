import OrderFormLink from '../../components/contrat/OrderFormLink'
import { useCallback, useEffect, useState } from 'react'
import { Inbox } from 'lucide-react'
import { formatFcfa } from '../../store/quotesClient'
import { Card, EmptyState, PageTitle } from '../../components/ui'
import { useToast } from '../../components/feedback/Toaster'
import {
  completeRequest,
  listSupplierRequests,
  proposeOnRequest,
  startRequest,
  supplierRespondToOrder,
  type AdminRequestView,
} from '../../services/requests'
import { badgeDe, parcoursPour } from '../../lib/etapes'
import ProofPanel from '../../components/requests/ProofPanel'
import ProposerPrix from '../../components/requests/ProposerPrix'
import { reponsesDe } from '../../lib/reponses'
import PriceTable from '../../components/requests/PriceTable'
import ContactVolta from '../../components/ContactVolta'

/**
 * Les demandes que VOLTA transmet au fournisseur.
 *
 * Elles viennent des parcours du site — louer, composer une flotte, chercher
 * un technicien, bâtir — et non du catalogue. Elles n'arrivent jamais seules :
 * VOLTA reçoit tout, puis décide de passer la main. Un fournisseur ne voit
 * donc ici que ce qu'on lui a explicitement confié, et rien tant qu'on ne lui
 * a rien confié.
 *
 * Il n'y a qu'un geste à faire : donner son prix. Le client l'accepte ou le
 * refuse ensuite, puis la prestation démarre et s'achève.
 */
export default function SupplierQuoteRequests() {
  const [rows, setRows] = useState<AdminRequestView[] | null>(null)
  const [busy, setBusy] = useState<string | null>(null)
  const toast = useToast()

  const charger = useCallback(
    () =>
      listSupplierRequests()
        .then(setRows)
        .catch(() => setRows([])),
    [],
  )

  useEffect(() => {
    void charger()
  }, [charger])

  const agir = async (id: string, action: () => Promise<unknown>, message: string) => {
    setBusy(id)
    try {
      await action()
      toast.success(message)
      await charger()
    } catch (e) {
      toast.fromError(e)
    } finally {
      setBusy(null)
    }
  }

  return (
    <div>
      <PageTitle
        title="Demandes reçues"
        subtitle="Ce que VOLTA vous confie : répondez, démarrez et terminez la prestation ici."
      />
      <ContactVolta className="mb-4" />
      {!rows && <p className="py-16 text-center text-sm text-slate-500">Chargement…</p>}
      {rows?.length === 0 && (
        <EmptyState
          icon={Inbox}
          title="Aucune demande reçue"
          subtitle="Les commandes et demandes que VOLTA vous transmet apparaîtront ici."
        />
      )}
      <div className="grid gap-3">
        {(rows ?? []).map((r) => {
          // Une commande au catalogue arrive avec son prix : on la confirme ou on la refuse.
          const commande = r.pricing ?? null
          const aConfirmer = commande != null && r.status === 'SEARCHING' && !r.supplierDecision
          const confirmee = commande != null && r.status === 'SEARCHING' && r.supplierDecision === 'ACCEPTED'
          const aChiffrer = r.status === 'SEARCHING' && !commande
          const accepte = r.status === 'VALIDATED' || r.status === 'MATCHED'
          const enCours = r.status === 'MISSION'
          return (
            <Card key={r.id} className="p-4">
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div className="min-w-0">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-xs font-bold text-slate-500">{r.reference}</span>
                    <span className="rounded-full bg-slate-100 px-2.5 py-0.5 text-xs font-semibold text-slate-700">
                      {badgeDe(r.status, parcoursPour(r.intent)).libelle}
                    </span>
                  </div>
                  <div className="mt-1 font-semibold text-acier-900">{r.subject}</div>
                  <div className="mt-0.5 text-xs text-slate-500">
                    Reçue le {new Date(r.createdAt).toLocaleDateString('fr-FR')}
                    {r.location ? ` · ${r.location}` : ''}
                  </div>
                  {r.offerAmount != null && !commande && (
                    <div className="mt-1 text-sm font-semibold text-btp-700">
                      Votre prix : {formatFcfa(r.offerAmount)}
                    </div>
                  )}
                  {commande && (
                    <div className="mt-2 max-w-sm">
                      <PriceTable pricing={commande} />
                    </div>
                  )}
                  {confirmee && (
                    <div className="mt-2 text-xs font-semibold text-emerald-700">
                      Vous avez confirmé. VOLTA valide et confirme au client.
                    </div>
                  )}
                </div>

                <div className="flex shrink-0 flex-wrap items-center gap-2">
                  <OrderFormLink requestId={r.id} reference={r.reference} demande={r} />
                  {aConfirmer && (
                    <button
                      type="button"
                      disabled={busy === r.id}
                      onClick={() =>
                        void agir(r.id, () => supplierRespondToOrder(r.id, true), 'Commande confirmée — VOLTA est prévenue')
                      }
                      className="rounded-lg bg-emerald-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-emerald-700 disabled:opacity-50"
                    >
                      Accepter la commande
                    </button>
                  )}
                  {(aConfirmer || aChiffrer) && (
                    <button
                      type="button"
                      disabled={busy === r.id}
                      onClick={() => {
                        const motif = window.prompt('Pourquoi refusez-vous cette demande ? (lu par VOLTA)')
                        if (motif === null) return
                        void agir(r.id, () => supplierRespondToOrder(r.id, false, motif), 'Refus enregistré — VOLTA est prévenue')
                      }}
                      className="rounded-lg border border-slate-200 px-4 py-2 text-sm font-semibold text-acier-900 transition hover:border-red-300 hover:text-red-700 disabled:opacity-50"
                    >
                      Refuser
                    </button>
                  )}
                  {accepte && (
                    <button
                      type="button"
                      disabled={busy === r.id}
                      onClick={() => void agir(r.id, () => startRequest(r.id), 'Prestation démarrée')}
                      className="rounded-lg bg-btp-500 px-4 py-2 text-sm font-semibold text-white transition hover:bg-btp-600 disabled:opacity-50"
                    >
                      Démarrer
                    </button>
                  )}
                  {enCours && (
                    <button
                      type="button"
                      disabled={busy === r.id}
                      onClick={() => void agir(r.id, () => completeRequest(r.id), 'Prestation terminée')}
                      className="rounded-lg bg-emerald-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-emerald-700 disabled:opacity-50"
                    >
                      Terminer
                    </button>
                  )}
                </div>
              </div>

              {!commande && reponsesDe(r).length > 0 && (
                <dl className="mt-3 grid gap-2 sm:grid-cols-2">
                  {reponsesDe(r).map(([libelle, valeur]) => (
                    <div key={libelle} className="rounded-lg bg-slate-50 px-3 py-2">
                      <dt className="text-xs font-semibold text-slate-500">{libelle}</dt>
                      <dd className="mt-0.5 whitespace-pre-wrap text-sm text-acier-900">{valeur}</dd>
                    </div>
                  ))}
                </dl>
              )}
              {aChiffrer && (
                <ProposerPrix
                  request={r}
                  busy={busy === r.id}
                  onEnvoyer={(montant, detail) =>
                    void agir(r.id, () => proposeOnRequest(r.id, montant, detail), 'Proposition envoyée au client')
                  }
                />
              )}

              {/* Les pièces n'apparaissent qu'une fois la prestation lancée :
                  avant, il n'y a rien à prouver. */}
              {(enCours || r.status === 'DONE') && (
                <div className="mt-3">
                  <ProofPanel requestId={r.id} peutDeposer={enCours} exigence={enCours ? 'facultative' : 'close'} />
                </div>
              )}
            </Card>
          )
        })}
      </div>
    </div>
  )
}
