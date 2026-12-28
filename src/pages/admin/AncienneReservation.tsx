import { Navigate, useSearchParams } from 'react-router-dom'
import { useStore } from '../../store/StoreContext'

/**
 * L'ancienne page « Réservations ».
 *
 * Elle répétait les demandes, avec les mêmes boutons. Les e-mails déjà partis
 * y mènent avec une référence de réservation : on ouvre la demande d'origine.
 */
export default function AncienneReservation() {
  const [params] = useSearchParams()
  const { rentalRequests } = useStore()
  const ref = params.get('ref')
  if (!ref) return <Navigate to="/admin/demandes" replace />
  if (ref.startsWith('DEM-')) return <Navigate to={`/admin/demandes?ref=${encodeURIComponent(ref)}`} replace />

  const demande = /DEM-[\w-]+/.exec(rentalRequests.find((r) => r.reference === ref)?.comment ?? '')?.[0]
  if (demande) return <Navigate to={`/admin/demandes?ref=${encodeURIComponent(demande)}`} replace />
  // Les réservations se chargent encore, ou celle-ci n'existe plus.
  return (
    <p className="py-16 text-center text-sm text-slate-500">
      Recherche de la réservation {ref}…{' '}
      <a href="/admin/demandes" className="font-semibold text-btp-700 hover:underline">Voir toutes les demandes</a>
    </p>
  )
}
