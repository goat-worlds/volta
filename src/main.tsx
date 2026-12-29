import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './index.css'
import App from './App.tsx'
import { isNative } from './native/platform'

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)

/**
 * Le travailleur de fond, en production seulement.
 *
 * Il garde une copie de l'application pour les chantiers sans reseau, et c'est
 * sa presence qui autorise le navigateur a proposer l'installation. En
 * developpement il servirait des fichiers perimes a chaque rechargement et
 * masquerait les modifications en cours : Vite recharge deja lui-meme.
 */
/**
 * Une version plus récente est en ligne : le prochain clic la charge.
 *
 * Un onglet ou une application installée restée ouverte garde le code chargé
 * au départ, parfois des jours : après un déploiement, elle continuait
 * d'appliquer d'anciennes règles (les parcours renvoyaient vers la connexion
 * alors que le site en ligne les ouvrait). On compare, au retour sur l'onglet
 * et toutes les dix minutes, le script principal servi avec celui qui tourne.
 * S'ils diffèrent, le clic suivant sur un lien interne fait une navigation
 * complète plutôt qu'un changement de page en mémoire : la saisie en cours
 * n'est jamais coupée par un rechargement imposé.
 */
if (import.meta.env.PROD && !isNative) {
  const scriptPrincipal = (html: string) => html.match(/\/assets\/index-[\w-]+\.js/)?.[0] ?? null
  const enCours = scriptPrincipal(document.documentElement.outerHTML)
  let perimee = false

  const verifier = () => {
    if (perimee || !enCours) return
    fetch('/', { cache: 'no-store' })
      .then((r) => (r.ok ? r.text() : ''))
      .then((html) => {
        const enLigne = scriptPrincipal(html)
        if (enLigne && enLigne !== enCours) perimee = true
      })
      .catch(() => {
        /* hors réseau : on réessaiera */
      })
  }

  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') verifier()
  })
  window.setInterval(verifier, 10 * 60 * 1000)
  verifier()

  document.addEventListener(
    'click',
    (e) => {
      if (!perimee || e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey) return
      const a = (e.target as Element | null)?.closest?.('a[href]') as HTMLAnchorElement | null
      if (!a || a.target === '_blank' || a.origin !== window.location.origin) return
      e.preventDefault()
      e.stopPropagation()
      window.location.assign(a.href)
    },
    true,
  )
}

// Dans l'application, les écrans sont déjà sur le téléphone.
if (import.meta.env.PROD && !isNative && 'serviceWorker' in navigator) {
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('/sw.js').catch(() => {
      // Navigation privee, permission refusee, service indisponible : le site
      // fonctionne sans, seule l'installation devient impossible.
    })
  })
}

if (isNative) void import('./native/bootstrap').then((m) => m.startNative())
