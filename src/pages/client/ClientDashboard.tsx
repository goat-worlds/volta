import { Link } from 'react-router-dom'
import { Package, Receipt, CalendarCheck, CheckCircle2, ArrowRight, Plus } from 'lucide-react'
import { useStore } from '../../store/StoreContext'
import { Card, StatCard, EmptyState, LinkButton, PageTitle, fmtDay, fmtPrice } from '../../components/ui'
import { useLiveResource } from '../../store/useLiveResource'
import { etatCommande, type MyRequestView } from '../../services/requests'
import { badgeDe, parcoursPour } from '../../lib/etapes'
import SignOrderForm from '../../components/contrat/SignOrderForm'

/**
 * Tableau de bord client.
 *
 * Toutes les valeurs viennent de l'API : afficher des compteurs figés donnerait
 * l'illusion d'une activité inexistante, et masquerait précisément ce que le
 * client vient vérifier.
 */
export default function ClientDashboard() {
  const { currentUser } = useStore()
  const { data, error } = useLiveResource<MyRequestView[]>('/requests/mine')

  if (!currentUser) {
    return <EmptyState title="Session expirée" subtitle="Reconnectez-vous pour accéder à votre espace." />
  }

  const toutes = data ?? []
  const fini = (r: MyRequestView) => r.status === 'DONE' || r.status === 'CLOSED'
  const compte = (n: number) => (data ? String(n) : '—')
  // Une demande commandée est déjà listée dans « Mes commandes ».
  const demandes = toutes.filter((r) => !r.orderedAt)

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <PageTitle
          title={`Bonjour, ${currentUser.name}`}
          subtitle="Voici un aperçu de votre activité"
        />
        <LinkButton to="/client/demandes/nouvelle">
          <Plus size={16} />
          Nouvelle demande
        </LinkButton>
      </div>

      <MesCommandes data={data} />

      {error != null && (
        <div className="rounded-lg border border-red-200 bg-red-50 p-4 text-sm text-red-700">
          Vos demandes sont momentanément indisponibles.
        </div>
      )}

      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <StatCard label="En cours" value={compte(toutes.filter((r) => !fini(r)).length)} icon={Package} />
        <StatCard label="Prix à accepter" value={compte(toutes.filter((r) => r.status === 'QUOTE_SENT').length)} icon={Receipt} />
        <StatCard label="Commandes" value={compte(toutes.filter((r) => r.orderedAt).length)} icon={CheckCircle2} />
        <StatCard label="Terminées" value={compte(toutes.filter(fini).length)} icon={CalendarCheck} />
      </div>

      {/* Tout est commandé : la liste du dessus suffit. */}
      {!(data && toutes.length > 0 && demandes.length === 0) && (
      <Card className="p-5">
        <h2 className="mb-4 font-semibold text-slate-900">Demandes récentes</h2>
        {!data ? (
          <p className="py-8 text-center text-sm text-slate-500">Chargement…</p>
        ) : demandes.length === 0 ? (
          <EmptyState
            title="Aucune demande pour le moment"
            subtitle="Parcourez le catalogue et demandez un devis pour l'équipement qui vous intéresse."
            icon={Package}
            action={
              <LinkButton to="/client/catalogue">Parcourir le catalogue</LinkButton>
            }
          />
        ) : (
          <ul className="divide-y divide-slate-100">
            {demandes.slice(0, 5).map((r) => (
              <li key={r.id}>
                <Link
                  to="/client/demandes"
                  className="flex items-center justify-between gap-4 py-3 transition hover:bg-slate-50"
                >
                  <div className="min-w-0">
                    <p className="truncate font-medium text-slate-900">{r.subject}</p>
                    <p className="mt-0.5 text-xs text-slate-500">
                      {r.reference} · déposée le {fmtDay(r.createdAt)}
                    </p>
                  </div>
                  <div className="flex shrink-0 items-center gap-3">
                    <span className="rounded-full bg-slate-100 px-2.5 py-0.5 text-xs font-semibold text-slate-700">
                      {badgeDe(r.status, parcoursPour(r.intent)).libelle}
                    </span>
                    <ArrowRight size={16} className="text-slate-400" />
                  </div>
                </Link>
              </li>
            ))}
          </ul>
        )}
      </Card>
      )}
    </div>
  )
}

/**
 * Les commandes du client, en tête de son espace.
 *
 * Il n'a pas à retenir de numéro : ses commandes sont rattachées à son compte.
 * Bon de commande et suivi sont à un clic de chaque ligne.
 */
function MesCommandes({ data }: { data: MyRequestView[] | null | undefined }) {
  const commandes = (data ?? []).filter((r) => r.orderedAt)
  if (data && commandes.length === 0) return null
  return (
    <Card className="p-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-lg font-bold text-acier-900">Mes commandes</h2>
        <Link to="/client/demandes" className="text-sm font-semibold text-btp-700 hover:underline">
          Tout voir
        </Link>
      </div>
      {!data ? (
        <p className="mt-3 text-sm text-slate-500">Chargement…</p>
      ) : (
        <ul className="mt-3 divide-y divide-slate-100">
          {commandes.slice(0, 5).map((r) => {
            const etat = etatCommande(r)
            const total = r.pricing?.total ?? r.offerAmount
            return (
              <li key={r.id} className="flex flex-wrap items-center justify-between gap-3 py-3">
                <div className="min-w-0">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-xs font-semibold text-slate-500">{r.reference}</span>
                    <span className={`rounded-full px-2 py-0.5 text-xs font-semibold ${etat.classe}`}>{etat.libelle}</span>
                  </div>
                  <div className="mt-0.5 truncate font-medium text-acier-900">{r.subject}</div>
                  <div className="text-xs text-slate-500">
                    Commandée le {fmtDay(r.orderedAt ?? r.createdAt)}
                    {total != null ? ` · ${fmtPrice(total)}` : ''}
                  </div>
                </div>
                <div className="flex flex-wrap items-center gap-2">
                  <SignOrderForm
                    requestId={r.id}
                    reference={r.reference}
                    orderedAt={r.orderedAt}
                    clientSignedAt={r.clientSignedAt}
                    closed={r.status === 'CLOSED'}
                  />
                  <LinkButton
                    to={`/suivi?ref=${encodeURIComponent(r.reference)}&token=${encodeURIComponent(r.trackingToken)}`}
                    tone="secondary"
                    size="sm"
                  >
                    Suivre
                  </LinkButton>
                </div>
              </li>
            )
          })}
        </ul>
      )}
    </Card>
  )
}
