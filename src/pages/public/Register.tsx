import { useEffect, useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { ArrowRight, BookmarkCheck, Mail, Phone, User, X } from 'lucide-react'
import { useStore } from '../../store/StoreContext'
import { HelpLine, PasswordField } from '../../components/auth/AuthKit'
import { saveSignup } from '../../services/account'

/**
 * Création de compte : un seul formulaire, sans choix de profil.
 *
 * C'est l'unique page vers laquelle le site renvoie un visiteur sans compte
 * qui veut envoyer une demande (parcours, fiche d'engin, Market). Elle ne
 * demande que le strict nécessaire : nom, e-mail, téléphone, mot de passe.
 * Le compte créé est un compte client particulier ; une fois le code saisi,
 * la personne est connectée et revient à sa demande.
 *
 * Les comptes fournisseur et technicien ne se créent plus ici (demande du
 * 14/12/2026) : VOLTA les ouvre depuis la console.
 */

export default function Register() {
  const { register } = useStore()
  const navigate = useNavigate()
  const location = useLocation()

  /**
   * D'où vient le visiteur, s'il a été renvoyé ici.
   *
   * Une fiche d'engin et une annonce du Market exigent un compte avant de
   * laisser demander un prix. Elles passent leur adresse ; sans cette reprise,
   * l'inscription déposerait le nouveau venu sur son tableau de bord et il
   * devrait retrouver seul la machine qu'il regardait une minute plus tôt.
   */
  const etat = location.state as { from?: string; motif?: string } | null
  const retour = etat?.from ?? null
  /** Venu de « Valider » : sa demande attend, on le lui dit. */
  const pourEnvoyer = etat?.motif === 'envoi'

  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [phone, setPhone] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  /** Le pop-up « demande gardée », sous le titre, à l’arrivée. */
  const [popup, setPopup] = useState(pourEnvoyer)

  useEffect(() => {
    if (!popup) return
    const fermer = (e: KeyboardEvent) => e.key === 'Escape' && setPopup(false)
    window.addEventListener('keydown', fermer)
    return () => window.removeEventListener('keydown', fermer)
  }, [popup])

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      const pending = await register({
        name, email, phone, password, role: 'CLIENT', clientType: 'PARTICULIER',
      })
      // Le compte existe, fermé : il s'ouvre avec le code envoyé à l'adresse.
      // La page d'origine suit, pour y revenir une fois le code saisi.
      const flow = { flowId: pending.flowId, maskedEmail: pending.maskedEmail, retour }
      saveSignup(flow)
      navigate('/inscription/code', { state: { flow } })
    } catch (err) {
      /*
       * Le serveur dit pourquoi ; l'écran le disait à sa place.
       *
       * Le refus était remplacé par une supposition — « l'email est peut-être
       * déjà utilisé » — alors que le serveur avait répondu « Le RCCM et la DFE
       * sont requis », ou « Un compte existe déjà avec ce numéro », ou « La
       * pièce d'identité du gérant est requise ». Celui qui s'inscrivait
       * corrigeait son adresse en boucle pendant que la vraie cause était
       * ailleurs.
       *
       * La supposition ne sert plus que de dernier recours, quand le serveur
       * est injoignable et qu'il n'y a donc aucun message à lire.
       */
      const raison = err instanceof Error ? err.message.trim() : ''
      setError(
        raison || 'Inscription impossible. Ce numéro ou cet e-mail est peut-être déjà enregistré.',
      )
    } finally {
      setBusy(false)
    }
  }

  const champ =
    'w-full rounded-lg border border-papier-200 bg-white py-2.5 pl-10 pr-3 text-sm text-acier-900 ' +
    'transition placeholder:text-papier-400 focus:border-btp-400 focus:outline-none focus:ring-2 focus:ring-btp-400/25'
  const etiquette = 'mb-1.5 block text-sm font-medium text-papier-700'
  const picto = 'pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-papier-400'

  return (
    <div className="flex min-h-[calc(100svh-4rem)] items-start justify-center bg-papier-50 px-4 py-10 sm:px-8 sm:py-14">
      <div className="w-full max-w-lg rounded-2xl border border-papier-200 bg-white p-6 shadow-xl shadow-acier-900/5 sm:p-10">
        <span className="volta-eyebrow block text-btp-600">
          <span aria-hidden className="mr-2 inline-block h-4 w-1 rounded-sm bg-btp-500 align-middle" />
          Créer un compte
        </span>
        <h1 className="volta-display mt-2 text-3xl text-acier-900 sm:text-4xl">Rejoignez VOLTA</h1>

        {popup && (
          <div
            role="alertdialog"
            aria-labelledby="popup-garde-titre"
            aria-describedby="popup-garde-texte"
            className="volta-popup-in relative mt-5 rounded-xl border border-amber-200 bg-amber-50 p-4 pr-10 shadow-lg shadow-amber-900/10"
          >
            <button
              type="button"
              onClick={() => setPopup(false)}
              aria-label="Fermer le message"
              className="absolute right-2 top-2 rounded-lg p-1.5 text-amber-700 transition hover:bg-amber-100"
            >
              <X size={16} aria-hidden />
            </button>
            <div className="flex gap-3">
              <span className="grid size-9 shrink-0 place-items-center rounded-full bg-white text-amber-600 shadow-sm">
                <BookmarkCheck size={18} aria-hidden />
              </span>
              <div>
                <p id="popup-garde-titre" className="text-sm font-bold text-acier-900">
                  Votre demande est gardée
                </p>
                <p id="popup-garde-texte" className="mt-0.5 text-sm leading-relaxed text-amber-900">
                  Créez votre compte (ou connectez-vous) : vous reviendrez aussitôt à votre demande
                  pour la valider.
                </p>
              </div>
            </div>
          </div>
        )}

        <p className="mt-4 text-sm leading-relaxed text-papier-600">
          Quelques informations suffisent. Un code de confirmation vous sera envoyé par e-mail.
        </p>

        <form onSubmit={submit} className="mt-6 grid gap-4">
          <div>
            <label className={etiquette} htmlFor="inscription-nom">
              Nom complet <span className="text-btp-600">*</span>
            </label>
            <div className="relative">
              <User className={picto} aria-hidden />
              <input
                id="inscription-nom"
                required
                value={name}
                onChange={(e) => setName(e.target.value)}
                autoComplete="name"
                placeholder="Jean Konan"
                className={champ}
              />
            </div>
          </div>

          <div>
            <label className={etiquette} htmlFor="inscription-email">
              E-mail <span className="text-btp-600">*</span>
            </label>
            <div className="relative">
              <Mail className={picto} aria-hidden />
              <input
                id="inscription-email"
                type="email"
                required
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                autoComplete="email"
                placeholder="vous@exemple.ci"
                className={champ}
              />
            </div>
          </div>

          <div>
            <label className={etiquette} htmlFor="inscription-tel">
              Téléphone <span className="text-btp-600">*</span>
            </label>
            <div className="relative">
              <Phone className={picto} aria-hidden />
              <input
                id="inscription-tel"
                type="tel"
                required
                value={phone}
                onChange={(e) => setPhone(e.target.value)}
                autoComplete="tel"
                placeholder="Votre numéro, 10 chiffres"
                className={champ}
              />
            </div>
          </div>

          <PasswordField
            id="inscription-motdepasse"
            label="Mot de passe *"
            value={password}
            onChange={setPassword}
            autoComplete="new-password"
            gauge
            avoid={[name, email]}
          />

          {error && (
            <p role="alert" className="rounded-lg bg-red-50 px-4 py-3 text-sm text-red-700">
              {error}
            </p>
          )}

          <button
            type="submit"
            disabled={busy}
            className="mt-2 inline-flex w-full items-center justify-center gap-2 rounded-xl bg-btp-500 py-3.5 text-sm font-bold text-white shadow-sm transition hover:bg-btp-600 disabled:opacity-60"
          >
            {busy ? 'Création…' : 'Créer mon compte'}
            {!busy && <ArrowRight size={16} aria-hidden />}
          </button>
        </form>

        <p className="mt-6 text-center text-sm text-papier-600">
          Vous avez déjà un compte ?{' '}
          <Link to="/connexion" state={retour ? { from: retour } : undefined} className="font-semibold text-btp-600 hover:text-btp-700">
            Se connecter
          </Link>
        </p>
        <div className="mt-6 border-t border-papier-200 pt-1">
          <HelpLine />
        </div>
      </div>
    </div>
  )
}
