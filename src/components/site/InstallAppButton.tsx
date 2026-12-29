import { useEffect, useState } from 'react'
import { Download, X } from 'lucide-react'
import { isNative } from '../../native/platform'

/**
 * Télécharger l'application.
 *
 * VOLTA est une application installable : le navigateur la pose sur l'écran
 * d'accueil du téléphone, elle s'ouvre en plein écran sans barre d'adresse et
 * son coquillage reste disponible hors réseau — ce qui compte sur un chantier
 * où la couverture tombe.
 *
 * Le navigateur décide seul du moment où l'installation est possible : il
 * annonce `beforeinstallprompt`, que l'on retient pour le rejouer au clic.
 * Tant que rien n'est annoncé — iOS, Firefox, ou application déjà posée — le
 * bouton n'invente pas une action qu'il ne peut pas tenir : il explique le
 * geste à faire à la main, et disparaît si l'application tourne déjà installée.
 */

/** Exposé par public/volta-install.js, chargé avant l'application. */
interface VoltaInstall {
  disponible: () => boolean
  installee: () => boolean
  installer: () => Promise<'accepted' | 'dismissed' | 'indisponible'>
  ecouter: (fn: () => void) => () => void
}

function voltaInstall(): VoltaInstall | null {
  return (window as Window & { voltaInstall?: VoltaInstall }).voltaInstall ?? null
}

function isStandalone() {
  if (typeof window === 'undefined') return false
  return (
    window.matchMedia('(display-mode: standalone)').matches ||
    // Safari iOS, qui ne connaît pas display-mode.
    (window.navigator as Navigator & { standalone?: boolean }).standalone === true
  )
}

function isApple() {
  if (typeof navigator === 'undefined') return false
  return /iphone|ipad|ipod/i.test(navigator.userAgent)
}

/*
 * Masqué si l'application tourne installée, ou si elle l'a été depuis ce
 * navigateur et que celui-ci ne propose plus de l'installer. Une invitation
 * qui revient veut dire qu'elle a été désinstallée : le bouton réapparaît.
 */
function lireEtat() {
  const api = voltaInstall()
  const ready = api?.disponible() ?? false
  const installed = isNative || isStandalone() || (!ready && (api?.installee() ?? false))
  return { ready, installed }
}

export default function InstallAppButton({
  tone = 'light',
  className = '',
}: {
  tone?: 'light' | 'dark'
  className?: string
}) {
  const [{ ready, installed }, setEtat] = useState(lireEtat)
  const [help, setHelp] = useState(false)

  useEffect(() => {
    const api = voltaInstall()
    // Le script a pu capter l'invitation entre le premier rendu et ici.
    setEtat(lireEtat())
    return api?.ecouter(() => setEtat(lireEtat()))
  }, [])

  // Déjà installée : proposer de l'installer encore n'aurait aucun sens.
  if (installed) return null

  const handleClick = async () => {
    const api = voltaInstall()
    if (!api || !api.disponible()) {
      setHelp((open) => !open)
      return
    }
    await api.installer()
    setEtat(lireEtat())
  }

  const skin =
    tone === 'dark'
      ? 'border-white/20 text-white hover:border-btp-400'
      : 'border-papier-300 text-acier-900 hover:border-btp-400'

  return (
    <div className={`relative inline-block ${className}`}>
      <button
        type="button"
        onClick={handleClick}
        aria-expanded={help || undefined}
        className={`inline-flex w-full items-center justify-center gap-2 rounded-lg border px-6 py-3 text-sm font-bold transition ${skin}`}
      >
        <Download size={16} />
        Télécharger l’application
      </button>

      {/* Ni Safari ni Firefox n'offrent d'installation automatique : à défaut
          de la déclencher, on dit où se trouve le geste. */}
      {!ready && help && (
        <div
          role="dialog"
          aria-label="Installer l’application VOLTA"
          className="absolute left-1/2 top-full z-30 mt-2 w-72 -translate-x-1/2 rounded-lg border border-papier-200 bg-white p-4 text-left shadow-lg"
        >
          <button
            type="button"
            onClick={() => setHelp(false)}
            aria-label="Fermer"
            className="absolute right-2 top-2 rounded p-1 text-papier-600 transition hover:text-acier-900"
          >
            <X size={14} />
          </button>
          <p className="pr-5 text-sm font-bold text-acier-900">Installer VOLTA sur cet appareil</p>
          <p className="mt-2 text-sm leading-relaxed text-papier-700">
            {isApple() ? (
              <>
                Sur iPhone et iPad : touchez <strong>Partager</strong> dans la barre de Safari, puis{' '}
                <strong>Sur l’écran d’accueil</strong>.
              </>
            ) : (
              <>
                Ouvrez le menu de votre navigateur, puis <strong>Installer l’application</strong> —
                ou <strong>Ajouter à l’écran d’accueil</strong> sur téléphone.
              </>
            )}
          </p>
          <p className="mt-2 text-xs text-papier-600">
            L’application pèse quelques centaines de kilo-octets et fonctionne sans réseau pour ce
            que vous avez déjà consulté.
          </p>
        </div>
      )}
    </div>
  )
}
