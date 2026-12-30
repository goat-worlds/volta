import type { Reponse } from '../../services/requests'

const COMMUN: Record<string, string> = {
  REQUEST_RECEIVED: 'Demande reçue',
  REQUEST_QUOTE_SENT: 'Prix proposé',
  REQUEST_VALIDATED: 'Commande confirmée',
  REQUEST_MISSION: 'Prestation démarrée',
  REQUEST_DONE: 'Prestation terminée',
  REQUEST_CLOSED: 'Dossier clôturé',
}
const CANDIDATURE: Record<string, string> = {
  REQUEST_RECEIVED: 'Candidature reçue',
  REQUEST_SEARCHING: 'Candidature retenue',
  REQUEST_QUOTE_SENT: 'Entretien programmé',
  REQUEST_VALIDATED: 'Candidature acceptée',
  REQUEST_MISSION: 'En mission',
  REQUEST_DONE: 'Intégration terminée',
  REQUEST_CLOSED: 'Dossier clôturé',
}

function libelle(r: Reponse, intent?: string | null): string | undefined {
  if (r.action === 'REQUEST_MEETING') {
    return r.rendezVous === 'annulé' ? 'Entretien annulé' : `Entretien fixé : ${r.rendezVous}`
  }
  return (intent === 'JOIN_TECHNICAL_TEAM' ? CANDIDATURE : COMMUN)[r.action]
}

/** Les réponses de VOLTA avec leur date : elles restent lisibles une fois le dossier clôturé. */
export default function ReponsesVolta({ reponses, intent }: { reponses?: Reponse[]; intent?: string | null }) {
  const lignes = (reponses ?? []).flatMap((r) => {
    const texte = libelle(r, intent)
    return texte ? [{ at: r.at, texte }] : []
  })
  if (lignes.length === 0) return null
  return (
    <ul className="space-y-1.5 text-sm" aria-label="Réponses de VOLTA">
      {lignes.map((l) => (
        <li key={l.at + l.texte} className="flex flex-wrap justify-between gap-x-4">
          <span className="font-medium text-acier-900">{l.texte}</span>
          <span className="text-xs text-slate-500">
            {new Date(l.at).toLocaleString('fr-FR', { dateStyle: 'medium', timeStyle: 'short' })}
          </span>
        </li>
      ))}
    </ul>
  )
}
