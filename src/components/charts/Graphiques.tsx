import { useState, type ReactNode } from 'react'
import { BarChart3, Table2 } from 'lucide-react'
import { Card } from '../ui'
import { Ecart, useVariations } from './variations'
import type { Part, Point } from '../../lib/statistiques'

/**
 * Les graphiques de l'administration, en HTML simple : aucune bibliothèque à
 * charger. Une seule couleur, car chaque graphique ne montre qu'une mesure.
 */
const nombre = (n: number) => n.toLocaleString('fr-FR')
const compact = (n: number) =>
  n >= 10_000 ? n.toLocaleString('fr-FR', { notation: 'compact', maximumFractionDigits: 1 }) : nombre(n)

/** Le cadre commun : titre, bascule graphique / tableau, et l'état vide. */
export function CarteGraphique({
  titre, note, lignes, unite, vide, children,
}: {
  titre: string
  note?: string
  /** Les mêmes chiffres, pour la vue tableau. */
  lignes: Part[]
  unite: string
  vide?: string
  children: ReactNode
}) {
  const [tableau, setTableau] = useState(false)
  const rien = lignes.every((l) => l.valeur === 0)
  return (
    <Card className="min-w-0 p-5">
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0">
          <h2 className="font-bold text-acier-900">{titre}</h2>
          {note && <p className="mt-0.5 text-xs text-slate-500">{note}</p>}
        </div>
        {!rien && (
          <button
            type="button"
            onClick={() => setTableau((t) => !t)}
            className="inline-flex shrink-0 items-center gap-1.5 rounded-md px-2 py-1.5 text-xs font-semibold text-slate-600 ring-1 ring-slate-200 transition hover:bg-slate-50"
          >
            {tableau ? <BarChart3 size={14} aria-hidden /> : <Table2 size={14} aria-hidden />}
            {tableau ? 'Graphique' : 'Tableau'}
          </button>
        )}
      </div>
      <div className="mt-4">
        {rien ? (
          <p className="py-10 text-center text-sm text-slate-500">{vide ?? 'Aucune donnée sur cette période.'}</p>
        ) : tableau ? (
          <div className="max-h-72 overflow-y-auto">
            <table className="w-full text-sm">
              <thead className="sr-only">
                <tr><th>{titre}</th><th>{unite}</th></tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {lignes.map((l) => (
                  <tr key={l.nom}>
                    <td className="py-1.5 pr-3 text-slate-700">{l.nom}</td>
                    <td className="py-1.5 text-right font-semibold tabular-nums text-acier-900">{nombre(l.valeur)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          children
        )}
      </div>
    </Card>
  )
}

/** Un maximum d'axe rond, et des graduations entières. */
function graduations(max: number): number[] {
  if (max <= 4) return Array.from({ length: Math.max(1, max) + 1 }, (_, i) => i)
  const brut = max / 4
  const p = 10 ** Math.floor(Math.log10(brut))
  const pas = Math.max(1, [1, 2, 5, 10].map((m) => m * p).find((x) => x >= brut) ?? brut)
  return Array.from({ length: Math.ceil(max / pas) + 1 }, (_, i) => i * pas)
}

/** Une valeur dans le temps. */
export function Colonnes({ points, unite }: { points: Point[]; unite: (n: number) => string }) {
  const [actif, setActif] = useState<number | null>(null)
  const ticks = graduations(Math.max(...points.map((p) => p.valeur)))
  const haut = ticks[ticks.length - 1]
  const saut = Math.ceil(points.length / 5)
  const vu = actif === null ? null : points[actif]
  return (
    <div className="flex gap-2">
      <div className="relative h-44 w-10 shrink-0 text-right text-[11px] tabular-nums text-slate-500" aria-hidden>
        {ticks.map((t) => (
          <span key={t} className="absolute right-0 translate-y-1/2 leading-none" style={{ bottom: `${(t / haut) * 100}%` }}>
            {compact(t)}
          </span>
        ))}
      </div>
      <div className="min-w-0 flex-1">
        <div className="relative h-44" onPointerLeave={() => setActif(null)}>
          {ticks.map((t) => (
            <div
              key={t}
              className={`absolute inset-x-0 h-px ${t === 0 ? 'bg-slate-300' : 'bg-slate-100'}`}
              style={{ bottom: `${(t / haut) * 100}%` }}
            />
          ))}
          <div className="absolute inset-0 flex">
            {points.map((p, i) => (
              <div
                key={p.cle}
                role="img"
                tabIndex={0}
                aria-label={`${p.long} : ${unite(p.valeur)}`}
                onPointerEnter={() => setActif(i)}
                onPointerDown={() => setActif(i)}
                onFocus={() => setActif(i)}
                onBlur={() => setActif(null)}
                className={`flex h-full min-w-0 flex-1 items-end justify-center px-px outline-none ${actif === i ? 'bg-slate-500/10' : ''}`}
              >
                <div
                  className={`w-full max-w-6 rounded-t ${actif === i ? 'bg-btp-700' : 'bg-btp-600'}`}
                  style={{ height: `${(p.valeur / haut) * 100}%`, minHeight: p.valeur > 0 ? 2 : 0 }}
                />
              </div>
            ))}
          </div>
          {vu && actif !== null && (
            <div
              className="pointer-events-none absolute top-0 z-10 w-max max-w-48 rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs shadow-lg"
              style={
                actif < points.length / 2
                  ? { left: `${((actif + 1) / points.length) * 100}%` }
                  : { right: `${((points.length - actif) / points.length) * 100}%` }
              }
            >
              <p className="text-sm font-bold text-acier-900">{unite(vu.valeur)}</p>
              <p className="text-slate-500">{vu.long}</p>
            </div>
          )}
        </div>
        <div className="mt-2 flex text-[11px] text-slate-500" aria-hidden>
          {points.map((p, i) => (
            <span key={p.cle} className="relative h-4 min-w-0 flex-1">
              {i % saut === 0 && (
                <span className={`absolute top-0 whitespace-nowrap ${points.length > 12 ? 'left-0' : 'left-1/2 -translate-x-1/2'}`}>
                  {p.court}
                </span>
              )}
            </span>
          ))}
        </div>
      </div>
    </div>
  )
}

/** Une comparaison entre catégories, la valeur au bout de chaque barre. */
export function Barres({ parts, contexte = '' }: { parts: Part[]; contexte?: string }) {
  const ecarts = useVariations(parts, contexte)
  const max = Math.max(1, ...parts.map((p) => p.valeur))
  const total = parts.reduce((s, p) => s + p.valeur, 0)
  return (
    <ul className="space-y-3">
      {parts.map((p) => {
        const pct = total ? Math.round((p.valeur / total) * 100) : 0
        return (
          <li
            key={p.nom}
            tabIndex={0}
            aria-label={`${p.nom} : ${nombre(p.valeur)}, soit ${pct} %`}
            className="group relative rounded outline-none focus-visible:ring-2 focus-visible:ring-btp-300"
          >
            <span className="block text-sm text-slate-700">{p.nom}</span>
            <span className="mt-1 flex items-center gap-2 pr-20">
              <span
                className="h-3.5 rounded-r bg-btp-600 transition-all duration-500 motion-reduce:transition-none group-hover:bg-btp-700 group-focus:bg-btp-700"
                style={{ width: `${(p.valeur / max) * 100}%`, minWidth: p.valeur > 0 ? 3 : 0 }}
              />
              <span className="text-sm font-semibold text-acier-900">{nombre(p.valeur)}</span>
              <Ecart valeur={ecarts[p.nom]} />
            </span>
            <span className="pointer-events-none absolute right-0 top-0 hidden rounded-md border border-slate-200 bg-white px-2 py-0.5 text-xs text-slate-600 shadow group-hover:block group-focus:block">
              <b className="text-acier-900">{pct} %</b> du total
            </span>
          </li>
        )
      })}
    </ul>
  )
}
