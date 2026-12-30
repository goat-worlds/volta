import { useEffect, useMemo, useState } from 'react'

/**
 * Ouvrir une rubrique vaut lecture : sa pastille s'éteint.
 *
 * Chaque élément en attente porte une clé « identifiant|état ». On retient, par
 * compte et sur l'appareil, les clés vues à la dernière visite de la rubrique.
 * Un nouvel élément, ou un élément dont l'état a changé, rallume la pastille.
 * Ce qui reste à traiter se lit sur le tableau de bord et dans la rubrique.
 *
 * `null` : la rubrique n'est pas encore chargée, on ne conclut rien.
 */
export type Attentes = Record<string, string[] | null>
type Vues = Record<string, string[]>

const cleDe = (compte: string) => `volta_pastilles_vues:${compte}`

function lire(compte: string | undefined): Vues {
  if (!compte) return {}
  try {
    const v: unknown = JSON.parse(localStorage.getItem(cleDe(compte)) ?? '{}')
    return v && typeof v === 'object' && !Array.isArray(v) ? (v as Vues) : {}
  } catch {
    return {}
  }
}

export function usePastilles(compte: string | undefined, attentes: Attentes, chemin: string): Record<string, number> {
  const [etat, setEtat] = useState(() => ({ compte, vues: lire(compte) }))
  // Un autre compte se connecte sans recharger la page : on relit ses propres vues.
  if (etat.compte !== compte) setEtat({ compte, vues: lire(compte) })

  const ouverte = attentes[chemin]
  useEffect(() => {
    if (!compte || !ouverte) return
    const marquer = () => {
      // Onglet en arrière-plan : personne n'a rien lu.
      if (document.visibilityState !== 'visible') return
      setEtat((avant) => {
        const vues = avant.compte === compte ? avant.vues : lire(compte)
        if (JSON.stringify(vues[chemin] ?? []) === JSON.stringify(ouverte)) return avant
        // Remplacé, pas cumulé : un élément traité puis revenu est à nouveau une nouveauté.
        const suite = { ...vues, [chemin]: ouverte }
        try {
          localStorage.setItem(cleDe(compte), JSON.stringify(suite))
        } catch {
          /* gardé en mémoire pour la visite */
        }
        return { compte, vues: suite }
      })
    }
    marquer()
    document.addEventListener('visibilitychange', marquer)
    return () => document.removeEventListener('visibilitychange', marquer)
  }, [compte, chemin, ouverte])

  return useMemo(
    () =>
      Object.fromEntries(
        Object.entries(attentes).map(([rubrique, cles]) => {
          const vues = new Set(etat.vues[rubrique] ?? [])
          return [rubrique, (cles ?? []).filter((c) => !vues.has(c)).length]
        }),
      ),
    [attentes, etat],
  )
}
