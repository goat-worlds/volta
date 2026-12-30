import { useCallback, useEffect, useMemo, useRef, useSyncExternalStore } from 'react'

/**
 * Ce qui a bougé dans les dossiers du client depuis sa dernière visite.
 *
 * On retient, par compte et sur l'appareil, l'état dans lequel chaque dossier
 * a été vu. Un état différent, ou un dossier jamais vu, est une nouveauté : la
 * pastille du menu monte, la carte porte « Nouveau ». Quitter la page les
 * marque comme vus. Ce que le client fait lui-même n'est pas une nouveauté :
 * la page appelle `marquer` avec la réponse du serveur.
 */
export interface Dossier {
  id: string
  status: string
  updatedAt: string
  offerAmount?: number | null
  pricing?: { total: number } | null
  meetingAt?: string | null
}
export type Rubrique = 'demandes' | 'achats'
type Vus = Record<string, string>

const EVENEMENT = 'volta:nouveautes'
/** Première visite sur cet appareil : seul le récent est annoncé, pas tout l'historique. */
const RECENT_MS = 48 * 60 * 60 * 1000

const cleDe = (rubrique: Rubrique, compte: string) => `volta_vus:${rubrique}:${compte}`
export const etatDe = (d: Dossier) => `${d.status}|${d.offerAmount ?? ''}|${d.pricing?.total ?? ''}${d.meetingAt ? `|${d.meetingAt}` : ''}`

// Navigation privée ou stockage plein : la mémoire suffit pour la visite.
const memoire = new Map<string, string>()
function brut(cle: string): string | null {
  try {
    return localStorage.getItem(cle) ?? memoire.get(cle) ?? null
  } catch {
    return memoire.get(cle) ?? null
  }
}
function lire(texte: string | null): Vus | null {
  if (!texte) return null
  try {
    return JSON.parse(texte) as Vus
  } catch {
    return null
  }
}
function ecrire(cle: string, vus: Vus) {
  const texte = JSON.stringify(vus)
  if (brut(cle) === texte) return
  memoire.set(cle, texte)
  try {
    localStorage.setItem(cle, texte)
  } catch {
    /* gardé en mémoire */
  }
  window.dispatchEvent(new Event(EVENEMENT))
}
function abonner(rappel: () => void) {
  window.addEventListener(EVENEMENT, rappel)
  window.addEventListener('storage', rappel)
  return () => {
    window.removeEventListener(EVENEMENT, rappel)
    window.removeEventListener('storage', rappel)
  }
}

export function useNouveautes(rubrique: Rubrique, compte: string | undefined, dossiers: Dossier[] | null) {
  const cle = cleDe(rubrique, compte ?? '')
  const texte = useSyncExternalStore(abonner, () => brut(cle))

  useEffect(() => {
    if (!compte || !dossiers || lire(brut(cle))) return
    const limite = Date.now() - RECENT_MS
    ecrire(cle, Object.fromEntries(
      dossiers.filter((d) => !(Date.parse(d.updatedAt) > limite)).map((d) => [d.id, etatDe(d)]),
    ))
  }, [cle, compte, dossiers])

  const nouveaux = useMemo(() => {
    const vus = lire(texte)
    if (!compte || !vus) return new Set<string>()
    return new Set(
      (dossiers ?? [])
        // Code pas encore saisi : le dossier n'est pas parti, il n'y a rien à annoncer.
        .filter((d) => d.status !== 'PENDING_VERIFICATION' && d.status !== 'EXPIRED' && vus[d.id] !== etatDe(d))
        .map((d) => d.id),
    )
  }, [texte, compte, dossiers])

  const marquer = useCallback(
    (vusMaintenant: Dossier[]) => {
      if (!compte || vusMaintenant.length === 0) return
      ecrire(cle, { ...lire(brut(cle)), ...Object.fromEntries(vusMaintenant.map((d) => [d.id, etatDe(d)])) })
    },
    [cle, compte],
  )

  return { nouveaux, marquer }
}

/**
 * Quitter la page vaut lecture : la pastille du menu redescend.
 *
 * Partir, c'est changer de rubrique, mais aussi recharger, fermer l'onglet ou
 * passer à une autre application : dans ces cas React ne démonte rien.
 */
export function useLuEnPartant(dossiers: Dossier[] | null, marquer: (vus: Dossier[]) => void) {
  const affiches = useRef(dossiers)
  useEffect(() => {
    affiches.current = dossiers
  })
  useEffect(() => {
    const lu = () => marquer(affiches.current ?? [])
    const masquee = () => {
      if (document.visibilityState === 'hidden') lu()
    }
    window.addEventListener('pagehide', lu)
    document.addEventListener('visibilitychange', masquee)
    return () => {
      window.removeEventListener('pagehide', lu)
      document.removeEventListener('visibilitychange', masquee)
      lu()
    }
  }, [marquer])
}
