import type { ReactNode } from 'react'
import { Navigate, useLocation } from 'react-router-dom'
import { useStore } from '../store/StoreContext'
import { SessionExpired } from '../pages/errors'

/**
 * Les huit parcours de l'accueil s'ouvrent une fois connecté.
 *
 * Un visiteur sans session est renvoyé vers la connexion, qui le ramène ici
 * ensuite : il ne perd pas le parcours qu'il avait choisi. Tous les rôles
 * passent — c'est la session qui est exigée, pas un espace.
 */
export const PARCOURS_PROTEGES = [
  '/catalogue',
  '/proposer-un-engin',
  '/demande/location',
  '/demande/technicien',
  '/demande/maintenance',
  '/demande/formation',
  '/demande/base-vie',
  '/demande/flotte',
  '/demande/pieces',
]

/** Vrai si `path` mène à l'un des parcours protégés : la connexion peut y revenir. */
export function estParcoursProtege(path: string | undefined | null): boolean {
  if (!path) return false
  const chemin = path.split(/[?#]/)[0]
  return PARCOURS_PROTEGES.includes(chemin)
}

export default function RequireLogin({ children }: { children: ReactNode }) {
  const { currentUser, sessionExpired } = useStore()
  const location = useLocation()

  if (!currentUser) {
    if (sessionExpired) return <SessionExpired />
    return (
      <Navigate to="/connexion" replace state={{ from: location.pathname + location.search }} />
    )
  }
  return <>{children}</>
}
