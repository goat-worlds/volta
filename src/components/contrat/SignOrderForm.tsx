import { useState } from 'react'
import { CheckCircle2 } from 'lucide-react'
import OrderFormLink from './OrderFormLink'
import { signOrder, type MyRequestView } from '../../services/requests'
import { useToast } from '../feedback/Toaster'

/**
 * Le client consulte son bon de commande et le valide.
 *
 * La case « J'accepte » cochée vaut signature du client pour cette commande ;
 * VOLTA signe par défaut. Une fois signé, il ne reste que le téléchargement.
 */
export default function SignOrderForm({
  requestId,
  reference,
  orderedAt,
  clientSignedAt,
  closed = false,
  onSigned,
}: {
  requestId: string
  reference: string
  orderedAt?: string | null
  clientSignedAt?: string | null
  closed?: boolean
  onSigned?: (updated: MyRequestView) => void
}) {
  const toast = useToast()
  const [coche, setCoche] = useState(false)
  const [busy, setBusy] = useState(false)
  const [signeLe, setSigneLe] = useState<string | null>(clientSignedAt ?? null)

  if (!orderedAt) return null

  if (signeLe || closed) {
    return (
      <div className="flex flex-wrap items-center gap-2">
        <OrderFormLink requestId={requestId} reference={reference} orderedAt={orderedAt} />
        {signeLe && (
          <span className="inline-flex items-center gap-1 rounded-full bg-emerald-50 px-2.5 py-1 text-xs font-semibold text-emerald-700">
            <CheckCircle2 size={13} aria-hidden />
            Bon de commande signé le {new Date(signeLe).toLocaleDateString('fr-FR')}
          </span>
        )}
      </div>
    )
  }

  const valider = async () => {
    setBusy(true)
    try {
      const maj = await signOrder(requestId)
      setSigneLe(maj.clientSignedAt ?? new Date().toISOString())
      toast.success('Bon de commande validé', `${reference} — signé. VOLTA a signé de son côté.`)
      onSigned?.(maj)
    } catch (e) {
      toast.fromError(e)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="w-full rounded-lg border border-amber-200 bg-amber-50 p-3 text-left">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="text-sm font-semibold text-amber-900">Bon de commande à valider</span>
        <OrderFormLink requestId={requestId} reference={reference} orderedAt={orderedAt} />
      </div>
      <label className="mt-2 flex items-start gap-2 text-sm text-acier-900">
        <input
          type="checkbox"
          checked={coche}
          onChange={(e) => setCoche(e.target.checked)}
          className="mt-0.5 h-4 w-4 shrink-0 accent-btp-500"
        />
        <span>
          J’ai consulté le bon de commande {reference} et je l’accepte. Cette case cochée vaut ma
          signature pour cette commande.
        </span>
      </label>
      <button
        type="button"
        disabled={!coche || busy}
        onClick={() => void valider()}
        className="mt-2 rounded-lg bg-btp-500 px-4 py-2 text-sm font-semibold text-white transition hover:bg-btp-600 disabled:opacity-50"
      >
        {busy ? 'Validation…' : 'Valider mon bon de commande'}
      </button>
    </div>
  )
}
