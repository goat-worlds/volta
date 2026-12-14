import { useState } from 'react'
import { FileDown } from 'lucide-react'
import { apiDownload } from '../../store/api'
import { useToast } from '../feedback/Toaster'

/**
 * Bon de commande PDF d'une demande commandée.
 *
 * Généré par le serveur à chaque téléchargement, à partir de la demande : le
 * client le retrouve dans son espace, l'équipe dans la console.
 */
export async function downloadOrderForm(requestId: string, reference: string) {
  const { blob, filename } = await apiDownload(`/requests/${requestId}/bon-de-commande`)
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename ?? `VOLTA-bon-de-commande-${reference}.pdf`
  a.click()
  URL.revokeObjectURL(url)
}

export default function OrderFormLink({
  requestId,
  reference,
  orderedAt,
}: {
  requestId: string
  reference: string
  orderedAt?: string | null
}) {
  const toast = useToast()
  const [busy, setBusy] = useState(false)
  if (!orderedAt) return null
  return (
    <button
      type="button"
      disabled={busy}
      onClick={() => {
        setBusy(true)
        downloadOrderForm(requestId, reference)
          .catch((e) => toast.fromError(e))
          .finally(() => setBusy(false))
      }}
      title={`Bon de commande BC-${reference}`}
      className="inline-flex items-center gap-1.5 rounded-lg border border-emerald-200 bg-emerald-50 px-2.5 py-1.5 text-xs font-semibold text-emerald-800 transition hover:bg-emerald-100 disabled:opacity-60"
    >
      <FileDown size={14} aria-hidden />
      {busy ? 'Téléchargement…' : 'Bon de commande'}
    </button>
  )
}
