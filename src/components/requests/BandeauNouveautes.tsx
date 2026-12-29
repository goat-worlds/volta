import { Mail } from 'lucide-react'
import type { ReactNode } from 'react'
import BoutonMail from './BoutonMail'

/** En tête des dossiers du client : combien de nouveautés, et où lire le détail. */
export default function BandeauNouveautes({
  nombre, email, action,
}: {
  nombre: number
  email?: string | null
  action?: ReactNode
}) {
  const adresse = email?.trim()
  if (!adresse && nombre === 0) return null
  return (
    <div
      role="status"
      className={`flex flex-wrap items-center gap-3 rounded-xl border px-4 py-3 text-sm ${
        nombre > 0 ? 'border-btp-300 bg-btp-50' : 'border-slate-200 bg-white'
      }`}
    >
      <Mail size={20} className="shrink-0 text-btp-700" aria-hidden />
      <div className="min-w-0 flex-1 basis-56">
        <p className="font-bold text-acier-900">
          {nombre > 0
            ? `${nombre} nouveauté${nombre > 1 ? 's' : ''} sur vos dossiers`
            : 'Pensez à consulter votre boîte mail'}
        </p>
        {adresse && (
          <p className="mt-0.5 text-papier-700">
            VOLTA vous écrit aussi par e-mail. Regardez votre boîte{' '}
            <span className="break-all font-semibold text-acier-900">{adresse}</span> et les courriers indésirables.
          </p>
        )}
      </div>
      <div className="flex flex-wrap gap-2">
        {action}
        <BoutonMail email={adresse} />
      </div>
    </div>
  )
}

export function PastilleNouveau() {
  return <span className="rounded-full bg-btp-700 px-2.5 py-0.5 text-xs font-bold text-white">Nouveau</span>
}
