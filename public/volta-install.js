/*
 * Installer VOLTA sur l'écran d'accueil — script chargé avant l'application.
 *
 * Le navigateur décide seul du moment où l'installation devient possible et
 * l'annonce UNE fois par l'événement `beforeinstallprompt`, souvent avant que
 * React ait monté le moindre bouton. Écouté depuis un composant (le menu
 * mobile n'existe qu'une fois ouvert), l'événement était perdu et le bouton
 * « Télécharger l'application » ne savait plus qu'expliquer le geste manuel.
 *
 * Ce script le capte dès le chargement de la page, le garde, et :
 *   - l'offre à l'application via `window.voltaInstall` ;
 *   - enregistre la décision de la personne (installée, refusée) dans
 *     localStorage — `volta_installation` — et, si la mesure d'audience a été
 *     acceptée (gtag chargé), comme événement GA4 ;
 *   - note le premier lancement depuis l'écran d'accueil.
 *
 * Aucune donnée personnelle : une décision et une date.
 *
 * API :
 *   voltaInstall.disponible()  -> true si le navigateur peut installer d'un clic
 *   voltaInstall.installee()   -> true si VOLTA tourne installée, ou l'a été ici
 *   voltaInstall.installer()   -> Promise<'accepted' | 'dismissed' | 'indisponible'>
 *   voltaInstall.ecouter(fn)   -> rappelle fn à chaque changement ; rend « arrêter »
 */
(function () {
  'use strict'

  var CLE = 'volta_installation'
  var invitation = null
  var abonnes = []

  function lire() {
    try {
      return JSON.parse(localStorage.getItem(CLE) || 'null')
    } catch (e) {
      return null
    }
  }

  function enregistrer(decision, source) {
    var trace = { decision: decision, source: source || 'site', le: new Date().toISOString() }
    try {
      localStorage.setItem(CLE, JSON.stringify(trace))
    } catch (e) {
      /* navigation privée : on n'enregistre rien */
    }
    // GA4 n'existe que si la personne a accepté la mesure d'audience.
    if (typeof window.gtag === 'function') {
      try {
        window.gtag('event', 'app_' + decision, { source: source || 'site' })
      } catch (e) {
        /* la mesure ne doit jamais casser l'installation */
      }
    }
  }

  function standalone() {
    return (
      (window.matchMedia && window.matchMedia('(display-mode: standalone)').matches) ||
      window.navigator.standalone === true
    )
  }

  function prevenir() {
    for (var i = 0; i < abonnes.length; i++) {
      try {
        abonnes[i]()
      } catch (e) {
        /* un abonné défaillant ne bloque pas les autres */
      }
    }
  }

  window.addEventListener('beforeinstallprompt', function (e) {
    // Sans cela Chrome affiche sa propre bannière : l'invitation apparaîtrait
    // deux fois pour la même action.
    e.preventDefault()
    invitation = e
    prevenir()
  })

  window.addEventListener('appinstalled', function () {
    invitation = null
    enregistrer('installee', 'navigateur')
    prevenir()
  })

  // Premier lancement depuis l'icône : la décision s'est bien concrétisée.
  if (standalone()) {
    var trace = lire()
    if (!trace || trace.decision !== 'lancee') enregistrer('lancee', 'ecran-accueil')
  }

  window.voltaInstall = {
    disponible: function () {
      return invitation !== null
    },
    installee: function () {
      if (standalone()) return true
      var t = lire()
      return !!t && (t.decision === 'installee' || t.decision === 'lancee')
    },
    installer: function () {
      var ev = invitation
      if (!ev) return Promise.resolve('indisponible')
      // Une invitation ne se rejoue pas : le navigateur en émettra une autre
      // s'il juge l'installation encore pertinente.
      invitation = null
      return ev
        .prompt()
        .then(function () {
          return ev.userChoice
        })
        .then(function (choix) {
          var outcome = choix && choix.outcome === 'accepted' ? 'accepted' : 'dismissed'
          enregistrer(outcome === 'accepted' ? 'installee' : 'refusee', 'bouton')
          prevenir()
          return outcome
        })
        .catch(function () {
          prevenir()
          return 'indisponible'
        })
    },
    ecouter: function (fn) {
      abonnes.push(fn)
      return function () {
        abonnes = abonnes.filter(function (f) {
          return f !== fn
        })
      }
    },
  }
})()
