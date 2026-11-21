/**
 * Mesure d'audience Google Analytics 4 — inerte tant qu'on ne l'allume pas.
 *
 * <h2>Trois verrous</h2>
 *
 * 1. L'identifiant vient de la CONSTRUCTION : `VITE_GA4_ID=G-XXXXXXX` au
 *    `docker build` (voir le Dockerfile). Sans lui, ce module ne fait rien :
 *    aucun script, aucun cookie, aucun appel réseau, aucune bannière.
 * 2. Le consentement : même avec un identifiant, gtag.js n'est chargé
 *    qu'après un clic sur « Accepter » dans la bannière. Refuser — ou ne rien
 *    choisir — ne charge rien.
 * 3. Aucune donnée personnelle : pas d'email, de nom, de téléphone, de
 *    référence ni de jeton de suivi. Les adresses envoyées sont réduites au
 *    chemin, sans paramètres (le lien de suivi porte un secret), et les
 *    identifiants des espaces privés sont remplacés par « :id ».
 */

type GtagArgs = [string, ...unknown[]]

declare global {
  interface Window {
    dataLayer?: unknown[]
    gtag?: (...args: GtagArgs) => void
    [key: `ga-disable-${string}`]: boolean | undefined
  }
}

const RAW_ID = (import.meta.env.VITE_GA4_ID as string | undefined)?.trim() ?? ''

/** Seul un identifiant de flux GA4 est accepté : une valeur tapée de travers ne charge rien. */
export const GA4_ID = /^G-[A-Z0-9]{4,16}$/.test(RAW_ID) ? RAW_ID : ''

export const analyticsEnabled = GA4_ID !== ''

const CONSENT_KEY = 'volta_consent_mesure'
export type Consent = 'granted' | 'denied'

export function readConsent(): Consent | null {
  try {
    const v = localStorage.getItem(CONSENT_KEY)
    return v === 'granted' || v === 'denied' ? v : null
  } catch {
    return null
  }
}

const listeners = new Set<() => void>()

/** Pour la bannière : se réafficher quand le choix est remis à zéro. */
export function onConsentChange(fn: () => void): () => void {
  listeners.add(fn)
  return () => {
    listeners.delete(fn)
  }
}

let loaded = false

function load() {
  if (!analyticsEnabled || loaded) return
  loaded = true
  window[`ga-disable-${GA4_ID}`] = false
  window.dataLayer = window.dataLayer || []
  // La forme exacte qu'attend gtag.js : il relit `arguments`, pas un tableau.
  window.gtag = function gtag() {
    // eslint-disable-next-line prefer-rest-params
    window.dataLayer!.push(arguments)
  }
  window.gtag('consent', 'default', {
    analytics_storage: 'granted',
    ad_storage: 'denied',
    ad_user_data: 'denied',
    ad_personalization: 'denied',
  })
  window.gtag('js', new Date())
  window.gtag('config', GA4_ID, {
    // Les pages vues sont envoyées à la main, à chaque changement de route :
    // l'envoi automatique ne voit que le premier chargement d'une SPA, et
    // enverrait l'adresse complète, paramètres compris.
    send_page_view: false,
    allow_google_signals: false,
    allow_ad_personalization_signals: false,
    page_location: cleanLocation(),
  })
  const s = document.createElement('script')
  s.async = true
  s.src = `https://www.googletagmanager.com/gtag/js?id=${encodeURIComponent(GA4_ID)}`
  document.head.appendChild(s)
}

function effacerCookiesGa() {
  const domaines = ['', location.hostname, '.' + location.hostname.replace(/^www\./, '')]
  for (const c of document.cookie.split(';')) {
    const nom = c.split('=')[0]?.trim()
    if (!nom || !(nom === '_ga' || nom.startsWith('_ga_') || nom === '_gid')) continue
    for (const d of domaines) {
      document.cookie = `${nom}=; Max-Age=0; path=/${d ? `; domain=${d}` : ''}`
    }
  }
}

