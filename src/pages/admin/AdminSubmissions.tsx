import { useEffect, useMemo, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import ContractLink, { RefFilterBanner, useContracts } from '../../components/contrat/ContractLink'
import OrderFormLink from '../../components/contrat/OrderFormLink'
import {
  CheckCircle2, Copy, Download, Hand, Inbox, KeyRound, Loader2, Paperclip,
  PlayCircle, Receipt, Send, UserPlus, XCircle,
} from 'lucide-react'
import { useLiveResource } from '../../store/useLiveResource'
import { useToast } from '../../components/feedback/Toaster'
import { Button, Card, EmptyState, Modal, PageTitle, StatCard, fmtDay, fmtPrice } from '../../components/ui'
import { useStore } from '../../store/StoreContext'
import type { User } from '../../store/types'
import { parcoursPour } from '../../lib/etapes'
import { SANS_FILTRE, anneesDe, filtreActif, filtrerDemandes, type FiltreDemandes } from '../../lib/filtreDemandes'
import RequestTimeline from '../../components/requests/RequestTimeline'
import ProofPanel from '../../components/requests/ProofPanel'
import ProposerPrix from '../../components/requests/ProposerPrix'
import { reponsesDe } from '../../lib/reponses'
import PriceTable from '../../components/requests/PriceTable'
import { journeyFor } from '../../lib/journeys'
import type { FicheCompte } from './AdminUsers'
import {
  PRIORITY_LABELS,
  REQUEST_FLOW,
  flowIndex,
  requestStatusLabel,
  type RequestKind,
  type RequestStatus,
} from '../../types/domain'
import {
  advanceRequest,
  canTransition,
  acceptOrder,
  takeBackOrder,
  transmitOrder,
  closeRequest,
  completeRequest,
  refuseOrder,
  downloadAttachment,
  proposeOnRequest,
  startRequest,
  transmitRequest,
  getRequestDetail,
  scheduleMeeting,
  selectRequest,
  setOrientation,
  ORIENTATION_LABELS,
  type Orientation,
  type AdminRequestView,
  type AttachmentMeta,
  type ProvisionedAccount,
} from '../../services/requests'

/**
 * Demandes des parcours publics — vues de l'administration.
 *
 * Louer sans compte, acheter en dehors de Volta Market, chercher un
 * technicien, proposer un engin, candidater GOLD, demander un accompagnement,
 * rejoindre l'équipe technique : huit intentions, une seule console. Chaque
 * dossier arrive « Reçu » et n'avance que d'ici — c'est la première page où
 * l'équipe VOLTA voit enfin ce que le site a promis à ses visiteurs.
 */
const KIND_LABELS: Record<RequestKind, string> = {
  RENTAL: 'Location',
  PURCHASE: 'Achat',
  TECHNICIAN: 'Technicien',
  EQUIPMENT_OFFER: 'Offre d’engin',
  CONSTRUCTION: 'Construction',
  SUPPORT: 'Accompagnement',
  GOLD: 'Candidature GOLD',
}

/** Nom lisible de l'intention d'origine — reprend le titre du parcours qui l'a créée. */
function intentLabel(request: AdminRequestView): string {
  return journeyFor(request.intent)?.title ?? request.intent
}

const terminal = (s: RequestStatus) => s === 'DONE' || s === 'CLOSED'

function FilterChip({ active, label, onClick }: { active: boolean; label: string; onClick: () => void }) {
  return (
    <button
      onClick={onClick}
      className={`rounded-full px-3.5 py-1.5 text-xs font-semibold transition ${
        active ? 'bg-acier-900 text-white' : 'bg-white text-slate-600 ring-1 ring-slate-200 hover:bg-slate-50'
      }`}
    >
      {label}
    </button>
  )
}

export default function AdminSubmissions() {
  const { data, loading, error, patch } = useLiveResource<AdminRequestView[]>('/admin/requests')
  const requests = useMemo(() => data ?? [], [data])
  const toast = useToast()

  const [kind, setKind] = useState<RequestKind | 'all'>('all')
  const [vue, setVue] = useState<'cours' | 'historique'>('cours')
  const [filtre, setFiltre] = useState<FiltreDemandes>(SANS_FILTRE)
  const [openId, setOpenId] = useState<string | null>(null)
  const [params, setParams] = useSearchParams()
  const refFilter = params.get('ref')
  const contracts = useContracts('admin', requests.map((r) => r.status).join())

  /*
   * Les compteurs disent où est la balle, pas le détail des rouages.
   *
   * « Reçues » comptait le seul statut RECEIVED, alors qu'une demande
   * transmise à un fournisseur ou prise en charge attend tout autant VOLTA :
   * l'équipe lisait un petit nombre rassurant à côté d'une pile de dossiers
   * ouverts. Trois nombres suffisent : ce qu'on traite, ce qui attend une
   * réponse du client, ce qui est derrière nous.
   */
  const counts = useMemo(() => {
    const chezVolta = (s: RequestStatus) =>
      s === 'RECEIVED' || s === 'QUALIFYING' || s === 'SEARCHING' || s === 'QUOTE_DRAFT'
    return {
      received: requests.filter((r) => chezVolta(r.status)).length,
      inProgress: requests.filter((r) => !terminal(r.status) && !chezVolta(r.status)).length,
      done: requests.filter((r) => terminal(r.status)).length,
    }
  }, [requests])

  // Un dossier fini quitte la file de travail pour l'historique ; il n'est
  // jamais supprimé. Un filtre cherche dans les deux : on ne sait pas toujours
  // si le dossier voulu est clos.
  const cherche = filtreActif(filtre)
  const deLaVue = useMemo(
    () =>
      cherche
        ? filtrerDemandes(requests, filtre)
        : requests.filter((r) => terminal(r.status) === (vue === 'historique')),
    [requests, vue, filtre, cherche],
  )

  const visible = useMemo(
    () =>
      (refFilter
        ? requests.filter((r) => r.reference === refFilter)
        : deLaVue.filter((r) => kind === 'all' || r.kind === kind)
      ).sort((a, b) => b.createdAt.localeCompare(a.createdAt)),
    [requests, deLaVue, kind, refFilter],
  )

  const present = new Set(deLaVue.map((r) => r.kind))
  const changerVue = (v: 'cours' | 'historique') => {
    setVue(v)
    setKind('all')
    setFiltre(SANS_FILTRE)
    if (refFilter) setParams({})
  }
  const filtrer = (patchFiltre: Partial<FiltreDemandes>) => {
    setFiltre((f) => ({ ...f, ...patchFiltre }))
    setKind('all')
    if (refFilter) setParams({})
  }
  const open = requests.find((r) => r.id === openId) ?? null

  const onAdvanced = (updated: AdminRequestView) => {
    patch((current) => (current ?? []).map((r) => (r.id === updated.id ? updated : r)))
  }

  return (
    <div>
      <PageTitle
        title="Demandes et commandes"
        subtitle="Tout le processus au même endroit : prix, fournisseur, démarrage, clôture."
      />

      <div className="mb-6 grid grid-cols-2 gap-3 md:grid-cols-3">
        <StatCard label="En traitement" value={counts.received} icon={Inbox} accent="text-amber-700" />
        <StatCard label="Chez le client" value={counts.inProgress} icon={Loader2} />
        <StatCard label="Terminées ou clôturées" value={counts.done} icon={Inbox} accent="text-slate-600" />
      </div>

      <div role="search" className="mb-4 grid grid-cols-2 items-end gap-3 lg:grid-cols-[1fr_8rem_10.5rem_10.5rem_auto]">
        <label className="col-span-2 block text-xs font-medium text-slate-600 lg:col-span-1">
          Rechercher
          <input
            id="filtre-texte"
            type="search"
            value={filtre.texte}
            onChange={(e) => filtrer({ texte: e.target.value })}
            placeholder="DEM-26-0028, nom ou téléphone"
            className="h-11 w-full rounded-lg border border-slate-300 bg-white px-3 text-base text-acier-900 focus:border-acier-500 focus:outline-none focus:ring-2 focus:ring-acier-200 sm:text-sm"
          />
        </label>
        <label className="col-span-2 block text-xs font-medium text-slate-600 lg:col-span-1">
          Année
          <select
            id="filtre-annee"
            value={filtre.annee}
            onChange={(e) => filtrer({ annee: e.target.value })}
            className="h-11 w-full rounded-lg border border-slate-300 bg-white px-3 text-base text-acier-900 focus:border-acier-500 focus:outline-none focus:ring-2 focus:ring-acier-200 sm:text-sm"
          >
            <option value="">Toutes</option>
            {anneesDe(requests).map((a) => (
              <option key={a} value={a}>
                {a}
              </option>
            ))}
          </select>
        </label>
        <label className="block text-xs font-medium text-slate-600">
          Du
          <input id="filtre-du" type="date" value={filtre.du} onChange={(e) => filtrer({ du: e.target.value })} className="h-11 w-full rounded-lg border border-slate-300 bg-white px-3 text-base text-acier-900 focus:border-acier-500 focus:outline-none focus:ring-2 focus:ring-acier-200 sm:text-sm" />
        </label>
        <label className="block text-xs font-medium text-slate-600">
          Au
          <input id="filtre-au" type="date" value={filtre.au} onChange={(e) => filtrer({ au: e.target.value })} className="h-11 w-full rounded-lg border border-slate-300 bg-white px-3 text-base text-acier-900 focus:border-acier-500 focus:outline-none focus:ring-2 focus:ring-acier-200 sm:text-sm" />
        </label>
        {cherche && (
          <Button tone="secondary" onClick={() => filtrer(SANS_FILTRE)}>
            Effacer
          </Button>
        )}
      </div>

      {cherche && (
        <p role="status" className="mb-3 text-sm text-slate-600">
          {visible.length} demande{visible.length > 1 ? 's' : ''} trouvée{visible.length > 1 ? 's' : ''}, en cours et historique
          compris.
        </p>
      )}

      <div className="mb-3 flex flex-wrap gap-2">
        <FilterChip
          active={!cherche && vue === 'cours'}
          label={`En cours (${requests.length - counts.done})`}
          onClick={() => changerVue('cours')}
        />
        <FilterChip
          active={!cherche && vue === 'historique'}
          label={`Historique (${counts.done})`}
          onClick={() => changerVue('historique')}
        />
      </div>

      <div className="mb-4 flex flex-wrap gap-2">
        <FilterChip active={kind === 'all'} label={`Toutes (${deLaVue.length})`} onClick={() => setKind('all')} />
        {(Object.keys(KIND_LABELS) as RequestKind[])
          .filter((k) => present.has(k))
          .map((k) => (
            <FilterChip
              key={k}
              active={kind === k}
              label={`${KIND_LABELS[k]} (${deLaVue.filter((r) => r.kind === k).length})`}
              onClick={() => setKind(k)}
            />
          ))}
      </div>

      {refFilter && (
        <div className="mb-4">
          <RefFilterBanner value={refFilter} onClear={() => setParams({})} />
        </div>
      )}

      {error && requests.length === 0 && !loading ? (
        <EmptyState icon={Inbox} title="Demandes indisponibles" subtitle="Le serveur a refusé la lecture des demandes." />
      ) : visible.length === 0 && !loading ? (
        <EmptyState
          title={cherche ? 'Aucune demande ne correspond' : 'Aucune demande dans cette vue'}
          subtitle={
            cherche ? 'Modifiez la recherche ou les dates, ou effacez le filtre.' : vue === 'historique'
              ? 'Les dossiers terminés ou clôturés seront conservés ici.'
              : 'Les formulaires publics — location, achat, candidature… — apparaîtront ici dès leur dépôt.'
          }
        />
      ) : (
        <Card className="overflow-x-auto">
          <table className="volta-table w-full text-sm">
            <thead className="border-b border-slate-200 bg-slate-50 text-left text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-3">Référence</th>
                <th className="px-4 py-3">Nature</th>
                <th className="px-4 py-3">Objet</th>
                <th className="px-4 py-3">Contact</th>
                <th className="px-4 py-3">Priorité</th>
                <th className="px-4 py-3">Avancement</th>
                <th className="px-4 py-3 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {visible.map((r) => (
                <tr key={r.id} className="align-top">
                  <td data-label="Référence" className="whitespace-nowrap px-4 py-3 font-mono text-xs font-semibold text-acier-800">
                    {r.reference}
                    <div className="font-sans font-normal text-slate-500">{fmtDay(r.createdAt)}</div>
                  </td>
                  <td data-label="Nature" className="px-4 py-3">
                    <div className="font-medium text-acier-900">{KIND_LABELS[r.kind] ?? r.kind}</div>
                    <div className="text-xs text-slate-400">{intentLabel(r)}</div>
                  </td>
                  <td data-label="Objet" className="max-w-[16rem] px-4 py-3 text-slate-700">{r.subject}</td>
                  <td data-label="Contact" className="px-4 py-3">
                    <div>{r.contact.name}</div>
                    <div className="whitespace-nowrap text-xs text-slate-400">{r.contact.phone}</div>
                  </td>
                  <td data-label="Priorité" className="px-4 py-3 text-xs">{PRIORITY_LABELS[r.priority]}</td>
                  <td data-label="Avancement" className="px-4 py-3">
                    <RequestTimeline status={r.status} compact parcours={parcoursPour(r.intent)} />
                    {r.offerAmount != null && (
                      <div className="mt-1 text-xs font-bold text-btp-700">{fmtPrice(r.offerAmount)}</div>
                    )}
                    {r.orderedAt && (
                      <div className="mt-1 inline-block rounded-full bg-emerald-50 px-2 py-0.5 text-xs font-semibold text-emerald-700">
                        Commande reçue
                      </div>
                    )}
                  </td>
                  <td data-label="Action" className="px-4 py-3 text-right">
                    <div className="flex flex-wrap justify-end gap-1.5">
                      <OrderFormLink requestId={r.id} reference={r.reference} orderedAt={r.orderedAt} />
                      <ContractLink contract={contracts.get(r.id)} />
                      <Button size="sm" onClick={() => setOpenId(r.id)}>
                        Ouvrir
                      </Button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}

      <RequestDetailModal
        request={open}
        onClose={() => setOpenId(null)}
        onAdvanced={(updated) => {
          onAdvanced(updated)
          toast.success('Demande mise à jour', `${updated.reference} est maintenant « ${requestStatusLabel(updated.status, updated.intent)} ».`)
        }}
        onError={(err) => toast.fromError(err)}
      />
    </div>
  )
}

/**
 * Rencontre fixée par VOLTA.
 *
 * C'est la seule information que l'administration ajoute au dossier, et la
 * seule que le candidat attend : elle part directement dans son suivi par
 * référence, sans qu'on ait à le rappeler pour la lui dicter. Vider la date
 * annule le rendez-vous — une rencontre déplacée ne doit pas laisser
 * l'ancienne visible.
 */
function MeetingBox({
  request,
  onSaved,
  onError,
}: {
  request: AdminRequestView
  onSaved: (updated: AdminRequestView) => void
  onError: (err: unknown) => void
}) {
  const [at, setAt] = useState(request.meetingAt ?? '')
  const [note, setNote] = useState(request.meetingNote ?? '')
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    setAt(request.meetingAt ?? '')
    setNote(request.meetingNote ?? '')
  }, [request.id, request.meetingAt, request.meetingNote])

  const save = async () => {
    setSaving(true)
    try {
      onSaved(await scheduleMeeting(request.id, at, note))
    } catch (err) {
      onError(err)
    } finally {
      setSaving(false)
    }
  }

  const field = 'w-full rounded-lg border border-slate-300 p-2 text-sm'

  return (
    <div className="rounded-xl border border-btp-200 bg-btp-50/40 p-4">
      <div className="text-xs font-semibold uppercase tracking-wide text-btp-700">
        Rencontre — visible par le candidat depuis « Suivre ma demande »
      </div>
      <div className="mt-3 grid gap-3 sm:grid-cols-[minmax(0,14rem)_1fr_auto] sm:items-end">
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-500">Date et heure</label>
          <input className={field} placeholder="25 septembre 2026, 10 h" value={at} onChange={(e) => setAt(e.target.value)} />
        </div>
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-500">Lieu et consignes</label>
          <input className={field} placeholder="Bureau VOLTA, Cocody. Pièce d'identité." value={note} onChange={(e) => setNote(e.target.value)} />
        </div>
        <Button onClick={() => void save()} disabled={saving}>
          {saving ? 'Enregistrement…' : request.meetingAt ? 'Mettre à jour' : 'Fixer la rencontre'}
        </Button>
      </div>
      {request.meetingAt && (
        <p className="mt-2 text-xs text-slate-500">
          Le candidat lit « {request.meetingAt} » avec sa référence. Videz la date pour annuler.
        </p>
      )}
    </div>
  )
}

