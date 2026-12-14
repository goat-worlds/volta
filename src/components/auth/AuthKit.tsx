import { useEffect, useId, useRef, useState, type ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { ArrowLeft, Check, Eye, EyeOff, Lock, Mail, Phone } from 'lucide-react'
import { EMAIL_PRO } from '../../lib/siteNav'
import Logo from '../Logo'

/**
 * Les briques des pages de compte : carte centrée, étapes, saisie du code,
 * renvoi minuté, mot de passe avec jauge.
 *
 * Connexion, inscription, code, mot de passe oublié : toutes partagent ce
 * cadre, pour qu'on reconnaisse VOLTA d'une étape à l'autre et que l'aide
 * soit toujours au même endroit.
 */

export const PHONE = '05 00 98 13 13'
export const PHONE_HREF = 'tel:+2250500981313'

export function AuthCard({
  title,
  subtitle,
  steps,
  children,
  footer,
}: {
  title: string
  subtitle?: ReactNode
  steps?: { labels: string[]; current: number }
  children: ReactNode
  footer?: ReactNode
}) {
  return (
    <div className="min-h-[calc(100svh-4rem)] bg-papier-50 px-4 py-8 sm:py-14">
      <div className="mx-auto max-w-md">
        <div className="rounded-2xl border border-papier-200 bg-white p-6 shadow-sm sm:p-8">
          <div className="flex flex-col items-center text-center">
            <Link to="/" aria-label="VOLTA, accueil">
              <Logo tone="light" />
            </Link>
            {steps && <StepIndicator labels={steps.labels} current={steps.current} />}
            <h1 className="mt-5 text-2xl font-bold text-acier-900">{title}</h1>
            {subtitle && <div className="mt-1.5 text-sm text-papier-600">{subtitle}</div>}
          </div>
          <div className="mt-6">{children}</div>
          {footer && <div className="mt-6 text-center text-sm text-papier-600">{footer}</div>}
        </div>
        <HelpLine />
      </div>
    </div>
  )
}

/** « Besoin d'aide ? » et le retour à l'accueil, sous chaque carte. */
export function HelpLine() {
  return (
    <div className="mt-5 flex flex-col items-center gap-2 text-sm text-papier-600 sm:flex-row sm:justify-between">
      <Link to="/" className="inline-flex items-center gap-1.5 hover:text-acier-900">
        <ArrowLeft size={14} aria-hidden /> Retour à l’accueil
      </Link>
      <span className="inline-flex flex-wrap items-center justify-center gap-x-3 gap-y-1">
        <a href={PHONE_HREF} className="inline-flex items-center gap-1.5 hover:text-acier-900">
          <Phone size={14} aria-hidden /> Besoin d’aide ? <span className="font-semibold">{PHONE}</span>
        </a>
        <a href={EMAIL_PRO.lien} className="inline-flex items-center gap-1.5 font-semibold hover:text-acier-900">
          <Mail size={14} aria-hidden /> {EMAIL_PRO.affiche}
        </a>
      </span>
    </div>
  )
}

export function StepIndicator({ labels, current }: { labels: string[]; current: number }) {
  return (
    <ol className="mt-5 flex items-center gap-2" aria-label={`Étape ${current + 1} sur ${labels.length}`}>
      {labels.map((label, i) => {
        const done = i < current
        const active = i === current
        return (
          <li key={label} className="flex items-center gap-2">
            <span
              aria-current={active ? 'step' : undefined}
              title={label}
              className={`grid size-7 place-items-center rounded-full text-xs font-bold ${
                done
                  ? 'bg-emerald-500 text-white'
                  : active
                    ? 'bg-btp-500 text-white'
                    : 'bg-papier-100 text-papier-500'
              }`}
            >
              {done ? <Check size={14} strokeWidth={3} aria-hidden /> : i + 1}
              <span className="sr-only">
                {label}
                {done ? ' (fait)' : active ? ' (en cours)' : ''}
              </span>
            </span>
            {i < labels.length - 1 && (
              <span aria-hidden className={`h-0.5 w-6 rounded ${done ? 'bg-emerald-400' : 'bg-papier-200'}`} />
            )}
          </li>
        )
      })}
    </ol>
  )
}

/**
 * Six cases pour six chiffres.
 *
 * Un code collé (depuis l'e-mail ou la suggestion du clavier) se répartit tout
 * seul ; `autocomplete="one-time-code"` laisse le téléphone le proposer. La
 * saisie complète appelle `onComplete`.
 */
export function CodeInput({
  value,
  onChange,
  onComplete,
  disabled,
  invalid,
  label = 'Code à 6 chiffres',
}: {
  value: string
  onChange: (v: string) => void
  onComplete?: (v: string) => void
  disabled?: boolean
  invalid?: boolean
  label?: string
}) {
  const refs = useRef<(HTMLInputElement | null)[]>([])
  const id = useId()
  const digits = Array.from({ length: 6 }, (_, i) => value[i] ?? '')

  const set = (next: string, focus: number) => {
    const clean = next.replace(/\D/g, '').slice(0, 6)
    onChange(clean)
    refs.current[Math.min(focus, 5)]?.focus()
    if (clean.length === 6) onComplete?.(clean)
  }

  return (
    <fieldset disabled={disabled}>
      <legend id={id} className="sr-only">
        {label}
      </legend>
      <div className="flex justify-center gap-2 sm:gap-3" role="group" aria-labelledby={id}>
        {digits.map((d, i) => (
          <input
            key={i}
            ref={(el) => {
              refs.current[i] = el
            }}
            value={d}
            inputMode="numeric"
            pattern="[0-9]*"
            autoComplete={i === 0 ? 'one-time-code' : 'off'}
            aria-label={`Chiffre ${i + 1} sur 6`}
            aria-invalid={invalid || undefined}
            autoFocus={i === 0}
            onFocus={(e) => e.target.select()}
            onChange={(e) => {
              const typed = e.target.value.replace(/\D/g, '')
              if (typed.length > 1) {
                // Saisie automatique ou collage dans une case : on répartit.
                set(value.slice(0, i) + typed, i + typed.length)
                return
              }
              const arr = digits.slice()
              arr[i] = typed
              set(arr.join(''), typed ? i + 1 : i)
            }}
            onKeyDown={(e) => {
              if (e.key === 'Backspace' && !digits[i] && i > 0) {
                e.preventDefault()
                const arr = digits.slice()
                arr[i - 1] = ''
                set(arr.join(''), i - 1)
              } else if (e.key === 'ArrowLeft' && i > 0) {
                refs.current[i - 1]?.focus()
              } else if (e.key === 'ArrowRight' && i < 5) {
                refs.current[i + 1]?.focus()
              }
            }}
            onPaste={(e) => {
              const pasted = e.clipboardData.getData('text').replace(/\D/g, '')
              if (!pasted) return
              e.preventDefault()
              set(pasted, pasted.length)
            }}
            className={`h-14 w-11 rounded-xl border-2 bg-white text-center font-mono text-2xl font-bold text-acier-900 transition focus:outline-none focus:ring-2 sm:w-12 ${
              invalid
                ? 'border-red-400 focus:border-red-500 focus:ring-red-200'
                : 'border-papier-200 focus:border-btp-500 focus:ring-btp-200'
            } disabled:bg-papier-50`}
          />
        ))}
      </div>
    </fieldset>
  )
}

/** « Renvoyer le code », grisé tant que le délai court, avec le décompte. */
export function ResendButton({
  seconds,
  onResend,
  busy,
}: {
  /** Délai annoncé par le serveur ; change à chaque envoi. */
  seconds: { value: number; at: number }
  onResend: () => void
  busy?: boolean
}) {
  const remaining = () => Math.max(0, seconds.value - Math.floor((Date.now() - seconds.at) / 1000))
  const [left, setLeft] = useState(remaining)
  useEffect(() => {
    const tick = () => setLeft(Math.max(0, seconds.value - Math.floor((Date.now() - seconds.at) / 1000)))
    tick()
    const t = window.setInterval(tick, 500)
    return () => window.clearInterval(t)
  }, [seconds])

  return (
    <button
      type="button"
      onClick={onResend}
      disabled={left > 0 || busy}
      className="text-sm font-semibold text-btp-600 hover:text-btp-700 disabled:cursor-not-allowed disabled:text-papier-500"
    >
      {busy ? 'Envoi…' : left > 0 ? `Renvoyer le code dans ${left} s` : 'Renvoyer le code'}
    </button>
  )
}

/** Force d'un mot de passe, de 0 à 4, et ce qu'il lui manque. */
export function passwordStrength(pw: string, avoid: string[] = []): { score: number; hint: string | null } {
  if (!pw) return { score: 0, hint: null }
  const low = pw.toLowerCase()
  const personal = avoid
    .flatMap((a) => a.toLowerCase().split(/[@\s.]+/))
    .filter((part) => part.length >= 3)
    .some((part) => low.includes(part))
  if (pw.length < 8) return { score: 1, hint: 'Au moins 8 caractères.' }
  if (personal) return { score: 1, hint: 'Évitez votre nom ou votre adresse e-mail.' }
  let score = 1
  if (pw.length >= 12) score++
  const kinds = [/[a-z]/, /[A-Z]/, /\d/, /[^\w\s]/].filter((r) => r.test(pw)).length
  if (kinds >= 3) score++
  if (kinds === 4 || pw.length >= 16) score++
  score = Math.min(score, 4)
  return { score, hint: score < 3 ? 'Ajoutez des majuscules, des chiffres ou un symbole.' : null }
}

const STRENGTH = [
  { label: '', bar: 'bg-papier-200' },
  { label: 'Faible', bar: 'bg-red-500' },
  { label: 'Moyen', bar: 'bg-amber-500' },
  { label: 'Bon', bar: 'bg-emerald-500' },
  { label: 'Excellent', bar: 'bg-emerald-600' },
]

export function PasswordField({
  id,
  label,
  value,
  onChange,
  autoComplete = 'current-password',
  gauge = false,
  avoid = [],
  placeholder = '••••••••',
}: {
  id: string
  label: string
  value: string
  onChange: (v: string) => void
  autoComplete?: 'current-password' | 'new-password'
  gauge?: boolean
  avoid?: string[]
  placeholder?: string
}) {
  const [visible, setVisible] = useState(false)
  const { score, hint } = passwordStrength(value, avoid)
  const hintId = `${id}-aide`
  return (
    <div>
      <label htmlFor={id} className="mb-1.5 block text-sm font-medium text-papier-700">
        {label}
      </label>
      <div className="relative">
        <Lock
          className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-papier-400"
          aria-hidden
        />
        <input
          id={id}
          type={visible ? 'text' : 'password'}
          required
          minLength={gauge ? 8 : undefined}
          autoComplete={autoComplete}
          value={value}
          onChange={(e) => onChange(e.target.value)}
          placeholder={placeholder}
          aria-describedby={gauge ? hintId : undefined}
          className="w-full rounded-lg border border-papier-200 bg-white py-2.5 pl-10 pr-11 text-sm text-acier-900 transition placeholder:text-papier-400 focus:border-btp-400 focus:outline-none focus:ring-2 focus:ring-btp-400/25"
        />
        <button
          type="button"
          onClick={() => setVisible((v) => !v)}
          aria-label={visible ? 'Masquer le mot de passe' : 'Afficher le mot de passe'}
          aria-pressed={visible}
          className="absolute right-1.5 top-1/2 grid size-8 -translate-y-1/2 place-items-center rounded-md text-papier-500 transition hover:text-acier-800"
        >
          {visible ? <EyeOff size={16} /> : <Eye size={16} />}
        </button>
      </div>
      {gauge && (
        <div id={hintId} className="mt-2" aria-live="polite">
          <div className="flex gap-1" aria-hidden>
            {[1, 2, 3, 4].map((n) => (
              <span
                key={n}
                className={`h-1.5 flex-1 rounded-full ${n <= score ? STRENGTH[score].bar : 'bg-papier-200'}`}
              />
            ))}
          </div>
          <p className="mt-1 text-xs text-papier-600">
            {value ? (
              <>
                <span className="font-semibold">{STRENGTH[score].label}</span>
                {hint ? ` · ${hint}` : ''}
              </>
            ) : (
              'Au moins 8 caractères, sans votre nom ni votre e-mail.'
            )}
          </p>
        </div>
      )}
    </div>
  )
}

export function ErrorNote({ children }: { children: ReactNode }) {
  if (!children) return null
  return (
    <p role="alert" className="rounded-lg bg-red-50 px-4 py-3 text-sm text-red-700">
      {children}
    </p>
  )
}

export const primaryButton =
  'inline-flex w-full items-center justify-center gap-2 rounded-xl bg-btp-500 py-3 text-sm font-bold text-white shadow-sm transition hover:bg-btp-600 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-btp-400 focus-visible:ring-offset-2 disabled:opacity-60'

export const textField =
  'w-full rounded-lg border border-papier-200 bg-white px-3 py-2.5 text-sm text-acier-900 transition placeholder:text-papier-400 focus:border-btp-400 focus:outline-none focus:ring-2 focus:ring-btp-400/25'