export function setConsent(value: Consent) {
  try {
    localStorage.setItem(CONSENT_KEY, value)
  } catch {
    // Stockage indisponible (navigation privée) : le choix vaut pour la page.
  }
  if (value === 'granted') {
    load()
    trackPageView()
  } else if (analyticsEnabled) {
    window[`ga-disable-${GA4_ID}`] = true
    window.gtag?.('consent', 'update', { analytics_storage: 'denied' })
    effacerCookiesGa()
  }
  listeners.forEach((fn) => fn())
}

/** Rouvre la bannière (lien « Cookies » du pied de page). */
export function resetConsent() {
  try {
    localStorage.removeItem(CONSENT_KEY)
  } catch {
    // rien
  }
  listeners.forEach((fn) => fn())
}

/** À appeler une fois au démarrage : recharge la mesure si elle a déjà été acceptée. */
export function initAnalytics() {
  if (analyticsEnabled && readConsent() === 'granted') load()
}

function active() {
  return analyticsEnabled && loaded && readConsent() === 'granted' && typeof window.gtag === 'function'
}

/** Les segments publics dont l'identifiant désigne un engin ou une annonce, pas une personne. */
const PUBLIC_ITEM = /^\/(equipment|market|client\/equipment)\/[^/]+$/

/**
 * Le chemin, sans paramètres ni ancre, identifiants privés masqués.
 *
 * « /client/demandes/req-1a2b3c4d » devient « /client/demandes/:id » : la
 * mesure compte des écrans, pas des dossiers.
 */
export function cleanPath(pathname: string = location.pathname): string {
  if (PUBLIC_ITEM.test(pathname)) return pathname
  return pathname
    .split('/')
    .map((seg) => (/\d/.test(seg) || seg.length > 24 ? ':id' : seg))
    .join('/')
}

function cleanLocation(): string {
  return location.origin + cleanPath()
}

/** Une chaîne qui ressemble à un email ou à un numéro n'est jamais envoyée. */
export function sanitizeTerm(term: string): string | null {
  const t = term.trim().slice(0, 60)
  if (!t) return null
  if (t.includes('@')) return null
  if ((t.match(/\d/g) ?? []).length >= 6) return null
  return t.toLowerCase()
}

export function trackPageView() {
  if (!active()) return
  window.gtag!('event', 'page_view', {
    page_location: cleanLocation(),
    page_path: cleanPath(),
    page_title: document.title,
  })
}

type Params = Record<string, string | number | boolean | undefined | Array<Record<string, string | number | undefined>>>

function track(name: string, params: Params = {}) {
  if (!active()) return
  window.gtag!('event', name, { ...params, page_location: cleanLocation() })
}

export function trackViewItem(item: { id: string; name?: string; category?: string; kind: 'location' | 'vente'; price?: number }) {
  track('view_item', {
    currency: 'XOF',
    value: item.price,
    items: [{ item_id: item.id, item_name: item.name, item_category: item.category, item_variant: item.kind }],
  })
}

export function trackSearch(term: string) {
  const t = sanitizeTerm(term)
  if (t) track('search', { search_term: t })
}

/** `role` : CLIENT, SUPPLIER… — une catégorie de compte, jamais l'identité. */
export function trackSignUp(role: string | undefined, method: 'email' | 'telephone') {
  track('sign_up', { method, account_type: (role ?? 'CLIENT').toLowerCase() })
}

export function trackLogin(method: 'email' | 'telephone') {
  track('login', { method })
}

/** `leadType` : le parcours (RENT_EQUIPMENT, BUY_PARTS, market…), jamais la référence du dossier. */
export function trackLead(leadType: string) {
  track('generate_lead', { lead_type: leadType.toLowerCase() })
}

/** « dix chiffres » → téléphone ; le reste → email. Ne renvoie que la méthode. */
export function loginMethod(identifiant: string): 'email' | 'telephone' {
  return identifiant.includes('@') ? 'email' : 'telephone'
}
