import { ExternalLink } from 'lucide-react'
import { lienBoiteMail } from '../../lib/messagerie'

/** « Voir mes mails » : seulement quand on sait où est la boîte. Sinon, le conseil écrit suffit. */
export default function BoutonMail({ email, className = '' }: { email?: string | null; className?: string }) {
  const lien = lienBoiteMail(email)
  if (!lien) return null
  return (
    <a
      href={lien}
      target="_blank"
      rel="noopener noreferrer"
      className={`inline-flex shrink-0 items-center justify-center gap-2 rounded-lg bg-acier-900 px-4 py-2.5 text-sm font-semibold text-white transition hover:bg-acier-800 ${className}`}
    >
      Voir mes mails
      <ExternalLink size={14} aria-hidden />
    </a>
  )
}
