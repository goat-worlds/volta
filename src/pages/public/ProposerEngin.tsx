import { Navigate } from 'react-router-dom'
import { useStore } from '../../store/StoreContext'

/**
 * « Avez-vous des engins à mettre en location ? »
 *
 * Mène à l'espace fournisseur, et seulement là : un fournisseur connecté y
 * entre directement (ajout d'un engin) ; un visiteur passe par la page
 * d'inscription, en mode fournisseur, d'où il peut aussi se connecter. Une fois
 * le compte ouvert, il arrive sur l'ajout d'engin.
 */
export const DESTINATION_FOURNISSEUR = '/supplier/equipment/new'

export default function ProposerEngin() {
  const { currentUser } = useStore()
  if (currentUser?.role === 'SUPPLIER' || currentUser?.role === 'ADMIN') {
    return <Navigate to={DESTINATION_FOURNISSEUR} replace />
  }
  return (
    <Navigate
      to="/inscription"
      replace
      state={{ from: DESTINATION_FOURNISSEUR, motif: 'fournisseur' }}
    />
  )
}
