import { useEffect, useState } from 'react'
import { analyticsEnabled, onConsentChange, readConsent, setConsent } from '../lib/analytics'

/**
 * Le choix de la mesure d'audience.
 *
 * N'existe que si le site a été construit avec un identifiant GA4 : sans lui,
 * il n'y a rien à accepter et la bannière ne s'affiche jamais. Tant que le
 * visiteur n'a pas répondu, rien n'est chargé — se taire vaut refus.
 */
export default function ConsentBanner() {
  const [choix, setChoix] = useState(() => readConsent())

  useEffect(() => onConsentChange(() => setChoix(readConsent())), [])

  if (!analyticsEnabled || choix !== null) return null

  return (
    <div
      role="dialog"
      aria-live="polite"
      aria-label="Mesure d'audience"
      className="fixed inset-x-0 bottom-0 z-[60] px-4 pb-4 sm:px-6"
    >
      <div className="mx-auto flex max-w-3xl flex-col gap-3 rounded-2xl border border-papier-200 bg-white p-4 text-sm text-slate-700 shadow-xl sm:flex-row sm:items-center sm:gap-5">
        <p className="flex-1 leading-relaxed">
          VOLTA mesure la fréquentation de ses pages pour améliorer le site, avec Google Analytics.
          Aucune donnée n'est collectée sans votre accord, et jamais vos coordonnées.
        </p>
        <div className="flex shrink-0 gap-2">
          <button
            type="button"
            onClick={() => setConsent('denied')}
            className="rounded-lg border border-slate-300 px-4 py-2 font-semibold text-slate-700 transition hover:bg-slate-50"
          >
            Refuser
          </button>
          <button
            type="button"
            onClick={() => setConsent('granted')}
            className="rounded-lg bg-btp-500 px-4 py-2 font-semibold text-white transition hover:bg-btp-600"
          >
            Accepter
          </button>
        </div>
      </div>
    </div>
  )
}
