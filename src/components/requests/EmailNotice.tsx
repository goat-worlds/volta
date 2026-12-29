import { Mail } from 'lucide-react'
import BoutonMail from './BoutonMail'

/**
 * « Consultez votre boîte mail », après l'envoi d'une demande ou d'une commande.
 *
 * L'adresse est montrée : une faute de frappe se voit tout de suite, au lieu
 * de laisser la personne attendre un message parti ailleurs. Sans adresse,
 * aucun e-mail ne part, donc rien ne s'affiche.
 */
export default function EmailNotice({ email, className = '' }: { email?: string | null; className?: string }) {
  const adresse = email?.trim()
  if (!adresse) return null
  return (
    <div
      role="status"
      className={`flex items-start gap-3 rounded-xl border border-btp-300 bg-btp-50 px-4 py-3 text-left text-sm text-acier-900 ${className}`}
    >
      <Mail size={20} className="mt-0.5 shrink-0 text-btp-700" aria-hidden />
      <div className="min-w-0">
        <p className="font-bold">Consultez votre boîte mail</p>
        <p className="mt-0.5 leading-relaxed text-papier-700">
          Un e-mail de confirmation vous est envoyé à{' '}
          <span className="break-all font-semibold text-acier-900">{adresse}</span>. La suite vous
          sera aussi écrite à cette adresse. Rien reçu ? Regardez dans les courriers indésirables.
        </p>
        <BoutonMail email={adresse} className="mt-3" />
      </div>
    </div>
  )
}
