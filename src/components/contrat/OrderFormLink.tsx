import { saveFile } from '../../native/saveFile'
import { useState } from 'react'
import { FileDown } from 'lucide-react'
import { apiDownload } from '../../store/api'
import { useToast } from '../feedback/Toaster'

/**
 * Expression du besoin en PDF d'une demande commandée. Elle ne se signe pas : seul le contrat se signe.
 *
 * Généré par le serveur à chaque téléchargement, à partir de la demande : le
 * client le retrouve dans son espace, l'équipe dans la console.
 */
export async function downloadOrderForm(requestId: string, reference: string) {
  const { blob, filename } = await apiDownload(`/requests/${requestId}/bon-de-commande`)
  await saveFile(blob, filename ?? `VOLTA-expression-du-besoin-${reference}.pdf`)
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
      title={`Expression du besoin EB-${reference}`}
      className="inline-flex items-center gap-1.5 rounded-lg border border-emerald-200 bg-emerald-50 px-2.5 py-1.5 text-xs font-semibold text-emerald-800 transition hover:bg-emerald-100 disabled:opacity-60"
    >
      <FileDown size={14} aria-hidden />
      {busy ? 'Téléchargement…' : 'Expression du besoin'}
    </button>
  )
}
