import { useState } from 'react'
import { setManagementMode, type ManagementMode } from '../../services/requests'
import { useToast } from '../feedback/Toaster'
import type { Equipment } from '../../store/types'

/**
 * Qui gère la location de cet engin.
 *
 * VOLTA : VOLTA accepte la commande et organise la prestation.
 * Fournisseur : VOLTA transmet la commande au propriétaire, qui confirme ou
 * refuse, puis VOLTA valide et confirme au client.
 *
 * Le mode est copié dans chaque commande au moment où elle est passée.
 */
export default function ManagementModeSelect({
  equipment,
  ownerIsSupplier,
}: {
  equipment: Equipment
  ownerIsSupplier: boolean
}) {
  const toast = useToast()
  const deduit: ManagementMode = ownerIsSupplier ? 'SUPPLIER_MANAGED' : 'VOLTA_MANAGED'
  const [mode, setMode] = useState<ManagementMode>(equipment.managementMode ?? deduit)
  const [busy, setBusy] = useState(false)

  const changer = async (next: ManagementMode) => {
    const avant = mode
    setMode(next)
    setBusy(true)
    try {
      await setManagementMode(equipment.id, next)
      toast.success('Mode de gestion enregistré', next === 'VOLTA_MANAGED' ? 'Géré par VOLTA' : 'Géré par le fournisseur')
    } catch (e) {
      setMode(avant)
      toast.fromError(e)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="rounded-lg bg-slate-50 p-4">
      <label className="mb-2 block text-sm font-semibold" htmlFor={`mode-${equipment.id}`}>
        Gestion des commandes
      </label>
      <select
        id={`mode-${equipment.id}`}
        value={mode}
        disabled={busy}
        onChange={(e) => void changer(e.target.value as ManagementMode)}
        className="w-full rounded-lg border border-slate-300 p-2 text-sm"
      >
        <option value="VOLTA_MANAGED">Géré par VOLTA — VOLTA accepte et organise</option>
        <option value="SUPPLIER_MANAGED" disabled={!ownerIsSupplier}>
          Géré par le fournisseur — transmis au propriétaire, qui confirme
        </option>
      </select>
      {!ownerIsSupplier && (
        <p className="mt-1 text-xs text-slate-500">Cet engin n’a pas de fournisseur partenaire.</p>
      )}
    </div>
  )
}