/**
 * Ce que VOLTA peut faire d'une demande, à chaque moment.
 *
 * L'écran listait un bouton par statut atteignable : « Qualification »,
 * « Recherche », « Devis en préparation », « Proposition envoyée »… Ce sont
 * les rouages de la machine, pas des décisions. L'équipe devait traduire ce
 * qu'elle voulait faire — « je passe au fournisseur » — en une étape interne,
 * et deux personnes traduisaient différemment.
 *
 * Il n'y a jamais plus de trois choses à faire, et elles dépendent de où en
 * est le dossier :
 *
 *   à l'arrivée     proposer un prix · transmettre
 *   transmis        on attend le fournisseur · proposer à sa place
 *   proposé         on attend le client
 *   accepté         démarrer la prestation
 *   en cours        clôturer la prestation
 *
 * Une prestation acceptée ou en cours peut aussi être annulée : sa
 * réservation l’est avec elle. C’est le seul écran où ces gestes se font.
 *
 * Aucun statut n'a été ajouté ni retiré : chaque bouton pose un état qui
 * existait déjà.
 */
function DecisionBox({
  request,
  suppliers,
  onAdvanced,
  onError,
}: {
  request: AdminRequestView
  suppliers: { id: string; name: string; company?: string | null; suspendedAt?: string | null }[]
  onAdvanced: (updated: AdminRequestView) => void
  onError: (err: unknown) => void
}) {
  const [busy, setBusy] = useState(false)
  const [ouvert, setOuvert] = useState<'transmettre' | 'chiffrer' | 'annuler' | 'refuser' | null>(null)
  const [supplierId, setSupplierId] = useState('')
  const [note, setNote] = useState('')

  const fermer = () => {
    setOuvert(null)
    setNote('')
  }

  const agir = async (action: () => Promise<AdminRequestView>) => {
    setBusy(true)
    try {
      onAdvanced(await action())
      fermer()
    } catch (err) {
      onError(err)
    } finally {
      setBusy(false)
    }
  }

  const statut = request.status
  const aLArrivee = statut === 'RECEIVED' || statut === 'QUALIFYING'
  const transmis = statut === 'SEARCHING'
  const prisEnCharge = statut === 'QUOTE_DRAFT'
  const propose = statut === 'QUOTE_SENT'
  const accepte = statut === 'VALIDATED' || statut === 'MATCHED'
  const enCours = statut === 'MISSION'
  const fini = statut === 'DONE' || statut === 'CLOSED'

  /** Une demande libre sans prix encore : VOLTA le propose, ou la passe à un fournisseur. */
  const aChiffrer = (aLArrivee || transmis || prisEnCharge) && request.pricing == null

  const destinataire = suppliers.find((s) => s.id === request.supplierId)
  /*
   * Une commande passée depuis la fiche d'un engin arrive avec son prix,
   * calculé depuis le catalogue et figé. Il n'y a rien à chiffrer ni à
   * transmettre : VOLTA accepte ou refuse, sans toucher au montant.
   */
  const commande = request.pricing ?? null
  const commandeEnAttente = commande != null && aLArrivee
  const parFournisseur = request.managementMode === 'SUPPLIER_MANAGED'
  const chezFournisseur = commande != null && transmis
  const fournisseurOk = chezFournisseur && request.supplierDecision === 'ACCEPTED'

  if (fini) {
    return (
      <div className="border-t border-slate-100 pt-4">
        <p className="text-sm text-slate-500">
          Ce dossier est {statut === 'DONE' ? 'terminé' : 'clôturé'}. Il n’attend plus rien.
        </p>
        {/* Les pièces restent consultables après la clôture : c'est même là
            qu'on vient les relire, le jour où quelqu'un conteste. */}
        {statut === 'DONE' && (
          <div className="mt-3">
            <ProofPanel
              requestId={request.id}
              peutDeposer={false}
              exigence={request.kind === 'RENTAL' ? 'aucune' : 'close'}
            />
          </div>
        )}
      </div>
    )
  }

  return (
    <div className="border-t border-slate-100 pt-4">
      <div className="text-xs font-semibold uppercase tracking-wide text-slate-400">
        Décision
      </div>

      {/* L'état du dossier dit en une phrase ce qu'on attend, et de qui. Sans
          elle, l'équipe devait déduire d'un statut si la balle était dans son
          camp ou dans celui d'un autre. */}
      <p className="mt-2 text-sm text-slate-600">
        {commandeEnAttente && (
          <>
            <strong>Nouvelle commande</strong> au prix catalogue —{' '}
            {parFournisseur ? 'engin d’un fournisseur partenaire' : 'engin géré par VOLTA'}.{' '}
            {parFournisseur
              ? 'Transmettez-la au fournisseur, ou acceptez-la si VOLTA s’en charge.'
              : 'Acceptez-la ou refusez-la.'}{' '}
            Le prix est calculé automatiquement et ne se modifie pas.
            {request.supplierDecision === 'REFUSED' && ' Le fournisseur l’a refusée.'}
          </>
        )}
        {chezFournisseur && !fournisseurOk && (
          <>
            Commande transmise à <strong>{destinataire?.company || destinataire?.name || 'le fournisseur'}</strong>.
            On attend sa confirmation.
          </>
        )}
        {fournisseurOk && (
          <>
            <strong>{destinataire?.company || destinataire?.name || 'Le fournisseur'}</strong> a confirmé la
            commande. Validez pour confirmer au client.
          </>
        )}
        {aLArrivee && !commande && request.supplierDecision === 'REFUSED' && 'Le fournisseur a refusé cette demande. '}
        {(aLArrivee || prisEnCharge) && !commande && 'Proposez votre prix : la demande est déjà reprise dans le calcul. Ou transmettez-la à un fournisseur.'}
        {transmis && !commande && (
          <>
            Transmise à <strong>{destinataire?.company || destinataire?.name || 'un fournisseur'}</strong>.
            On attend son prix.
          </>
        )}
        {propose && (
          <>
            Proposition de <strong>{fmtPrice(request.offerAmount ?? 0)}</strong> envoyée. On attend la
            réponse du client.
          </>
        )}
        {accepte && !request.orderedAt && 'Le client a accepté la proposition. On attend qu’il passe la commande.'}
        {accepte && request.orderedAt && (
          <>
            <strong>{commande ? 'Commande acceptée' : 'Commande reçue'}</strong>
            {commande ? '' : ` le ${fmtDay(request.orderedAt)}`}. La prestation peut démarrer.
          </>
        )}
        {enCours && 'La prestation est en cours.'}
      </p>

      {request.offerDetail && (
        <p className="mt-2 whitespace-pre-line rounded-lg bg-slate-50 px-3 py-2 text-xs text-slate-600">{request.offerDetail}</p>
      )}

      {commande && (
        <div className="mt-3">
          <PriceTable pricing={commande} />
          <p className={`mt-2 text-xs font-semibold ${request.clientSignedAt ? 'text-emerald-700' : 'text-amber-700'}`}>
            {request.clientSignedAt
              ? `Bon de commande signé par le client le ${fmtDay(request.clientSignedAt)} · signé par VOLTA par défaut`
              : 'Bon de commande pas encore signé par le client · signé par VOLTA par défaut'}
          </p>
        </div>
      )}

      {/* Les pièces, dès que la prestation court : c'est le moment où elles se
          produisent. Aucune n'est obligatoire.
          Location d'engin : VOLTA n'a pas toujours le bon signé, on ne lui
          demande rien ; elle lit seulement ce que le fournisseur a versé. */}
      {enCours && (
        <div className="mt-3">
          <ProofPanel
            requestId={request.id}
            peutDeposer={request.kind !== 'RENTAL'}
            exigence={request.kind === 'RENTAL' ? 'aucune' : 'facultative'}
          />
        </div>
      )}

      <div className="mt-3 flex flex-wrap gap-2">
        {commandeEnAttente && parFournisseur && (
          <Button size="sm" disabled={busy} onClick={() => void agir(() => transmitOrder(request.id))}>
            <Send size={14} />
            Transmettre au fournisseur
          </Button>
        )}
        {chezFournisseur && !fournisseurOk && (
          <Button
            size="sm"
            tone="success"
            disabled={busy}
            onClick={() => {
              if (!window.confirm('Reprendre cette commande au fournisseur et l’accepter ? Le fournisseur sera prévenu, le client reçoit sa confirmation.')) return
              void agir(() => takeBackOrder(request.id))
            }}
          >
            <Hand size={14} />
            Reprendre et accepter (VOLTA s’en charge)
          </Button>
        )}
        {fournisseurOk && (
          <Button size="sm" tone="success" disabled={busy} onClick={() => void agir(() => acceptOrder(request.id))}>
            <CheckCircle2 size={14} />
            Valider et confirmer au client
          </Button>
        )}
        {(commandeEnAttente || chezFournisseur) && (
          <Button size="sm" tone="danger" disabled={busy} onClick={() => setOuvert('refuser')}>
            <XCircle size={14} />
            Refuser
          </Button>
        )}
        {commandeEnAttente && (
          <Button size="sm" tone="success" disabled={busy} onClick={() => void agir(() => acceptOrder(request.id))}>
            <CheckCircle2 size={14} />
            {parFournisseur ? 'Accepter (VOLTA s’en charge)' : 'Accepter la commande'}
          </Button>
        )}
        {commandeEnAttente && (
          <OrderFormLink requestId={request.id} reference={request.reference} orderedAt={request.orderedAt} />
        )}
        {aChiffrer && (
          <Button size="sm" disabled={busy} onClick={() => setOuvert('chiffrer')}>
            <Receipt size={14} />
            {transmis ? 'Proposer un prix à sa place' : 'Proposer un prix'}
          </Button>
        )}
        {aChiffrer && (
          <Button size="sm" tone="secondary" disabled={busy} onClick={() => setOuvert('transmettre')}>
            <Send size={14} />
            {transmis ? 'Transmettre à un autre' : 'Transmettre au fournisseur'}
          </Button>
        )}
        {accepte && request.orderedAt && (
          <OrderFormLink requestId={request.id} reference={request.reference} orderedAt={request.orderedAt} />
        )}
        {accepte && request.orderedAt && (
          <Button size="sm" tone="success" disabled={busy} onClick={() => void agir(() => startRequest(request.id))}>
            <PlayCircle size={14} />
            Démarrer la prestation
          </Button>
        )}
        {enCours && (
          <Button size="sm" tone="success" disabled={busy} onClick={() => void agir(() => completeRequest(request.id))}>
            <CheckCircle2 size={14} />
            Clôturer la prestation
          </Button>
        )}
        {(accepte || enCours) && (
          <Button size="sm" tone="secondary" disabled={busy} onClick={() => setOuvert('annuler')}>
            <XCircle size={14} />
            Annuler la prestation
          </Button>
        )}
      </div>

      {ouvert === 'transmettre' && (
        <div className="mt-3 space-y-2 rounded-lg border border-slate-200 p-3">
          <label className="block text-sm font-medium text-slate-700" htmlFor="dest-fournisseur">
            À quel fournisseur ?
          </label>
          <select
            id="dest-fournisseur"
            value={supplierId}
            onChange={(e) => setSupplierId(e.target.value)}
            className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm focus:border-acier-500 focus:outline-none focus:ring-2 focus:ring-acier-200"
          >
            <option value="">Choisir…</option>
            {suppliers.filter((s) => !s.suspendedAt && s.id !== request.supplierId).map((s) => (
              <option key={s.id} value={s.id}>
                {s.company || s.name}
              </option>
            ))}
          </select>
          <textarea
            value={note}
            onChange={(e) => setNote(e.target.value)}
            rows={2}
            placeholder="Note pour le fournisseur (facultative)"
            className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm focus:border-acier-500 focus:outline-none focus:ring-2 focus:ring-acier-200"
          />
          <div className="flex justify-end gap-2">
            <Button size="sm" tone="secondary" onClick={fermer} disabled={busy}>
              Annuler
            </Button>
            <Button
              size="sm"
              disabled={busy || !supplierId}
              onClick={() => void agir(() => transmitRequest(request.id, supplierId, note.trim() || undefined))}
            >
              {busy ? 'Envoi…' : 'Transmettre'}
            </Button>
          </div>
        </div>
      )}

      {ouvert === 'chiffrer' && (
        <ProposerPrix
          request={request}
          busy={busy}
          onAnnuler={fermer}
          onEnvoyer={(montant, detail) => void agir(() => proposeOnRequest(request.id, montant, detail))}
        />
      )}

      {ouvert === 'refuser' && (
        <div className="mt-3 space-y-2 rounded-lg border border-red-200 bg-red-50 p-3">
          <p className="text-sm text-red-900">
            La commande sera refusée et le client prévenu par e-mail. Elle reste visible chez lui,
            refusée — elle n’est pas supprimée.
          </p>
          <textarea
            value={note}
            onChange={(e) => setNote(e.target.value)}
            rows={2}
            placeholder="Motif (facultatif), lu par le client"
            className="w-full rounded-lg border border-red-200 px-3 py-2 text-sm focus:border-red-400 focus:outline-none focus:ring-2 focus:ring-red-200"
          />
          <div className="flex justify-end gap-2">
            <Button size="sm" tone="secondary" onClick={fermer} disabled={busy}>
              Annuler
            </Button>
            <Button
              size="sm"
              tone="danger"
              disabled={busy}
              onClick={() => void agir(() => refuseOrder(request.id, note.trim() || undefined))}
            >
              {busy ? 'Envoi…' : 'Refuser la commande'}
            </Button>
          </div>
        </div>
      )}

      {ouvert === 'annuler' && (
        <div className="mt-3 space-y-2 rounded-lg border border-red-200 bg-red-50 p-3">
          <p className="text-sm text-red-900">
            La prestation sera annulée, avec sa réservation, et le client prévenu. Le dossier
            passe dans l’historique, il n’est pas supprimé.
          </p>
          <textarea
            value={note}
            onChange={(e) => setNote(e.target.value)}
            rows={2}
            placeholder="Motif (facultatif), lu par le client"
            className="w-full rounded-lg border border-red-200 px-3 py-2 text-sm focus:border-red-400 focus:outline-none focus:ring-2 focus:ring-red-200"
          />
          <div className="flex justify-end gap-2">
            <Button size="sm" tone="secondary" onClick={fermer} disabled={busy}>
              Retour
            </Button>
            <Button
              size="sm"
              tone="danger"
              disabled={busy}
              onClick={() => void agir(() => closeRequest(request.id, note.trim() || undefined))}
            >
              {busy ? 'Envoi…' : 'Annuler la prestation'}
            </Button>
          </div>
        </div>
      )}
    </div>
  )
}

