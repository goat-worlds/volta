import { Minus, Plus } from 'lucide-react'

/**
 * Un nombre qui se règle avec − et +, ou se tape.
 *
 * La valeur reste une chaîne, comme dans tous les formulaires du site. Les
 * bornes s'appliquent aux boutons et en quittant le champ, jamais pendant la
 * frappe : corriger « 1 » en « 12 » ne doit pas passer par un refus.
 */
export default function Stepper({
  id, name, value, onChange, min = 1, max = 99_999, step = 1, label, invalid = false, className = '',
}: {
  id?: string
  name?: string
  value: string
  onChange: (value: string) => void
  min?: number
  max?: number
  step?: number
  /** Ce qu'on compte, pour les lecteurs d'écran. */
  label: string
  invalid?: boolean
  className?: string
}) {
  const n = Number(value) || 0
  const borner = (x: number) => String(Math.min(max, Math.max(min, Math.round(x))))
  const bouton =
    'flex w-11 shrink-0 items-center justify-center text-acier-900 transition hover:bg-btp-50 ' +
    'disabled:cursor-not-allowed disabled:text-slate-300 disabled:hover:bg-transparent'
  return (
    <div
      className={`flex h-11 w-full overflow-hidden rounded-lg border bg-white focus-within:border-btp-400 focus-within:ring-2 focus-within:ring-btp-400/30 ${
        invalid ? 'border-red-400' : 'border-slate-300'
      } ${className}`}
    >
      <button type="button" className={bouton} aria-label={`Diminuer : ${label}`} disabled={n <= min} onClick={() => onChange(borner(n - step))}>
        <Minus size={16} aria-hidden />
      </button>
      <input
        id={id}
        name={name}
        aria-label={id ? undefined : label}
        aria-invalid={invalid}
        inputMode="numeric"
        value={value}
        onChange={(e) => onChange(e.target.value.replace(/\D/g, ''))}
        onBlur={() => value !== '' && onChange(borner(n))}
        className="w-full min-w-0 border-x border-slate-200 text-center text-sm font-semibold text-acier-900 focus:outline-none"
      />
      <button type="button" className={bouton} aria-label={`Augmenter : ${label}`} disabled={n >= max} onClick={() => onChange(borner(n + step))}>
        <Plus size={16} aria-hidden />
      </button>
    </div>
  )
}
