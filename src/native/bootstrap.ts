import { App } from '@capacitor/app'
import { SplashScreen } from '@capacitor/splash-screen'

/** Branchements propres au téléphone, chargés seulement dans l'application. */
export async function startNative() {
  document.documentElement.classList.add('native')

  // Le bouton retour d'Android ferme d'abord une fenêtre ouverte, puis recule,
  // et ne quitte l'application que depuis l'accueil.
  await App.addListener('backButton', ({ canGoBack }) => {
    const fermer = document.querySelector<HTMLButtonElement>('[role="dialog"] button[aria-label="Fermer"]')
    if (fermer) fermer.click()
    else if (canGoBack) window.history.back()
    else void App.exitApp()
  })

  await SplashScreen.hide()
}
