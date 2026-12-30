import { useLiveResource } from './useLiveResource'
import { attendFournisseur, attendVolta, type AdminRequestView, type MyRequestView } from '../services/requests'
import { useMemo } from 'react'
import { estOuverte } from '../lib/inspections'
import { dossierAVerifier } from '../lib/dossiers'
import { etatDe, useNouveautes } from '../lib/nouveautes'
import { usePastilles, type Attentes } from '../lib/pastillesVues'
import { useStore } from './StoreContext'
import { achatAttendVolta } from '../services/market'
import type { PurchaseRequest, Role, SaleListing, User } from './types'

/**
 * Ce qui attend l'utilisateur, rubrique par rubrique.
 *
 * Les pastilles de la navigation comptent, rubrique par rubrique, ce qui attend
 * et que l'utilisateur n'a pas encore vu. Ouvrir la rubrique les éteint ; elles
 * reviennent pour un nouvel élément ou un changement d'état. Elles comptaient
 * avant tout le travail en attente, lu ou non : on ouvrait, on lisait, et la
 * pastille restait.
 *
 * @returns un compte par chemin de navigation ; zéro ou absent n'affiche rien.
 */
export function useShellBadges(role: Role, chemin: string): Record<string, number> {
  const {
    currentUser, equipment, inspections, users,
  } = useStore()

  // Les demandes et commandes du centre unique : ce qui attend une décision.
  const { data: demandesAdmin } = useLiveResource<AdminRequestView[]>(role === 'ADMIN' ? '/admin/requests' : null)
  const { data: dossiers } = useLiveResource<User[]>(role === 'ADMIN' ? '/admin/companies' : null)
  const { data: demandesFournisseur } = useLiveResource<AdminRequestView[]>(
    role === 'SUPPLIER' ? '/supplier/requests' : null,
  )
  const { data: demandesClient } = useLiveResource<MyRequestView[]>(role === 'CLIENT' ? '/requests/mine' : null)
  const { data: achatsClient } = useLiveResource<PurchaseRequest[]>(role === 'CLIENT' ? '/market/requests/mine' : null)
  // Volta Market : annonces et demandes d'achat, pour VOLTA et pour le vendeur.
  const surMarket = role === 'ADMIN' || role === 'SUPPLIER'
  const { data: annonces } = useLiveResource<SaleListing[]>(surMarket ? '/market/listings/mine' : null)
  const { data: achats } = useLiveResource<PurchaseRequest[]>(surMarket ? '/market/requests' : null)
  const { nouveaux: demandesNouvelles } = useNouveautes('demandes', currentUser?.id, demandesClient)
  const { nouveaux: achatsNouveaux } = useNouveautes('achats', currentUser?.id, achatsClient)

  const attentes = useMemo(() => {
    const a: Attentes = {}
    const me = currentUser?.id
    if (!me) return a

    if (role === 'SUPPLIER') {
      a['/supplier/equipment'] = equipment
        .filter((e) => e.supplierId === me && (e.status === 'DRAFT' || e.status === 'CORRECTIONS_REQUESTED'))
        .map(cle)
      // Les demandes auxquelles ce fournisseur n'a pas encore répondu.
      a['/supplier/demandes'] = demandesFournisseur && demandesFournisseur.filter(attendFournisseur).map(cleDemande)
      // Annonces renvoyées à corriger, et ventes dont VOLTA vérifie la disponibilité.
      a['/supplier/vendre'] = annonces && achats && [
        ...annonces.filter((l) => l.status === 'REJECTED').map(cle),
        ...achats.filter((r) => r.status === 'AVAILABILITY_CHECK').map(cleAchat),
      ]
    }

    if (role === 'TECHNICAL') {
      // Une mission compte tant que son rapport n'est pas parti. Sans l'état :
      // la démarrer soi-même n'est pas une nouvelle.
      a['/technical/missions'] = inspections
        .filter((i) => i.technicalTeamId === me && estOuverte(i))
        .map((i) => i.id)
    }

    if (role === 'ADMIN') {
      // À confier, à trancher, ou bloquées chez un technicien suspendu.
      const suspendus = new Set(users.filter((u) => u.suspendedAt).map((u) => u.id))
      a['/admin/inspections'] = [
        ...equipment.filter((e) => e.status === 'SUBMITTED' || e.status === 'PENDING_ADMIN_REVIEW').map(cle),
        ...inspections
          .filter((i) => estOuverte(i) && suspendus.has(i.technicalTeamId))
          .map((i) => `${i.id}|${i.technicalTeamId}`),
      ]
      a['/admin/entreprises'] = dossiers && dossiers.filter(dossierAVerifier).map((u) => `${u.id}|${u.rccm}|${u.dfe}`)
      // Référencé mais pas encore publié : il ne manque qu'un clic.
      a['/admin/equipment'] = equipment.filter((e) => e.status === 'REFERENCED').map(cle)
      a['/admin/market'] = annonces && achats && [
        ...annonces.filter((l) => l.status === 'SUBMITTED').map(cle),
        ...achats.filter(achatAttendVolta).map(cleAchat),
      ]
      a['/admin/demandes'] = demandesAdmin && demandesAdmin.filter(attendVolta).map(cleDemande)
    }

    if (role === 'CLIENT') {
      // Ce qui a bougé depuis sa dernière visite, et les prix qui attendent sa réponse.
      a['/client/demandes'] = demandesClient && demandesClient
        .filter((r) => r.status === 'QUOTE_SENT' || demandesNouvelles.has(r.id))
        .map((r) => `${r.id}|${etatDe(r)}`)
      a['/client/achats'] = achatsClient && achatsClient
        .filter((p) => ((p.status === 'OFFER' || p.status === 'NEGOTIATION') && p.offerAmount != null) || achatsNouveaux.has(p.id))
        .map((p) => `${p.id}|${etatDe(p)}`)
    }

    return a
  }, [role, currentUser?.id, equipment, inspections, users, dossiers,
      demandesAdmin, demandesFournisseur, demandesClient, achatsClient, annonces, achats, demandesNouvelles, achatsNouveaux])

  return usePastilles(currentUser?.id, attentes, chemin)
}

const cle = (x: { id: string; status: string }) => `${x.id}|${x.status}`
const cleDemande = (r: AdminRequestView) => `${r.id}|${r.status}|${r.supplierDecision ?? ''}`
const cleAchat = (p: PurchaseRequest) => `${p.id}|${p.status}|${p.offerAmount ?? ''}`
