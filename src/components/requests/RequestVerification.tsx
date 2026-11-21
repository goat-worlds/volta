import { useEffect, useRef, useState } from 'react'
import { ShieldCheck } from 'lucide-react'
import { sendRequestCode, verifyRequestCode, type RequestCodeStatus, type RequestReceipt } from '../../services/requests'

/**
 * Saisie du code de vérification d'une demande déposée.
 *
 * Le premier code part tout seul à l'affichage. Le SMS ne contient que le
 * code (jamais de lien) ; sans mobile ivoirien, il arrive par e-mail. Le
 * navigateur n'affirme rien : seul le serveur dit si le code est bon.
 */
export function RequestVerification({ receipt, onVerified }: { receipt: RequestReceipt; onVerified: () => void }) {
  const [status, setStatus] = useState<RequestCodeStatus | null>(null)
  const [code, setCode] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [now, setNow] = useState(() => Date.now())
  const [resendAt, setResendAt] = useState(0)
  const started = useRef(false)

  useEffect(() => {
    const t = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(t)
  }, [])

  async function send() {
    setError(null)
    setBusy(true)
    try {
      const s = await sendRequestCode(receipt.reference, receipt.trackingToken)
      setStatus(s)
      setCode('')
      setResendAt(Date.now() + 60_000)
    } catch (err) {
      setError(err instanceof Error ? err.message : "Le code n'a pas pu être envoyé")
    } finally {
      setBusy(false)
    }
  }

  useEffect(() => {
    if (started.current) return
    started.current = true
    void send()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  async function verify(value: string) {
    if (!/^\d{6}$/.test(value)) return
    setError(null)
    setBusy(true)
    try {
      const s = await verifyRequestCode(receipt.reference, receipt.trackingToken, value)
      if (s.state === 'VERIFIED') onVerified()
      else setStatus(s)
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Code refusé')
      setCode('')
    } finally {
      setBusy(false)
    }
  }

  const expiresIn = status?.expiresAt ? Math.max(0, Math.round((Date.parse(status.expiresAt) - now) / 1000)) : 0
  const resendIn = Math.max(0, Math.round((resendAt - now) / 1000))
  const mmss = (s: number) => `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`

  return (
    <div className="rounded-2xl border border-papier-200 bg-white p-6 text-center shadow-sm sm:p-10">
      <span className="mx-auto flex h-16 w-16 items-center justify-center rounded-full bg-amber-50 text-amber-600">
        <ShieldCheck size={30} />
      </span>
      <h1 className="volta-display mt-6 text-2xl text-acier-900 sm:text-3xl">Confirmez votre demande</h1>
      <p className="mx-auto mt-3 max-w-md text-sm leading-relaxed text-papier-700">
        {status?.sentTo
          ? `Saisissez le code à 6 chiffres envoyé par ${status.sentTo}.`
          : 'Nous vous envoyons un code à 6 chiffres.'}{' '}
        Votre demande {receipt.reference} ne part chez VOLTA qu’après cette étape.
      </p>

      <form
        className="mx-auto mt-6 max-w-xs"
        onSubmit={(e) => {
          e.preventDefault()
          void verify(code)
        }}
      >
        <label htmlFor="request-otp" className="sr-only">Code de vérification</label>
        <input
          id="request-otp"
          inputMode="numeric"
          autoComplete="one-time-code"
          pattern="[0-9]{6}"
          maxLength={6}
          value={code}
          disabled={busy}
          onChange={(e) => {
            const v = e.target.value.replace(/\D/g, '').slice(0, 6)
            setCode(v)
            if (v.length === 6) void verify(v)
          }}
          className="w-full rounded-xl border border-papier-300 px-4 py-3 text-center text-2xl font-bold tracking-[0.5em] text-acier-900 focus:border-amber-500 focus:outline-none focus:ring-2 focus:ring-amber-200"
          aria-describedby="request-otp-help"
        />
        <p id="request-otp-help" className="mt-2 text-xs text-papier-600">
          {status?.expiresAt && expiresIn > 0
            ? `Code valable encore ${mmss(expiresIn)}.`
            : status?.expiresAt
              ? 'Code expiré : demandez-en un nouveau.'
              : ' '}
        </p>
        {error && (
          <p role="alert" className="mt-3 rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700">{error}</p>
        )}
        <button
          type="submit"
          disabled={busy || code.length !== 6}
          className="mt-4 w-full rounded-xl bg-acier-900 px-4 py-3 font-semibold text-white disabled:opacity-50"
        >
          {busy ? 'Vérification…' : 'Valider le code'}
        </button>
        <button
          type="button"
          onClick={() => void send()}
          disabled={busy || resendIn > 0}
          className="mt-3 text-sm font-semibold text-amber-700 underline underline-offset-2 disabled:text-papier-500 disabled:no-underline"
        >
          {resendIn > 0 ? `Renvoyer un code dans ${resendIn} s` : 'Renvoyer un code'}
        </button>
      </form>
      <p className="mt-6 text-xs text-papier-600">
        VOLTA ne vous demandera jamais ce code par téléphone. Nos SMS ne contiennent jamais de lien.
      </p>
    </div>
  )
}
