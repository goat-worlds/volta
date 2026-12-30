import { saveFile } from '../../native/saveFile'
import { useState } from 'react'
import { FileDown } from 'lucide-react'
import { apiDownload } from '../../store/api'
import { useToast } from '../feedback/Toaster'

/** Proposer un engin, un catalogue ou sa candidature n'est pas exprimer un besoin. */
const SANS_BESOIN = new Set(['JOIN_TECHNICAL_TEAM', 'OFFER_EQUIPMENT', 'LIST_CATALOG', 'BECOME_GOLD'])

/** Même règle que le serveur (BesoinClient.existe) : dès le dépôt, pour tous les services. */
export const aExpressionDuBesoin = (r: { intent?: string | null; status: string }) =>
  !SANS_BESOIN.has(r.intent ?? '') && r.status !== 'PENDING_VERIFICATION' && r.status !== 'EXPIRED'

/**
 * Expression du besoin en PDF, d'une demande ou d'un achat Market. Elle ne se signe pas : seul le contrat se signe.
 *
 * Généré par le serveur à chaque téléchargement, à partir de la demande : le
 * client le retrouve dans son espace, l'équipe dans la console.
 */
export async function downloadOrderForm(requestId: string, reference: string, market = false) {
  const { blob, filename } = await apiDownload(
    market ? `/market/requests/${requestId}/expression-du-besoin` : `/requests/${requestId}/bon-de-commande`,
  )
  await saveFile(blob, filename ?? `VOLTA-expression-du-besoin-${reference}.pdf`)
}

export default function OrderFormLink({
  requestId,
  reference,
  demande,
  market = false,
}: {
  requestId: string
  reference: string
  /** La demande, pour savoir si elle exprime un besoin ; inutile pour un achat Market. */
  demande?: { intent?: string | null; status: string }
  market?: boolean
}) {
  const toast = useToast()
  const [busy, setBusy] = useState(false)
  if (!market && (!demande || !aExpressionDuBesoin(demande))) return null
  return (
    <button
      type="button"
      disabled={busy}
      onClick={() => {
        setBusy(true)
        downloadOrderForm(requestId, reference, market)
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
