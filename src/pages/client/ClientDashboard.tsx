import { useState } from 'react'
import { Package, Receipt, CalendarCheck, CheckCircle2 } from 'lucide-react'
import { useStore } from '../../store/StoreContext'
import type { PurchaseRequest } from '../../store/types'
import { Card, CopyRef, StatCard, EmptyState, LinkButton, PageTitle, fmtDay, fmtPrice } from '../../components/ui'
import { useLiveResource } from '../../store/useLiveResource'
import type { MyRequestView } from '../../services/requests'
import { lignesRecap, type LigneRecap } from '../../lib/recap'
import BandeauNouveautes from '../../components/requests/BandeauNouveautes'
import { useNouveautes } from '../../lib/nouveautes'
import GuideCards from '../../components/GuideCards'
import OrderFormLink from '../../components/contrat/OrderFormLink'

/**
 * Tableau de bord client : le récapitulatif de ses devis et de ses commandes.
 *
 * Demandes et achats Volta Market dans les mêmes tableaux. Toutes les valeurs
 * viennent de l'API ; répondre à un prix se fait sur la page du dossier.
 */
export default function ClientDashboard() {
  const { currentUser } = useStore()
  const { data: demandes, error: e1 } = useLiveResource<MyRequestView[]>('/requests/mine')
  const { data: achats, error: e2 } = useLiveResource<PurchaseRequest[]>('/market/requests/mine')

  const { nouveaux: nDemandes } = useNouveautes('demandes', currentUser?.id, demandes)
  const { nouveaux: nAchats } = useNouveautes('achats', currentUser?.id, achats)
  const nouveautes = nDemandes.size + nAchats.size

  if (!currentUser) {
    return <EmptyState title="Session expirée" subtitle="Reconnectez-vous pour accéder à votre espace." />
  }

  const erreur = e1 != null || e2 != null
  const charge = (demandes != null || e1 != null) && (achats != null || e2 != null)
  const lignes = lignesRecap(demandes ?? [], achats ?? [])
  const devis = lignes.filter((l) => !l.commande)
  const commandes = lignes.filter((l) => l.commande)
  const compte = (n: number) => (charge ? String(n) : '—')

  return (
    <div className="space-y-6">
      <PageTitle title={`Bonjour, ${currentUser.name}`} subtitle="Le récapitulatif de vos devis et de vos commandes" />

      {nouveautes > 0 && (
        <BandeauNouveautes
          nombre={nouveautes}
          email={currentUser.email}
          action={
            <LinkButton to={nDemandes.size > 0 ? '/client/demandes' : '/client/achats'}>
              {nDemandes.size > 0 ? 'Voir mes demandes' : 'Voir mes achats'}
            </LinkButton>
          }
        />
      )}

      {erreur && (
        <div role="alert" className="rounded-lg border border-red-200 bg-red-50 p-4 text-sm text-red-700">
          Une partie de vos dossiers est momentanément indisponible.
        </div>
      )}

      <div className="grid grid-cols-2 gap-3 md:gap-4 lg:grid-cols-4">
        <StatCard label="En attente du prix" value={compte(devis.filter((l) => !l.fini && !l.aRepondre).length)} icon={Package} />
        <StatCard label="Prix à accepter" value={compte(devis.filter((l) => l.aRepondre).length)} icon={Receipt} />
        <StatCard label="Commandes en cours" value={compte(commandes.filter((l) => !l.fini).length)} icon={CheckCircle2} />
        <StatCard label="Commandes terminées" value={compte(commandes.filter((l) => l.terminee).length)} icon={CalendarCheck} />
      </div>

      {!charge ? (
        <Card className="p-10 text-center text-sm text-slate-500">Chargement…</Card>
      ) : lignes.length === 0 ? (
        !erreur && (
          <EmptyState
            title="Aucun devis ni commande"
            subtitle="Parcourez le catalogue et demandez un devis pour l'équipement qui vous intéresse."
            icon={Package}
            action={<LinkButton to="/client/catalogue">Parcourir le catalogue</LinkButton>}
          />
        )
      ) : (
        <>
          <Recap titre="Mes devis" vide="Aucun devis en cours." lignes={devis} />
          <Recap titre="Mes commandes" vide="Aucune commande pour le moment." lignes={commandes} total />
        </>
      )}

      <GuideCards role="CLIENT" />
    </div>
  )
}

/** Au-delà, la liste se déplie : le tableau de bord reste lisible. */
const VISIBLES = 8

function Recap({ titre, vide, lignes, total = false }: { titre: string; vide: string; lignes: LigneRecap[]; total?: boolean }) {
  const [tout, setTout] = useState(false)
  // Une commande refusée ou annulée ne compte pas dans ce que le client engage.
  const somme = lignes.reduce((s, l) => s + (l.annulee ? 0 : (l.montant ?? 0)), 0)
  return (
    <Card>
      <div className="flex flex-wrap items-center justify-between gap-2 px-4 py-4">
        <h2 className="text-lg font-bold text-acier-900">
          {titre} ({lignes.length})
        </h2>
        {total && somme > 0 && (
          <span className="text-sm text-slate-600">
            Total : <strong className="text-acier-900">{fmtPrice(somme)}</strong>
          </span>
        )}
      </div>
      {lignes.length === 0 ? (
        <p className="border-t border-slate-100 px-4 py-6 text-sm text-slate-500">{vide}</p>
      ) : (
        <table className="volta-table w-full text-sm">
          <thead className="border-y border-slate-200 bg-slate-50 text-left text-xs uppercase text-slate-500">
            <tr>
              <th className="px-4 py-3">Dossier</th>
              <th className="px-4 py-3">Référence</th>
              <th className="px-4 py-3">Date</th>
              <th className="px-4 py-3">Montant</th>
              <th className="px-4 py-3">État</th>
              <th className="px-4 py-3 text-right">Action</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {(tout ? lignes : lignes.slice(0, VISIBLES)).map((l) => (
              <tr key={l.id}>
                <td data-label="Dossier" className="px-4 py-3 font-medium text-acier-900">{l.objet}</td>
                <td data-label="Référence" className="whitespace-nowrap px-4 py-3"><CopyRef value={l.reference} /></td>
                <td data-label="Date" className="whitespace-nowrap px-4 py-3 text-slate-600">{fmtDay(l.date)}</td>
                <td data-label="Montant" className="whitespace-nowrap px-4 py-3 font-semibold text-acier-900">
                  {l.montant != null ? fmtPrice(l.montant) : '—'}
                </td>
                <td data-label="État" className="px-4 py-3">
                  <span className={`rounded-full px-2.5 py-0.5 text-xs font-semibold ${l.classe}`}>{l.etat}</span>
                </td>
                <td data-label="" className="px-4 py-3">
                  <div className="flex flex-wrap items-center justify-end gap-2">
                    {l.demande && <OrderFormLink requestId={l.id} reference={l.reference} orderedAt={l.demande.orderedAt} />}
                    <LinkButton to={l.lien} tone={l.aRepondre || l.aSigner ? 'primary' : 'secondary'} size="sm">
                      {l.aRepondre ? 'Répondre' : l.aSigner ? 'Signer' : 'Voir'}
                    </LinkButton>
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {lignes.length > VISIBLES && (
        <button
          type="button"
          onClick={() => setTout((v) => !v)}
          className="w-full border-t border-slate-100 px-4 py-3 text-sm font-semibold text-btp-700 hover:bg-slate-50"
        >
          {tout ? 'Réduire' : `Tout afficher (${lignes.length})`}
        </button>
      )}
    </Card>
  )
}
