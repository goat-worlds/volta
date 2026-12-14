import { useEffect, useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { CheckCircle2 } from 'lucide-react'
import { AuthCard, CodeInput, ErrorNote, ResendButton, primaryButton } from '../../components/auth/AuthKit'
import { useStore } from '../../store/StoreContext'
import { HOME_BY_ROLE } from '../../components/RequireRole'
import { estRetourPublic, retourApresConnexion } from '../../lib/brouillon'
import { ApiError } from '../../store/api'
import {
  authMessage,
  resendSignup,
  retryAfter,
  savedSignup,
  saveSignup,
  signupStatus,
  verifySignup,
  type SavedSignup,
} from '../../services/account'
import type { User } from '../../store/types'

const STEPS = ['Compte', 'Code', 'Terminé']

/**
 * Saisie du code reçu à l'inscription.
 *
 * On arrive ici après « Créer mon compte », ou depuis la connexion d'un compte
 * pas encore confirmé. Le compte ne s'ouvre qu'une fois le code saisi.
 */
export default function VerifyEmail() {
  const { openSession } = useStore()
  const navigate = useNavigate()
  const location = useLocation()
  const [flow] = useState<SavedSignup | null>(
    () => (location.state as { flow?: SavedSignup } | null)?.flow ?? savedSignup(),
  )
  const [code, setCode] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [info, setInfo] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [sending, setSending] = useState(false)
  const [wait, setWait] = useState({ value: 0, at: Date.now() })
  const [done, setDone] = useState<User | null>(null)
  const [lost, setLost] = useState(false)

  useEffect(() => {
    if (!flow) return
    saveSignup(flow)
    signupStatus(flow.flowId)
      .then((s) => setWait({ value: s.resendInSeconds, at: Date.now() }))
      .catch((err) => {
        if (err instanceof ApiError && (err.code === 'ALREADY_VERIFIED' || err.code === 'FLOW_NOT_FOUND')) {
          setLost(true)
          saveSignup(null)
        }
      })
  }, [flow])

  const destination = (user: User) => {
    const home = HOME_BY_ROLE[user.role] ?? '/'
    const retour = flow?.retour
    return retour && (estRetourPublic(retour) || retour.startsWith(home))
      ? retour
      : (retourApresConnexion() ?? home)
  }

  useEffect(() => {
    if (!done) return
    const target = destination(done)
    const t = window.setTimeout(() => navigate(target, { replace: true }), 1800)
    return () => window.clearTimeout(t)
    // La destination ne dépend que du compte ouvert.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [done])

  const submit = async (value = code) => {
    if (!flow || value.length !== 6 || busy) return
    setBusy(true)
    setError(null)
    setInfo(null)
    try {
      const res = await verifySignup(flow.flowId, value)
      saveSignup(null)
      setDone(await openSession(res, 'signup'))
    } catch (err) {
      setError(authMessage(err))
      setCode('')
    } finally {
      setBusy(false)
    }
  }

  const resend = async () => {
    if (!flow) return
    setSending(true)
    setError(null)
    setInfo(null)
    try {
      const s = await resendSignup(flow.flowId)
      setWait({ value: s.resendInSeconds, at: Date.now() })
      setInfo(`Nouveau code envoyé à ${s.maskedEmail}.`)
      setCode('')
    } catch (err) {
      const s = retryAfter(err)
      if (s) setWait({ value: s, at: Date.now() })
      setError(authMessage(err))
    } finally {
      setSending(false)
    }
  }

  if (done) {
    return (
      <AuthCard title="Adresse confirmée" steps={{ labels: STEPS, current: 2 }}>
        <div className="grid justify-items-center gap-4 text-center" role="status">
          <CheckCircle2 size={48} className="text-emerald-500" aria-hidden />
          <p className="text-sm text-papier-700">
            Bienvenue, <span className="font-semibold">{done.name}</span>. Votre compte est ouvert.
          </p>
          <button
            type="button"
            className={primaryButton}
            onClick={() => navigate(destination(done), { replace: true })}
          >
            Continuer
          </button>
        </div>
      </AuthCard>
    )
  }

  if (!flow || lost) {
    return (
      <AuthCard
        title="Code de confirmation"
        subtitle="Cette demande n’est plus active."
        footer={
          <Link to="/inscription" className="font-semibold text-btp-600 hover:text-btp-700">
            Créer un compte
          </Link>
        }
      >
        <p className="text-center text-sm text-papier-700">
          Connectez-vous : si votre adresse n’est pas encore confirmée, un nouveau code vous sera proposé.
        </p>
        <Link to="/connexion" className={`${primaryButton} mt-5`}>
          Se connecter
        </Link>
      </AuthCard>
    )
  }

  return (
    <AuthCard
      title="Confirmez votre adresse"
      steps={{ labels: STEPS, current: 1 }}
      subtitle={
        <>
          Code envoyé à <span className="font-semibold text-acier-900">{flow.maskedEmail}</span>. Valable 10
          minutes.
        </>
      }
    >
      <form
        onSubmit={(e) => {
          e.preventDefault()
          void submit()
        }}
        className="grid gap-5"
      >
        <CodeInput
          value={code}
          onChange={setCode}
          onComplete={(v) => void submit(v)}
          disabled={busy}
          invalid={!!error}
        />
        <ErrorNote>{error}</ErrorNote>
        {info && (
          <p role="status" className="rounded-lg bg-emerald-50 px-4 py-3 text-sm text-emerald-800">
            {info}
          </p>
        )}
        <button type="submit" disabled={busy || code.length !== 6} className={primaryButton}>
          {busy ? 'Vérification…' : 'Valider'}
        </button>
        <div className="grid justify-items-center gap-1 text-center">
          <ResendButton seconds={wait} onResend={() => void resend()} busy={sending} />
          <p className="text-xs text-papier-600">Pensez à regarder dans les courriers indésirables.</p>
        </div>
      </form>
    </AuthCard>
  )
}
