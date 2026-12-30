import { useState } from 'react'
import { Link } from 'react-router-dom'
import { Package, Plus } from 'lucide-react'
import { Card, CopyRef, EmptyState, PageTitle, fmtDay, fmtPrice } from '../../components/ui'
import ContractLink, { useContracts } from '../../components/contrat/ContractLink'
import { useToast } from '../../components/feedback/Toaster'
import { orderRequest, respondToRequest, type MyRequestView, etatCommande } from '../../services/requests'
import OrderFormLink from '../../components/contrat/OrderFormLink'
import PriceTable from '../../components/requests/PriceTable'
import SignOrderForm from '../../components/contrat/SignOrderForm'
import BandeauNouveautes, { PastilleNouveau } from '../../components/requests/BandeauNouveautes'
import { useLuEnPartant, useNouveautes } from '../../lib/nouveautes'
import { useStore } from '../../store/StoreContext'
import { useLiveResource } from '../../store/useLiveResource'
import type { IntentId } from '../../types/domain'
import { libelleClient } from '../../lib/etapes'
import ReponsesVolta from '../../components/requests/ReponsesVolta'
import { intentById } from '../../lib/intents'
import { LinkButton } from '../../components/ui'
import ProofPanel from '../../components/requests/ProofPanel'

/**
 * Tout ce que le client a demandé, du dépôt à la fin de la prestation.
 *
 * Une seule page : le prix proposé, la commande, le bon, le contrat et le
 * suivi se lisent sur la ligne de la demande.
 */
