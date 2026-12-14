import { useEffect, useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { ArrowRight, AtSign, CheckCircle2, User as UserIcon } from 'lucide-react'
import {
  AuthCard,
  CodeInput,
  ErrorNote,
  PasswordField,
  PHONE,
  PHONE_HREF,
  ResendButton,
  passwordStrength,
  primaryButton,
} from '../../components/auth/AuthKit'
import { useStore } from '../../store/StoreContext'
import { HOME_BY_ROLE } from '../../components/RequireRole'
import { retourApresConnexion } from '../../lib/brouillon'
import {
  authMessage,
  confirmResetEmail,
  resendReset,
  resetPassword,
  retryAfter,
  savedReset,
  saveReset,
  startReset,
  verifyReset,
  type ResetStep,
  type SavedReset,
} from '../../services/account'
import type { User } from '../../store/types'

const STEPS = ['Compte', 'E-mail', 'Code', 'Mot de passe']
const ORDER: ResetStep[] = ['identifiant', 'email', 'code', 'motdepasse']

const champ =
  'w-full rounded-lg border border-papier-200 bg-white py-2.5 pl-10 pr-3 text-sm text-acier-900 transition placeholder:text-papier-400 focus:border-btp-400 focus:outline-none focus:ring-2 focus:ring-btp-400/25'
const picto = 'pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-papier-400'

/**
 * Mot de passe oublié.
 *
 * 1. L'identifiant (e-mail ou téléphone).
 * 2. L'adresse du compte, masquée, à compléter : sans la connaître, on ne
 *    déclenche aucun envoi. La réponse est la même que l'adresse soit juste
 *    ou non, et qu'un compte existe ou non.
 * 3. Le code reçu.
 * 4. Le nouveau mot de passe ; les autres sessions sont fermées.
 */
export default function ForgotPassword() {
  const { openSession } = useStore()
  const navigate = useNavigate()
  const location = useLocation()
  const prefill = (location.state as { identifier?: string } | null)?.identifier ?? ''

  const [flow, setFlow] = useState<SavedReset | null>(() => savedReset())
  const [identifier, setIdentifier] = useState(prefill)
  const [email, setEmail] = useState('')
  const [code, setCode] = useState('')
  const [password, setPassword] = useState('')
  const [confirm, setConfirm] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [sending, setSending] = useState(false)
  const [wait, setWait] = useState({ value: 0, at: Date.now() })
  const [done, setDone] = useState<User | null>(null)

  const step: ResetStep = flow?.step ?? 'identifiant'

  useEffect(() => {
    saveReset(flow)
  }, [flow])

  const run = async (action: () => Promise<void>) => {
    setBusy(true)
    setError(null)
    try {
      await action()
    } catch (err) {
      const s = retryAfter(err)
      if (s) setWait({ value: s, at: Date.now() })
      setError(authMessage(err))
      const code = (err as { code?: string }).code
      if (code === 'FLOW_NOT_FOUND' || code === 'RESET_EXPIRED') setFlow(null)
    } finally {
      setBusy(false)
    }
  }

  const restart = () => {
    setFlow(null)
    setEmail('')
    setCode('')
    setPassword('')
    setConfirm('')
    setError(null)
  }

  if (done) {
    return (
      <AuthCard title="Mot de passe modifié">
        <div className="grid justify-items-center gap-4 text-center" role="status">
          <CheckCircle2 size={48} className="text-emerald-500" aria-hidden />
          <p className="text-sm text-papier-700">
            Vous êtes connecté. Vos autres appareils ont été déconnectés ; un e-mail de confirmation vous a été envoyé.
          </p>
          <button
            type="button"
            className={primaryButton}
            onClick={() => navigate(retourApresConnexion() ?? HOME_BY_ROLE[done.role] ?? '/', { replace: true })}
          >
            Accéder à mon espace
          </button>
        </div>
      </AuthCard>
    )
  }

  const current = ORDER.indexOf(step)
  const backToLogin = (
    <Link to="/connexion" className="font-semibold text-btp-600 hover:text-btp-700">
      Retour à la connexion
    </Link>
  )

  if (step === 'identifiant') {
    return (
      <AuthCard
        title="Mot de passe oublié"
        subtitle="Indiquez l’e-mail ou le numéro de votre compte."
        steps={{ labels: STEPS, current }}
        footer={backToLogin}
      >
        <form
          className="grid gap-5"
          onSubmit={(e) => {
            e.preventDefault()
            void run(async () => {
              const v = await startReset(identifier.trim())
              setFlow({ flowId: v.flowId, maskedEmail: v.maskedEmail, step: 'email' })
            })
          }}
        >
          <div>
            <label htmlFor="oubli-identifiant" className="mb-1.5 block text-sm font-medium text-papier-700">
              E-mail ou téléphone
            </label>
            <div className="relative">
              <UserIcon className={picto} aria-hidden />
              <input
                id="oubli-identifiant"
                required
                autoFocus
                autoComplete="username"
                inputMode="email"
                value={identifier}
                onChange={(e) => setIdentifier(e.target.value)}
                placeholder="vous@exemple.ci ou 07 00 00 00 00"
                className={champ}
              />
            </div>
          </div>
          <ErrorNote>{error}</ErrorNote>
          <button type="submit" disabled={busy || !identifier.trim()} className={primaryButton}>
            {busy ? 'Recherche…' : 'Continuer'}
            {!busy && <ArrowRight size={16} aria-hidden />}
          </button>
        </form>
      </AuthCard>
    )
  }

  if (step === 'email' && flow) {
    return (
      <AuthCard
        title="Complétez votre e-mail"
        subtitle={
          <>
            Adresse du compte : <span className="font-mono font-semibold text-acier-900">{flow.maskedEmail}</span>
          </>
        }
        steps={{ labels: STEPS, current }}
        footer={
          <button type="button" onClick={restart} className="font-semibold text-btp-600 hover:text-btp-700">
            Changer d’identifiant
          </button>
        }
      >
        <form
          className="grid gap-5"
          onSubmit={(e) => {
            e.preventDefault()
            void run(async () => {
              const v = await confirmResetEmail(flow.flowId, email.trim())
              setWait({ value: v.resendInSeconds, at: Date.now() })
              setFlow({ ...flow, step: 'code' })
            })
          }}
        >
          <div>
            <label htmlFor="oubli-email" className="mb-1.5 block text-sm font-medium text-papier-700">
              Votre adresse e-mail complète
            </label>
            <div className="relative">
              <AtSign className={picto} aria-hidden />
              <input
                id="oubli-email"
                type="email"
                required
                autoFocus
                autoComplete="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="vous@exemple.ci"
                className={champ}
              />
            </div>
          </div>
          <ErrorNote>{error}</ErrorNote>
          <button type="submit" disabled={busy || !email.trim()} className={primaryButton}>
            {busy ? 'Envoi…' : 'Recevoir un code'}
          </button>
          <p className="text-center text-xs text-papier-600">
            Pas accès à cet e-mail ? Appelez le{' '}
            <a href={PHONE_HREF} className="font-semibold text-acier-900">
              {PHONE}
            </a>
            .
          </p>
        </form>
      </AuthCard>
    )
  }

  if (step === 'code' && flow) {
    const submit = (value = code) =>
      value.length === 6 &&
      !busy &&
      void run(async () => {
        try {
          const { resetToken } = await verifyReset(flow.flowId, value)
          setFlow({ ...flow, step: 'motdepasse', resetToken })
        } catch (err) {
          setCode('')
          throw err
        }
      })
    return (
      <AuthCard
        title="Saisissez le code"
        subtitle="Si l’adresse correspond au compte, un code à 6 chiffres vient d’y être envoyé. Valable 10 minutes."
        steps={{ labels: STEPS, current }}
        footer={
          <button type="button" onClick={restart} className="font-semibold text-btp-600 hover:text-btp-700">
            Recommencer
          </button>
        }
      >
        <form
          className="grid gap-5"
          onSubmit={(e) => {
            e.preventDefault()
            submit()
          }}
        >
          <CodeInput value={code} onChange={setCode} onComplete={(v) => submit(v)} disabled={busy} invalid={!!error} />
          <ErrorNote>{error}</ErrorNote>
          <button type="submit" disabled={busy || code.length !== 6} className={primaryButton}>
            {busy ? 'Vérification…' : 'Valider'}
          </button>
          <div className="grid justify-items-center gap-1 text-center">
            <ResendButton
              seconds={wait}
              busy={sending}
              onResend={() => {
                setSending(true)
                setError(null)
                resendReset(flow.flowId)
                  .then((v) => setWait({ value: v.resendInSeconds, at: Date.now() }))
                  .catch((err) => {
                    const s = retryAfter(err)
                    if (s) setWait({ value: s, at: Date.now() })
                    setError(authMessage(err))
                  })
                  .finally(() => setSending(false))
              }}
            />
            <p className="text-xs text-papier-600">Pensez à regarder dans les courriers indésirables.</p>
          </div>
        </form>
      </AuthCard>
    )
  }

  // Nouveau mot de passe.
  const weak = passwordStrength(password).score < 2
  const mismatch = confirm.length > 0 && confirm !== password
  return (
    <AuthCard
      title="Nouveau mot de passe"
      subtitle="Choisissez un mot de passe que vous n’utilisez nulle part ailleurs."
      steps={{ labels: STEPS, current: 3 }}
      footer={backToLogin}
    >
      <form
        className="grid gap-5"
        onSubmit={(e) => {
          e.preventDefault()
          if (!flow?.resetToken) return
          if (password !== confirm) {
            setError('Les deux mots de passe ne correspondent pas.')
            return
          }
          void run(async () => {
            const res = await resetPassword(flow.resetToken!, password)
            setFlow(null)
            saveReset(null)
            setDone(await openSession(res, 'reset'))
          })
        }}
      >
        <PasswordField
          id="nouveau-motdepasse"
          label="Nouveau mot de passe"
          value={password}
          onChange={setPassword}
          autoComplete="new-password"
          gauge
        />
        <PasswordField
          id="nouveau-motdepasse-confirmation"
          label="Confirmez le mot de passe"
          value={confirm}
          onChange={setConfirm}
          autoComplete="new-password"
        />
        {mismatch && <p className="-mt-3 text-xs font-semibold text-red-700">Les deux saisies diffèrent.</p>}
        <ErrorNote>{error}</ErrorNote>
        <button type="submit" disabled={busy || weak || mismatch || !confirm} className={primaryButton}>
          {busy ? 'Enregistrement…' : 'Enregistrer et me connecter'}
        </button>
      </form>
    </AuthCard>
  )
}
