import { useState } from 'react'
import { ChevronDown, Lightbulb, MapPin } from 'lucide-react'
import { GUIDES } from '../lib/guides'
import { roleTheme } from '../lib/roleTheme'
import { useStore } from '../store/StoreContext'
import type { Role } from '../store/types'

/**
 * « Comment ça marche », en tête de chaque tableau de bord.
 *
 * Ouvert la première fois ; une fois replié, il le reste sur cet appareil. Un
 * habitué ne relit pas le mode d'emploi, un nouveau venu le trouve sans
 * chercher.
 */
export default function GuideCards({ role }: { role: Role }) {
  const { currentUser } = useStore()
  const cle = `volta_guide_${currentUser?.id ?? role}`
  const [open, setOpen] = useState(() => {
    try {
      return localStorage.getItem(cle) !== 'ferme'
    } catch {
      return true
    }
  })
  const theme = roleTheme(role)
  const entreprise = currentUser?.clientType === 'ENTREPRISE'
  const cartes = GUIDES[role].filter((g) => !g.entrepriseSeulement || entreprise)

  const basculer = () => {
    setOpen(!open)
    try {
      localStorage.setItem(cle, open ? 'ferme' : 'ouvert')
    } catch {
      // Stockage refusé : le choix vaut pour cette visite.
    }
  }

  return (
    <section className="mb-6 rounded-xl border border-slate-200 bg-white shadow-sm" data-guide={role}>
      <button
        type="button"
        onClick={basculer}
        aria-expanded={open}
        className="flex w-full items-center gap-3 rounded-xl px-4 py-3.5 text-left sm:px-5"
      >
        <span className={`grid size-9 shrink-0 place-items-center rounded-lg ${theme.tileChip}`}>
          <Lightbulb size={18} aria-hidden />
        </span>
        <span className="min-w-0 flex-1">
          <span className="block font-bold text-acier-900">Comment ça marche</span>
          <span className="block text-xs text-slate-500">
            {cartes.length} fonctions expliquées
          </span>
        </span>
        <span className="hidden text-sm font-semibold text-slate-600 sm:inline">{open ? 'Replier' : 'Afficher'}</span>
        <ChevronDown size={18} aria-hidden className={`shrink-0 text-slate-500 transition ${open ? 'rotate-180' : ''}`} />
      </button>

      {open && (
        // Sur téléphone, les cartes se font glisser de côté : empilées, elles
        // repousseraient les chiffres du jour très loin sous l'écran.
        <ul className="flex snap-x snap-mandatory gap-3 overflow-x-auto px-4 pb-4 sm:grid sm:grid-cols-2 sm:overflow-visible sm:px-5 sm:pb-5 xl:grid-cols-3">
          {cartes.map((g) => (
            <li
              key={g.title}
              className="flex w-[82%] shrink-0 snap-start flex-col rounded-lg border border-slate-200 p-4 sm:w-auto"
            >
              <div className="flex items-center gap-2.5">
                <g.icon size={18} aria-hidden className={`shrink-0 ${theme.text}`} />
                <h3 className="font-semibold text-acier-900">{g.title}</h3>
              </div>
              <p className="mt-1.5 text-sm text-slate-600">{g.text}</p>
              <ol className="mt-3 flex-1 space-y-1.5 text-sm text-slate-700">
                {g.steps.map((s, i) => (
                  <li key={s} className="flex gap-2">
                    <span className={`font-bold ${theme.text}`}>{i + 1}.</span>
                    <span>{s}</span>
                  </li>
                ))}
              </ol>
              <p className="mt-3 flex items-center gap-1.5 border-t border-slate-100 pt-2.5 text-xs text-slate-500">
                <MapPin size={13} aria-hidden className="shrink-0" />
                {g.where}
              </p>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