/**
 * Orientation du candidat, après les rencontres.
 *
 * C'est la décision du responsable académie, et elle a une conséquence
 * mécanique : seule « Équipe technique » ouvre un compte technicien au moment
 * de la validation. Les deux autres orientations versent le candidat au réseau
 * de consultants, sans accès à l'espace technique — auparavant, tout candidat
 * validé devenait technicien, quel qu'ait été le verdict de l'entretien.
 */
function OrientationBox({
  request,
  onSaved,
  onError,
}: {
  request: AdminRequestView
  onSaved: (updated: AdminRequestView) => void
  onError: (err: unknown) => void
}) {
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState<string | null>(null)

  const choose = async (orientation: Orientation | '') => {
    setBusy(orientation || 'clear')
    try {
      onSaved(await setOrientation(request.id, orientation, note))
      setNote('')
    } catch (err) {
      onError(err)
    } finally {
      setBusy(null)
    }
  }

  const current = request.orientation ?? null

  return (
    <div className="rounded-xl border border-acier-200 bg-acier-50/60 p-4">
      <div className="text-xs font-semibold uppercase tracking-wide text-acier-700">
        Orientation après les rencontres — responsable académie
      </div>
      <div className="mt-3 flex flex-wrap gap-2">
        {(Object.keys(ORIENTATION_LABELS) as Orientation[]).map((key) => (
          <button
            key={key}
            type="button"
            disabled={busy !== null}
            onClick={() => void choose(key)}
            className={`rounded-full px-4 py-1.5 text-sm font-semibold transition disabled:opacity-50 ${
              current === key
                ? 'bg-acier-900 text-white'
                : 'border border-slate-300 bg-white text-slate-600 hover:border-acier-500 hover:text-acier-900'
            }`}
          >
            {ORIENTATION_LABELS[key]}
          </button>
        ))}
        {current && (
          <button
            type="button"
            disabled={busy !== null}
            onClick={() => void choose('')}
            className="rounded-full px-3 py-1.5 text-xs font-medium text-slate-500 hover:text-red-600 disabled:opacity-50"
          >
            Effacer
          </button>
        )}
      </div>
      <input
        className="mt-3 w-full rounded-lg border border-slate-300 p-2 text-sm"
        placeholder="Note d’entretien (facultative), consignée dans l’historique du dossier"
        value={note}
        onChange={(e) => setNote(e.target.value)}
      />
      <p className="mt-2 text-xs text-slate-500">
        {current === 'TECHNICIAN'
          ? 'À la validation, un compte Équipe technique sera créé pour ce candidat.'
          : current
            ? 'Aucun compte technicien ne sera créé : ce candidat rejoint le réseau de consultants.'
            : 'Sans orientation, la validation crée un compte Équipe technique par défaut.'}
      </p>
    </div>
  )
}

