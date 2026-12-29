import { useState } from 'react'
import { Button, Modal } from './ui'

/**
 * Confirmer un geste qu'on ne défait pas, ou qui demande une raison.
 *
 * Remplace window.confirm et window.prompt : ces boîtes sont bloquées ou
 * méconnaissables dans l'application mobile, et ne disent rien du produit.
 */
export interface Confirmation {
  title: string
  message: string
  confirmLabel: string
  tone?: 'danger' | 'primary'
  /** Présent : une raison est demandée, et exigée si `required`. */
  reason?: { label: string; required?: boolean }
  action: (reason: string) => Promise<void>
}

export default function ConfirmModal({
  confirmation,
  onClose,
}: {
  confirmation: Confirmation | null
  onClose: () => void
}) {
  return (
    <Modal open={confirmation !== null} onClose={onClose} title={confirmation?.title ?? ''}>
      {confirmation && <Corps key={confirmation.title} c={confirmation} onClose={onClose} />}
    </Modal>
  )
}

function Corps({ c, onClose }: { c: Confirmation; onClose: () => void }) {
  const [reason, setReason] = useState('')
  const [busy, setBusy] = useState(false)
  const run = async () => {
    setBusy(true)
    try {
      await c.action(reason.trim())
      onClose()
    } catch {
      // L'action a déjà montré la raison du refus ; la fenêtre reste ouverte.
    } finally {
      setBusy(false)
    }
  }
  return (
    <form
      onSubmit={(e) => {
        e.preventDefault()
        void run()
      }}
    >
      <p className="text-sm leading-relaxed text-slate-600">{c.message}</p>
      {c.reason && (
        <label className="mt-4 block text-sm font-medium text-slate-700">
          {c.reason.label}
          <textarea
            rows={3}
            value={reason}
            required={c.reason.required}
            onChange={(e) => setReason(e.target.value)}
            className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm font-normal"
          />
        </label>
      )}
      <div className="mt-5 flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
        <Button type="button" tone="secondary" onClick={onClose}>
          Annuler
        </Button>
        <Button type="submit" tone={c.tone ?? 'danger'} disabled={busy || (c.reason?.required && !reason.trim())}>
          {busy ? 'En cours…' : c.confirmLabel}
        </Button>
      </div>
    </form>
  )
}
