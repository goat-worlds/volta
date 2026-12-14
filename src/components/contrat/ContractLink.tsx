import { useEffect, useState } from 'react'
import { FileDown } from 'lucide-react'
import { apiDownload, apiGet } from '../../store/api'
import { useToast } from '../feedback/Toaster'

/**
 * Contrat PDF émis à la validation d'une demande, d'une réservation ou d'une
 * commande Market.
 *
 * Le serveur le génère et l'envoie par e-mail ; ici on le retrouve, à côté de
 * l'opération qu'il couvre, dans l'espace client comme dans la console.
 */
export interface BookingContract {
  id: string
  reference: string
  sourceType: 'PUBLIC_REQUEST' | 'RENTAL' | 'PURCHASE'
  sourceId: string
  sourceReference: string
  clientName: string | null
  clientEmail: string | null
  subject: string | null
  amount: number | null
  createdAt: string
  emailedAt: string | null
}

/**
 * Les contrats visibles : les siens pour un client, tous pour l'administration.
 * Indexés par identifiant d'origine pour être posés sur chaque ligne.
 */
export function useContracts(scope: 'me' | 'admin', refresh: unknown = null) {
  const [byId, setById] = useState<Map<string, BookingContract>>(new Map())
  useEffect(() => {
    let live = true
    apiGet<BookingContract[]>(scope === 'admin' ? '/admin/contracts' : '/me/contracts')
      .then((list) => {
        if (live) setById(new Map(list.map((c) => [c.sourceId, c])))
      })
      .catch(() => {
        // Sans la liste, aucune ligne n'affiche de lien : rien d'autre ne casse.
      })
    return () => {
      live = false
    }
  }, [scope, refresh])
  return byId
}

export async function downloadContract(c: BookingContract) {
  const { blob, filename } = await apiDownload(`/contracts/${c.id}/pdf`)
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename ?? `VOLTA-contrat-${c.sourceReference}.pdf`
  a.click()
  URL.revokeObjectURL(url)
}

export default function ContractLink({ contract }: { contract: BookingContract | undefined }) {
  const toast = useToast()
  const [busy, setBusy] = useState(false)
  if (!contract) return null
  return (
    <button
      type="button"
      disabled={busy}
      onClick={() => {
        setBusy(true)
        downloadContract(contract)
          .catch((e) => toast.fromError(e))
          .finally(() => setBusy(false))
      }}
      title={`Contrat ${contract.reference}`}
      className="inline-flex items-center gap-1.5 rounded-lg border border-btp-200 bg-btp-50 px-2.5 py-1.5 text-xs font-semibold text-btp-800 transition hover:bg-btp-100 disabled:opacity-60"
    >
      <FileDown size={14} aria-hidden />
      {busy ? 'Téléchargement…' : 'Contrat PDF'}
    </button>
  )
}

/**
 * Filtre « ?ref= » des consoles : un e-mail d'équipe ouvre la console sur le
 * dossier qu'il annonce, sans chercher dans la liste.
 */
export function RefFilterBanner({ value, onClear }: { value: string; onClear: () => void }) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-btp-200 bg-btp-50 px-4 py-2.5 text-sm text-acier-900">
      <span>
        Dossier <span className="font-mono font-semibold">{value}</span>
      </span>
      <button type="button" onClick={onClear} className="font-semibold text-btp-700 hover:underline">
        Tout afficher
      </button>
    </div>
  )
}