/** La fiche du candidat : son compte s'il en a un, sinon une création déjà remplie. */
function ficheTechnicien(request: AdminRequestView, users: User[]): FicheCompte {
  const mail = request.contact.email?.trim().toLowerCase()
  const u = users.find((x) => x.id === request.createdUserId) ?? users.find((x) => mail && x.email?.toLowerCase() === mail)
  if (u) {
    // Un fournisseur ou un administrateur garde son rôle : lui seul se changerait à la main.
    const role = u.role === 'CLIENT' ? 'TECHNICAL' : u.role
    return { id: u.id, form: { name: u.name, email: u.email, phone: u.phone, role, company: u.company, city: u.city } }
  }
  const { name, email, phone, city } = request.contact
  return { form: { name, email, phone, city: city || request.location || '' } }
}

function RequestDetailModal({
  request,
  onClose,
  onAdvanced,
  onError,
}: {
  request: AdminRequestView | null
  onClose: () => void
  onAdvanced: (updated: AdminRequestView) => void
  onError: (err: unknown) => void
}) {
  const [attachments, setAttachments] = useState<AttachmentMeta[]>([])
  const [loadingAttachments, setLoadingAttachments] = useState(false)
  const [target, setTarget] = useState<RequestStatus | null>(null)
  const [notes, setNotes] = useState('')
  const [busy, setBusy] = useState(false)
  const [downloadingId, setDownloadingId] = useState<string | null>(null)
  const [provisioned, setProvisioned] = useState<ProvisionedAccount | null>(null)
  // Les comptes sont déjà en mémoire : la fenêtre n'a pas à les redemander
  // pour remplir une liste déroulante de trois entrées.
  const { users } = useStore()
  const fournisseurs = useMemo(
    () => users.filter((u) => u.role === 'SUPPLIER').map((u) => ({ id: u.id, name: u.name, company: u.company, suspendedAt: u.suspendedAt })),
    [users],
  )

  useEffect(() => {
    setTarget(null)
    setNotes('')
    setAttachments([])
    setProvisioned(null)
    if (!request) return
    setLoadingAttachments(true)
    getRequestDetail(request.id)
      .then((detail) => setAttachments(detail.attachments))
      .catch(() => setAttachments([]))
      .finally(() => setLoadingAttachments(false))
  }, [request])

  if (!request) return null

  const allowedTargets = REQUEST_FLOW.filter(
    (status) => status !== request.status && canTransition(request.status, status),
  )
  const entries = reponsesDe(request)

  /** Le dossier est bon : il atteint l'étape où le travail commence, en un geste. */
  const retain = async () => {
    setBusy(true)
    try {
      const result = await selectRequest(request.id, 'Dossier retenu par VOLTA.')
      onAdvanced(result.request)
    } catch (err) {
      onError(err)
    } finally {
      setBusy(false)
    }
  }

  const confirm = async () => {
    if (!target) return
    setBusy(true)
    try {
      const result = await advanceRequest(request.id, target, notes.trim() || undefined)
      onAdvanced(result.request)
      setTarget(null)
      // Un compte vient d'être créé : son mot de passe ne sera plus jamais
      // visible ensuite, la fenêtre reste ouverte le temps qu'il soit relevé.
      if (result.account) {
        setProvisioned(result.account)
      } else {
        onClose()
      }
    } catch (err) {
      onError(err)
    } finally {
      setBusy(false)
    }
  }

  const download = async (a: AttachmentMeta) => {
    setDownloadingId(a.id)
    try {
      await downloadAttachment(request.id, a.id, a.originalName)
    } catch (err) {
      onError(err)
    } finally {
      setDownloadingId(null)
    }
  }

  return (
    <Modal
      open={request !== null}
      onClose={() => (busy ? undefined : onClose())}
      title={`${request.reference} — ${request.subject}`}
      size="large"
    >
      <div className="max-h-[70vh] space-y-5 overflow-y-auto pr-1">
        <div className="grid gap-4 sm:grid-cols-2">
          <div>
            <div className="text-xs font-semibold uppercase tracking-wide text-slate-400">Coordonnées</div>
            <div className="mt-1 text-sm text-acier-900">{request.contact.name}</div>
            {request.contact.company && <div className="text-sm text-slate-600">{request.contact.company}</div>}
            <div className="text-sm text-slate-600">{request.contact.phone}</div>
            <div className="text-sm text-slate-600">{request.contact.email}</div>
            <div className="text-sm text-slate-600">{request.contact.city || request.location || '—'}</div>
          </div>
          <div>
            <div className="text-xs font-semibold uppercase tracking-wide text-slate-400">Avancement</div>
            <div className="mt-2">
              <RequestTimeline status={request.status} parcours={parcoursPour(request.intent)} />
            </div>
          </div>
        </div>

        {/* Rencontre et orientation ne valent que pour une candidature.
            
            La rencontre s'affichait sur tout : une demande de devis se tranche
            sur un prix, pas sur un entretien, et proposer d'y fixer un rendez-vous
            donnait à l'équipe une case à remplir qui n'a pas d'objet — puis au
            client une date qui ne voulait rien dire. Un candidat, lui, se
            rencontre avant d'être retenu. */}
        {request.intent === 'JOIN_TECHNICAL_TEAM' && (
          <>
            <MeetingBox request={request} onSaved={onAdvanced} onError={onError} />
            <OrientationBox request={request} onSaved={onAdvanced} onError={onError} />
            {/* Acceptée puis close, une candidature garde l'accès au compte qu'elle a ouvert. */}
            {!provisioned && (request.createdUserId || flowIndex(request.status) >= flowIndex('VALIDATED')) && (
              <Link
                to="/admin/users"
                state={{ fiche: ficheTechnicien(request, users) }}
                className="inline-flex min-h-11 items-center gap-2 rounded-lg bg-btp-500 px-4 py-2 text-sm font-semibold text-white transition hover:bg-btp-600"
              >
                <UserPlus size={15} />
                Ouvrir son accès technicien
              </Link>
            )}
          </>
        )}

        {entries.length > 0 && (
          <div>
            <div className="text-xs font-semibold uppercase tracking-wide text-slate-400">Réponses du formulaire</div>
            <dl className="mt-2 grid gap-2 sm:grid-cols-2">
              {entries.map(([label, value]) => (
                <div key={label} className="rounded-lg bg-slate-50 px-3 py-2">
                  <dt className="text-xs font-semibold text-slate-500">{label}</dt>
                  <dd className="mt-0.5 whitespace-pre-wrap text-sm text-acier-900">{value}</dd>
                </div>
              ))}
            </dl>
          </div>
        )}

        {(loadingAttachments || attachments.length > 0) && (
          <div>
            <div className="text-xs font-semibold uppercase tracking-wide text-slate-400">Pièces jointes</div>
            {loadingAttachments ? (
              <p className="mt-2 text-sm text-slate-400">Chargement…</p>
            ) : (
              <ul className="mt-2 space-y-1.5">
                {attachments.map((a) => (
                  <li key={a.id} className="flex items-center justify-between rounded-lg bg-slate-50 px-3 py-2 text-sm">
                    <span className="flex min-w-0 items-center gap-2 text-acier-900">
                      <Paperclip size={14} className="shrink-0 text-slate-400" />
                      <span className="truncate">{a.originalName}</span>
                    </span>
                    <Button size="sm" tone="secondary" onClick={() => void download(a)} disabled={downloadingId === a.id}>
                      <Download size={13} />
                      {downloadingId === a.id ? 'Téléchargement…' : 'Télécharger'}
                    </Button>
                  </li>
                ))}
              </ul>
            )}
          </div>
        )}

        {request.notes && (
          <div>
            <div className="text-xs font-semibold uppercase tracking-wide text-slate-400">Historique de traitement</div>
            <pre className="mt-2 whitespace-pre-wrap rounded-lg bg-slate-50 px-3 py-2 text-xs text-slate-600">
              {request.notes}
            </pre>
          </div>
        )}

        {provisioned ? (
          <div className="border-t border-slate-100 pt-4">
            <div className="rounded-lg border border-emerald-200 bg-emerald-50 p-3">
              <div className="flex items-center gap-2 text-sm font-semibold text-emerald-900">
                <KeyRound size={15} />
                Compte équipe technique créé
              </div>
              <p className="mt-1 text-xs text-emerald-800">
                Ce mot de passe ne sera plus jamais affiché : transmettez-le au candidat par un canal
                distinct (téléphone, en main propre) avant de fermer cette fenêtre.
              </p>
              <dl className="mt-3 space-y-1.5 text-sm">
                <div className="flex items-center justify-between gap-2 rounded-md bg-white px-3 py-2">
                  <span className="text-slate-500">Identifiant</span>
                  <span className="font-mono font-semibold text-acier-900">{provisioned.email}</span>
                </div>
                <div className="flex items-center justify-between gap-2 rounded-md bg-white px-3 py-2">
                  <span className="text-slate-500">Mot de passe</span>
                  <span className="flex items-center gap-2">
                    <span className="font-mono font-semibold text-acier-900">{provisioned.temporaryPassword}</span>
                    <button
                      type="button"
                      onClick={() =>
                        void navigator.clipboard?.writeText(
                          `${provisioned.email} / ${provisioned.temporaryPassword}`,
                        )
                      }
                      aria-label="Copier les identifiants"
                      className="rounded p-1 text-slate-400 transition hover:bg-slate-100 hover:text-slate-600"
                    >
                      <Copy size={14} />
                    </button>
                  </span>
                </div>
              </dl>
            </div>
            <div className="mt-3 flex justify-end">
              <Button size="sm" onClick={onClose}>
                Terminé
              </Button>
            </div>
          </div>
        ) : request.intent === 'JOIN_TECHNICAL_TEAM' ? (
          /* Le recrutement garde ses étapes.
             
             Une candidature ne se transmet pas à un fournisseur et ne se
             chiffre pas : elle s'examine, se convoque, s'oriente, et sa
             validation ouvre un compte. Ses dix étapes sont la réalité du
             parcours, pas un rouage à masquer. */
          <div className="border-t border-slate-100 pt-4">
            <div className="text-xs font-semibold uppercase tracking-wide text-slate-400">
              Faire avancer la candidature
            </div>

            {flowIndex(request.status) >= 0 && flowIndex(request.status) < flowIndex('SEARCHING') && (
              <div className="mt-2 rounded-lg border border-emerald-200 bg-emerald-50 p-3">
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <p className="text-sm text-emerald-900">
                    Ce dossier est bon ? Retenez-le, il passe directement à «{' '}
                    {requestStatusLabel('SEARCHING', request?.intent)} ».
                  </p>
                  <Button tone="success" size="sm" disabled={busy} onClick={() => void retain()}>
                    <CheckCircle2 size={14} />
                    {busy ? 'En cours…' : 'Retenir ce dossier'}
                  </Button>
                </div>
              </div>
            )}

            <div className="mt-3 flex flex-wrap gap-2">
              {allowedTargets.map((status) => (
                <Button
                  key={status}
                  size="sm"
                  tone={status === 'CLOSED' ? 'danger' : 'primary'}
                  onClick={() => setTarget(status)}
                >
                  {requestStatusLabel(status, request?.intent)}
                </Button>
              ))}
            </div>

            {target && (
              <div className="mt-3 space-y-2 rounded-lg border border-slate-200 p-3">
                <p className="text-sm text-slate-600">
                  Passage à « {requestStatusLabel(target, request?.intent)} ».
                  {target === 'CLOSED' && ' Cette action est définitive.'}
                  {target === 'VALIDATED' && (
                    <span className="mt-1 block font-medium text-btp-700">
                      Un compte équipe technique sera créé pour ce candidat.
                    </span>
                  )}
                </p>
                <textarea
                  value={notes}
                  onChange={(e) => setNotes(e.target.value)}
                  rows={2}
                  placeholder="Note interne (facultative)"
                  className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm focus:border-acier-500 focus:outline-none focus:ring-2 focus:ring-acier-200"
                />
                <div className="flex justify-end gap-2">
                  <Button size="sm" tone="secondary" onClick={() => setTarget(null)} disabled={busy}>
                    Annuler
                  </Button>
                  <Button size="sm" onClick={() => void confirm()} disabled={busy}>
                    {busy ? 'Envoi…' : 'Confirmer'}
                  </Button>
                </div>
              </div>
            )}
          </div>
        ) : (
          <DecisionBox
            request={request}
            suppliers={fournisseurs}
            onAdvanced={onAdvanced}
            onError={onError}
          />
        )}
      </div>
    </Modal>
  )
}
