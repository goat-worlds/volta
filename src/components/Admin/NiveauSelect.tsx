import { Award } from 'lucide-react'
import type { Level } from '../../store/types'

export const LEVELS: { value: Level; label: string; hint: string }[] = [
  { value: 'BASIC', label: 'Basique', hint: 'Conforme, sans distinction particulière' },
  { value: 'SILVER', label: 'Silver', hint: 'Bon état général, entretien suivi' },
  { value: 'GOLD', label: 'Gold', hint: 'État remarquable, dossier complet' },
]

/** Le choix Basique / Silver / Gold, le même partout où l'administration classe. */
export default function NiveauSelect({
  value,
  onChange,
  disabled,
}: {
  value: Level | '' | null
  onChange: (level: Level) => void
  disabled?: boolean
}) {
  return (
    <div role="group" aria-label="Niveau attribué">
      <div className="mb-2 flex items-center gap-1.5 text-xs font-medium uppercase tracking-wide text-slate-500">
        <Award size={13} />
        Niveau attribué
      </div>
      <div className="grid gap-2 sm:grid-cols-3">
        {LEVELS.map((l) => (
          <button
            key={l.value}
            type="button"
            disabled={disabled}
            onClick={() => onChange(l.value)}
            aria-pressed={value === l.value}
            className={`rounded-lg border-2 p-2.5 text-left transition disabled:opacity-50 ${
              value === l.value ? 'border-btp-500 bg-btp-50' : 'border-slate-200 hover:border-slate-300'
            }`}
          >
            <div className={`text-sm font-bold ${value === l.value ? 'text-btp-700' : 'text-acier-900'}`}>{l.label}</div>
            <div className="mt-0.5 text-[11px] leading-tight text-slate-500">{l.hint}</div>
          </button>
        ))}
      </div>
    </div>
  )
}
