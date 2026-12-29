import { useLiveResource } from './useLiveResource'
import { attendFournisseur, attendVolta, type AdminRequestView, type MyRequestView } from '../services/requests'
import { useMemo } from 'react'
import { estOuverte } from '../lib/inspections'
import { dossierAVerifier } from '../lib/dossiers'
import { useStore } from './StoreContext'
import type { Role, User } from './types'

/**
 * Ce qui attend l'utilisateur, rubrique par rubrique.
 *
 * Un compteur global de notifications dit qu'il s'est passé quelque chose, pas
 * ce qu'il reste à faire ni où. Les pastilles de la navigation comptent le
 * travail réellement en attente dans chaque rubrique — les engins à assigner,
 * les rapports à trancher, les devis à chiffrer — et retombent d'elles-mêmes
 * quand ce travail est fait, sans qu'on ait à « marquer comme lu ».
 *
 * Les notifications gardent leur propre pastille : elles disent ce qui vient
 * d'arriver, les rubriques disent ce qui reste ouvert. Les deux ne se
 * remplacent pas.
 *
 * @returns un compte par chemin de navigation ; zéro ou absent n'affiche rien.
 */
export function useShellBadges(role: Role): Record<string, number> {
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

  return useMemo(() => {
    const counts: Record<string, number> = {}
    const me = currentUser?.id
    if (!me) return counts

    if (role === 'SUPPLIER') {
      const mine = equipment.filter((e) => e.supplierId === me)
      counts['/supplier/equipment'] = mine.filter(
        (e) => e.status === 'DRAFT' || e.status === 'CORRECTIONS_REQUESTED',
      ).length
      // Les demandes auxquelles ce fournisseur n'a pas encore répondu.
      counts['/supplier/demandes'] = (demandesFournisseur ?? []).filter(attendFournisseur).length
    }

    if (role === 'TECHNICAL') {
      // Une mission compte tant que son rapport n'est pas parti.
      counts['/technical/missions'] = inspections.filter(
        (i) => i.technicalTeamId === me && estOuverte(i),
      ).length
    }

    if (role === 'ADMIN') {
      // À confier, à trancher, ou bloquées chez un technicien suspendu.
      const suspendus = new Set(users.filter((u) => u.suspendedAt).map((u) => u.id))
      counts['/admin/inspections'] =
        equipment.filter((e) => e.status === 'SUBMITTED' || e.status === 'PENDING_ADMIN_REVIEW').length
        + inspections.filter((i) => estOuverte(i) && suspendus.has(i.technicalTeamId)).length
      counts['/admin/entreprises'] = (dossiers ?? []).filter(dossierAVerifier).length
      counts['/admin/demandes'] = (demandesAdmin ?? []).filter(attendVolta).length
    }

    if (role === 'CLIENT') {
      // Seule une proposition de prix appelle une décision du client.
      counts['/client/demandes'] = (demandesClient ?? []).filter((r) => r.status === 'QUOTE_SENT').length
    }

    return counts
  }, [role, currentUser?.id, equipment, inspections, users, dossiers,
      demandesAdmin, demandesFournisseur, demandesClient])
}
