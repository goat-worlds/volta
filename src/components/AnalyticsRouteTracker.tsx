import { useEffect } from 'react'
import { useLocation } from 'react-router-dom'
import { initAnalytics, trackPageView } from '../lib/analytics'

/**
 * Une page vue par changement de route.
 *
 * L'application ne recharge jamais la page : sans ce composant, GA4 ne
 * compterait que la première adresse ouverte. Le titre est posé avant l'envoi
 * (voir pageTitle) pour que les rapports distinguent les écrans.
 */
export default function AnalyticsRouteTracker() {
  const { pathname } = useLocation()

  useEffect(() => {
    initAnalytics()
  }, [])

  useEffect(() => {
    document.title = pageTitle(pathname)
    trackPageView()
  }, [pathname])

  return null
}

const SITE = "VOLTA — Engins de chantier vérifiés, Côte d'Ivoire"

const TITRES: Array<[RegExp, string]> = [
  [/^\/$/, SITE],
  [/^\/catalogue$/, 'Catalogue des engins'],
  [/^\/equipment\//, "Fiche d'engin"],
  [/^\/market$/, 'Volta Market — engins à vendre'],
  [/^\/market\/demande/, 'Volta Market — demande'],
  [/^\/market\//, 'Volta Market — annonce'],
  [/^\/connexion$/, 'Connexion'],
  [/^\/inscription$/, 'Inscription'],
  [/^\/demande\//, 'Votre demande'],
  [/^\/suivi$/, 'Suivre ma demande'],
  [/^\/recrutement/, 'Recrutement'],
  [/^\/collaborons$/, 'Collaborons'],
  [/^\/proposer-un-engin$/, 'Proposer un engin'],
  [/^\/admin/, 'Administration'],
  [/^\/client/, 'Espace client'],
  [/^\/supplier/, 'Espace fournisseur'],
  [/^\/technical/, 'Espace technique'],
]

/** Le titre de l'onglet : chaque écran le sien, la marque en suffixe. */
export function pageTitle(pathname: string): string {
  const trouve = TITRES.find(([re]) => re.test(pathname))
  if (!trouve) return SITE
  return trouve[1] === SITE ? SITE : `${trouve[1]} · VOLTA`
}