export default function ClientQuoteRequests() {
  const { data: parcoursVivants, error, patch: patchParcours } = useLiveResource<MyRequestView[]>(
    '/requests/mine',
  )
  const parcours = parcoursVivants ?? []
  const { currentUser, retryConnection: resynchroniser } = useStore()
  const { nouveaux, marquer } = useNouveautes('demandes', currentUser?.id, parcoursVivants)

  useLuEnPartant(parcoursVivants, marquer)
  const [repondant, setRepondant] = useState<string | null>(null)
  const toast = useToast()
  const contracts = useContracts('me', parcoursVivants?.map((d) => d.status).join())
  /**
   * Accepter ou refuser la proposition.
   *
   * Le refus demande son motif puis s'arrête si le client ferme la boîte : un
   * clic malheureux sur « Refuser » clôturait sinon un dossier que rien ne
   * rouvre. Refusée, la demande reste affichée, clôturée, avec le prix qu'on
   * lui avait proposé — elle n'est pas retirée de l'espace.
   */
  /** Pour les propositions acceptées avant que l'acceptation ne vaille commande. */
  const commander = async (d: MyRequestView) => {
    const ok = window.confirm(
      `Passer la commande ${d.reference}${d.offerAmount != null ? ` pour ${fmtPrice(d.offerAmount)}` : ''} ?\n\nVOLTA la reçoit aussitôt avec votre bon de commande.`,
    )
    if (!ok) return
    setRepondant(d.id)
    try {
      const maj = await orderRequest(d.id)
      marquer([maj])
      patchParcours((liste) => (liste ?? []).map((x) => (x.id === maj.id ? maj : x)))
      // La pastille du menu suit tout de suite, sans attendre le prochain tour.
      void resynchroniser()
      toast.success('Commande passée', `${d.reference} — VOLTA a reçu votre commande. Consultez votre boîte mail : le bon de commande vous y est envoyé.`)
    } catch (e) {
      toast.fromError(e)
    } finally {
      setRepondant(null)
    }
  }

  const repondre = async (d: MyRequestView, accepted: boolean) => {
    let motif = ''
    if (accepted) {
      const ok = window.confirm(
        `Accepter et commander ${d.reference}${d.offerAmount != null ? ` pour ${fmtPrice(d.offerAmount)}` : ''} ?\n\nVOLTA reçoit aussitôt votre commande.`,
      )
      if (!ok) return
    } else {
      const saisi = window.prompt(
        `Refuser la proposition pour ${d.reference} ?

Indiquez brièvement pourquoi (facultatif).`,
      )
      if (saisi === null) return
      motif = saisi.trim()
    }
    setRepondant(d.id)
    try {
      const maj = await respondToRequest(d.id, accepted, motif)
      marquer([maj])
      patchParcours((liste) => (liste ?? []).map((x) => (x.id === maj.id ? maj : x)))
      // La pastille du menu suit tout de suite, sans attendre le prochain tour.
      void resynchroniser()
      if (accepted) {
        toast.success('Commande passée', `${d.reference} — VOLTA a reçu votre commande. Consultez votre boîte mail : le bon de commande vous y est envoyé.`)
      } else {
        toast.info('Proposition refusée', `${d.reference} a été clôturée.`)
      }
    } catch (e) {
      toast.fromError(e)
    } finally {
      setRepondant(null)
    }
  }

  // Un dossier fini passe dans l'historique, il ne disparaît pas.
  const fini = (d: MyRequestView) => d.status === 'DONE' || d.status === 'CLOSED'
  const groupes = [
    { titre: 'Mes demandes en cours', dossiers: parcours.filter((d) => !fini(d)) },
    { titre: 'Historique', dossiers: parcours.filter(fini) },
  ]

  return (
    <div className="space-y-6">
      <PageTitle
        title="Mes demandes"
        subtitle="Prix, commandes, documents et suivi : tout est ici."
        actions={
          <Link
            to="/client/demandes/nouvelle"
            className="inline-flex items-center gap-2 rounded-lg bg-blue-600 px-4 py-2.5 text-sm font-semibold text-white transition hover:bg-blue-700"
          >
            <Plus size={16} />
            Nouvelle demande
          </Link>
        }
      />

      <BandeauNouveautes nombre={nouveaux.size} email={currentUser?.email} />

      {groupes.map(({ titre, dossiers }) => dossiers.length > 0 && (
        <section key={titre}>
          <h2 className="mb-3 text-sm font-semibold uppercase tracking-wider text-slate-500">
            {titre} ({dossiers.length})
          </h2>
          <div className="grid gap-3">
            {dossiers.map((d) => {
              const origine = intentById(d.intent as IntentId)
              return (
                <Card
                  key={d.reference}
                  className="flex flex-wrap items-center justify-between gap-3 p-4"
                >
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-2">
                      <CopyRef value={d.reference} />
                      {nouveaux.has(d.id) && <PastilleNouveau />}
                      <span className="rounded-full bg-slate-100 px-2.5 py-0.5 text-xs font-semibold text-slate-700">
                        {libelleClient(d)}
                      </span>
                    </div>
                    <div className="mt-1 font-semibold text-acier-900">{d.subject}</div>
                    <div className="mt-0.5 text-xs text-slate-500">
                      {origine ? `${origine.title} · ` : ''}
                      Déposée le {fmtDay(d.createdAt)}
                      {d.location ? ` · ${d.location}` : ''}
                    </div>
                    {d.meetingAt && (
                      <p className="mt-2 rounded-lg border border-btp-200 bg-btp-50 px-3 py-2 text-sm text-acier-900">
                        <span className="font-bold">Entretien : {d.meetingAt}</span>
                        {d.meetingNote && <span className="block text-xs text-slate-600">{d.meetingNote}</span>}
                      </p>
                    )}
                    {d.pricing && (
                      <div className="mt-1">
                        <span className={`rounded-full px-2 py-0.5 text-xs font-semibold ${etatCommande(d).classe}`}>
                          Commande {etatCommande(d).libelle.toLowerCase()}
                        </span>
                      </div>
                    )}
                    {d.pricing && (
                      <div className="mt-2 max-w-sm">
                        <PriceTable pricing={d.pricing} />
                      </div>
                    )}
                    {d.offerAmount != null && !d.pricing && (
                      <div className="mt-1 text-sm font-semibold text-btp-700">
                        {fmtPrice(d.offerAmount)}
                        {d.status === 'QUOTE_SENT' && (
                          <span className="ml-2 text-xs font-medium text-slate-500">
                            proposé par VOLTA
                          </span>
                        )}
                      </div>
                    )}
                    {d.offerDetail && (
                      <p className="mt-1 whitespace-pre-line text-xs text-slate-600">{d.offerDetail}</p>
                    )}
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    {/* Les deux boutons n'existent qu'au moment où le dossier
                        attend le client : avant, il n'y a rien à accepter ;
                        après, la prestation court. */}
                    {d.status === 'QUOTE_SENT' && d.offerAmount != null && (
                      <>
                        <button
                          type="button"
                          disabled={repondant === d.id}
                          onClick={() => void repondre(d, true)}
                          className="rounded-lg bg-btp-500 px-4 py-2 text-sm font-semibold text-white transition hover:bg-btp-600 disabled:opacity-50"
                        >
                          Accepter et commander
                        </button>
                        <button
                          type="button"
                          disabled={repondant === d.id}
                          onClick={() => void repondre(d, false)}
                          className="rounded-lg border border-slate-200 px-4 py-2 text-sm font-semibold text-acier-900 transition hover:border-red-300 hover:text-red-700 disabled:opacity-50"
                        >
                          Refuser
                        </button>
                      </>
                    )}
                    {(d.status === 'VALIDATED' || d.status === 'MATCHED') && !d.orderedAt && d.intent !== 'JOIN_TECHNICAL_TEAM' && (
                      <button
                        type="button"
                        disabled={repondant === d.id}
                        onClick={() => void commander(d)}
                        className="rounded-lg bg-btp-500 px-4 py-2 text-sm font-semibold text-white transition hover:bg-btp-600 disabled:opacity-50"
                      >
                        {repondant === d.id ? 'Envoi…' : 'Passer la commande'}
                      </button>
                    )}
                    {d.orderedAt && (
                      <span className="rounded-full bg-emerald-50 px-2.5 py-1 text-xs font-semibold text-emerald-700">
                        Commande passée le {fmtDay(d.orderedAt)}
                      </span>
                    )}
                    {d.orderedAt ? (
                      <SignOrderForm
                        requestId={d.id}
                        reference={d.reference}
                        orderedAt={d.orderedAt}
                        clientSignedAt={d.clientSignedAt}
                        closed={d.status === 'CLOSED'}
                        onSigned={(maj: MyRequestView) => {
                          marquer([maj])
                          patchParcours((liste) => (liste ?? []).map((x) => (x.id === maj.id ? maj : x)))
                        }}
                      />
                    ) : (
                      <OrderFormLink requestId={d.id} reference={d.reference} orderedAt={d.orderedAt} />
                    )}
                    <ContractLink contract={contracts.get(d.id)} />
                    <LinkButton
                      to={`/suivi?ref=${encodeURIComponent(d.reference)}&token=${encodeURIComponent(d.trackingToken)}`}
                      tone="secondary"
                      size="sm"
                    >
                      Suivre
                    </LinkButton>
                  </div>

                  {(d.reponses?.length ?? 0) > 1 && (
                    <details className="w-full border-t border-slate-100 pt-3" open={d.status === 'CLOSED'}>
                      <summary className="cursor-pointer text-xs font-semibold uppercase tracking-wider text-slate-500">
                        Réponses de VOLTA
                      </summary>
                      <div className="mt-2">
                        <ReponsesVolta reponses={d.reponses} intent={d.intent} />
                      </div>
                    </details>
                  )}

                  {/* Le client lit les pièces de sa prestation — elles le
                      concernent — mais ne les verse pas : il la reçoit, il ne
                      l'atteste pas lui-même. */}
                  {(d.status === 'MISSION' || d.status === 'DONE') && (
                    <div className="mt-3 w-full">
                      <ProofPanel requestId={d.id} peutDeposer={false} exigence="close" />
                    </div>
                  )}
                </Card>
              )
            })}
          </div>
        </section>
      ))}

      {!parcoursVivants ? (
        <Card className="p-10 text-center text-sm text-slate-500">
          {error ? 'Vos demandes sont momentanément indisponibles.' : 'Chargement…'}
        </Card>
      ) : parcours.length === 0 && (
        <EmptyState
          icon={Package}
          title="Aucune demande"
          subtitle="Commandez depuis la fiche d'un engin du catalogue, ou déposez une demande."
          action={<LinkButton to="/client/catalogue">Parcourir le catalogue</LinkButton>}
        />
      )}
    </div>
  )
}
