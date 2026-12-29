import { useEffect, useRef, useState } from 'react'
import type { Part } from '../../lib/statistiques'

/** Assez long pour être vu par quelqu'un qui revient sur l'écran. */
const DUREE_MS = 60_000

/**
 * Ce qui vient de bouger, par nom : { 'En cours': 1, 'Confirmée': -1 }.
 *
 * Les données sont relues toutes les quinze secondes. Sans repère, un chiffre
 * qui passe de 2 à 3 ne se remarque pas. L'écart est compté depuis le dernier
 * état calme, puis s'efface. Changer de `contexte` (période, service, entité)
 * remet à zéro : une autre sélection n'est pas un changement de statut.
 */
export function useVariations(parts: Part[], contexte: string): Record<string, number> {
  const [ecarts, setEcarts] = useState<Record<string, number>>({})
  const base = useRef<{ contexte: string; valeurs: Record<string, number> } | null>(null)
  const cle = JSON.stringify(parts.map((p) => [p.nom, p.valeur]))

  useEffect(() => {
    const valeurs = Object.fromEntries(JSON.parse(cle) as [string, number][])
    if (!base.current || base.current.contexte !== contexte) {
      base.current = { contexte, valeurs }
      setEcarts({})
      return
    }
    const avant = base.current.valeurs
    const suivant: Record<string, number> = {}
    for (const nom of new Set([...Object.keys(avant), ...Object.keys(valeurs)])) {
      const d = (valeurs[nom] ?? 0) - (avant[nom] ?? 0)
      if (d !== 0) suivant[nom] = d
    }
    setEcarts(suivant)
    if (Object.keys(suivant).length === 0) return
    const t = setTimeout(() => {
      base.current = { contexte, valeurs }
      setEcarts({})
    }, DUREE_MS)
    return () => clearTimeout(t)
  }, [cle, contexte])

  return ecarts
}

/** « +1 » ou « −1 ». Sans vert ni rouge : passer d'une étape à l'autre n'est ni bien ni mal. */
export function Ecart({ valeur, format }: { valeur?: number; format?: (n: number) => string }) {
  if (!valeur) return null
  const n = Math.abs(valeur)
  return (
    <span role="status" className="shrink-0 whitespace-nowrap rounded-full bg-acier-900 px-2 py-0.5 text-xs font-bold text-white">
      {valeur > 0 ? '+' : '−'}
      {format ? format(n) : n.toLocaleString('fr-FR')}
    </span>
  )
}
