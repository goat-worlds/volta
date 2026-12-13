/**
 * Le brouillon d'une demande, gardé pendant que le visiteur se connecte.
 *
 * Tout le site se visite sans compte : catalogue, fiches, Market, les huit
 * parcours. Le compte n'est exigé qu'au moment d'ENVOYER. À ce moment-là, ce
 * qui a été saisi est rangé ici, le visiteur part s'inscrire (ou se connecter),
 * puis revient sur la même page, qui reprend son brouillon à l'étape de
 * validation : il relit et envoie.
 *
 * localStorage plutôt que sessionStorage : la connexion par lien e-mail
 * s'ouvre souvent dans un NOUVEL onglet, qui ne voit pas le sessionStorage de
 * l'onglet d'origine. Le brouillon expire au bout de 24 h et disparaît dès que
 * la demande est partie.
 *
 * Pour la connexion par e-mail : une fois la session ouverte, appeler
 * `retourApresConnexion()`. Il rend la page où attend un brouillon (ou null),
 * même dans un onglet sans historique.
 */

const PREFIXE = 'volta_brouillon:'
const RETOUR = 'volta_retour'
const DUREE_MS = 24 * 60 * 60 * 1000

interface Enveloppe<T> {
  t: number
  path: string
  data: T
}

function lire<T>(cle: string): Enveloppe<T> | null {
  try {
    const brut = localStorage.getItem(cle)
    if (!brut) return null
    const env = JSON.parse(brut) as Enveloppe<T>
    if (!env || typeof env.t !== 'number' || Date.now() - env.t > DUREE_MS) {
      localStorage.removeItem(cle)
      return null
    }
    return env
  } catch {
    return null
  }
}

function retenirRetour(t: number, path: string) {
  try {
    localStorage.setItem(RETOUR, JSON.stringify({ t, path, data: null }))
  } catch {
    /* navigation privée : le retour passera par l'état de navigation */
  }
}

/**
 * Range le brouillon de `cle` et retient `path` comme page de retour.
 * Renvoie faux si le navigateur a refusé (quota, navigation privée) : le
 * retour reste possible, la saisie sera à refaire.
 */
export function garderBrouillon<T>(cle: string, path: string, data: T): boolean {
  const t = Date.now()
  retenirRetour(t, path)
  try {
    localStorage.setItem(PREFIXE + cle, JSON.stringify({ t, path, data } satisfies Enveloppe<T>))
    return true
  } catch {
    return false
  }
}

/** Le brouillon de `cle`, s'il en reste un récent. Il n'est PAS effacé ici : seul l'envoi l'efface. */
export function lireBrouillon<T>(cle: string): T | null {
  return lire<T>(PREFIXE + cle)?.data ?? null
}

/** À appeler quand la demande est partie, ou quand la personne recommence à zéro. */
export function oublierBrouillon(cle: string): void {
  try {
    localStorage.removeItem(PREFIXE + cle)
    localStorage.removeItem(RETOUR)
  } catch {
    /* rien */
  }
}

/**
 * La page où un brouillon attend son envoi. À utiliser juste après une
 * connexion ou une inscription réussie (y compris la future connexion par
 * lien e-mail). Null s'il n'y a rien en attente.
 */
export function retourApresConnexion(): string | null {
  const env = lire<null>(RETOUR)
  return env && estRetourPublic(env.path) ? env.path : null
}

/**
 * Vrai si `path` est une page publique où tout compte peut revenir après
 * connexion. Les espaces privés ont leur propre garde de rôle et restent
 * soumis à la règle « on ne revient que dans son espace ».
 */
export function estRetourPublic(path: string | null | undefined): boolean {
  if (!path || !path.startsWith('/') || path.startsWith('//')) return false
  const chemin = path.split(/[?#]/)[0]
  if (chemin === '/connexion' || chemin === '/inscription') return false
  return !/^\/(client|admin|supplier|technical)(\/|$)/.test(chemin)
}
