import Stepper from '../../components/Stepper'
import VilleInput from '../../components/VilleInput'
import { useEffect, useState } from 'react'
import { trackViewItem } from '../../lib/analytics'
import { Link, useParams, useNavigate, useLocation } from 'react-router-dom'
import {
  Calendar, CalendarCheck, CheckCircle2, Gauge, HardHat, MapPin, MessageCircle,
  ShieldCheck, Wrench, XCircle,
} from 'lucide-react'
import { useStore } from '../../store/StoreContext'
import { garderBrouillon, lireBrouillon, oublierBrouillon } from '../../lib/brouillon'
import { createRequest, type RequestReceipt } from '../../services/requests'
import { RequestVerification } from '../../components/requests/RequestVerification'
import EmailNotice from '../../components/requests/EmailNotice'
import PriceTable from '../../components/requests/PriceTable'
import OrderFormLink from '../../components/contrat/OrderFormLink'
import { Card, EmptyState, LevelBadge, Modal, fmtPrice } from '../../components/ui'
import { useToast } from '../../components/feedback/Toaster'
import TechnicalSpecs from '../../components/equipment/TechnicalSpecs'
import EquipmentReviews from '../../components/equipment/EquipmentReviews'
import LikeButton from '../../components/equipment/LikeButton'
import { lienWhatsapp } from '../../lib/whatsapp'
import { KM_MAX, MINIMUM_HORS_ABIDJAN, estPorteChar, prixTransport, uniteDuPrix } from '../../lib/porteChar'

export default function EquipmentDetail() {
  const { id } = useParams()
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const { equipment, categories, currentUser } = useStore()
  const eq = equipment.find((e) => e.id === id)
  /*
   * Le formulaire de devis s'ouvre sans compte ; le compte n'est demandé qu'à
   * l'envoi. Si le visiteur revient d'une inscription, son brouillon est repris
   * et la fenêtre se rouvre : il n'a plus qu'à envoyer.
   */
  const cleBrouillon = `devis:${id ?? ''}`
  const [brouillonDevis] = useState(() => lireBrouillon<Record<string, string | number>>(cleBrouillon))
  const [modalOpen, setModalOpen] = useState(() => brouillonDevis !== null)
  /** La photo montrée en grand ; les vignettes la changent. */
  const [photoActive, setPhotoActive] = useState(0)
  const toast = useToast()
  const [sending, setSending] = useState(false)
  const [form, setForm] = useState(() => ({
    startDate: '',
    endDate: '',
    quantity: 1,
    villeDepart: '',
    villeArrivee: '',
    km: '',
    message: '',
    contactName: '',
    contactPhone: '',
    contactEmail: '',
    contactCity: '',
    ...brouillonDevis,
  }))

  // Le compte complète ce qui est resté vide, sans écraser la saisie.
  useEffect(() => {
    if (!currentUser) return
    setForm((f) => ({
      ...f,
      contactName: f.contactName || currentUser.name || '',
      contactPhone: f.contactPhone || currentUser.phone || '',
      contactEmail: f.contactEmail || currentUser.email || '',
      contactCity: f.contactCity || currentUser.city || '',
    }))
  }, [currentUser])
  /** Ce que le déposant garde : sans la référence, il perd son dossier. */
  const [recu, setRecu] = useState<RequestReceipt | null>(null)

  // Une fiche vue = view_item. Avant le retour anticipé : un hook ne se pose
  // pas après une sortie conditionnelle.
  const publie = eq && eq.status === 'PUBLISHED' ? eq : null
  useEffect(() => {
    if (!publie) return
    trackViewItem({
      id: publie.id,
      name: publie.name,
      category: categories.find((c) => c.id === publie.categoryId)?.name,
      kind: 'location',
      price: publie.pricePerDay,
    })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [publie?.id])

  if (!eq || eq.status !== 'PUBLISHED') {
    return (
      <div className="mx-auto max-w-3xl px-4 pt-12">
        <EmptyState title="Engin introuvable ou non publié" subtitle="Seuls les engins publiés sont visibles dans le catalogue." />
        <div className="mt-4 text-center">
          <Link to="/catalogue" className="font-medium text-blue-600 hover:underline">← Retour au catalogue</Link>
        </div>
      </div>
    )
  }

  const cat = categories.find((c) => c.id === eq.categoryId)
  /** Porte-char : prix au kilomètre, le client donne son trajet. */
  const auKm = estPorteChar(eq.categoryId)

  /**
   * Un compte est exigé pour ENVOYER une demande de prix, pas pour la remplir.
   *
   * Un devis engage une machine, une date et un propriétaire : on veut savoir
   * à qui l'on répond. Mais le visiteur explore et remplit librement ; c'est à
   * l'envoi que la saisie est gardée, qu'il s'inscrit, puis qu'il revient sur
   * cette fiche, fenêtre rouverte, pour valider.
   */
  const handleQuoteClick = () => setModalOpen(true)

  /**
   * La demande rejoint le moteur commun.
   *
   * Elle partait vers « /quote-requests », sa propre table et sa propre console :
   * un devis demandé depuis une fiche n'apparaissait pas dans le centre des
   * demandes, et l'administration devait surveiller deux écrans pour ne rien
   * laisser passer. Elle emprunte désormais le même circuit que les huit
   * parcours — même référence, même suivi, même console.
   *
   * L'engin voyage dans le `payload` : c'est ce qui distingue cette demande
   * d'une location décrite de zéro, et ce que l'administration lit en premier.
   */
  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!currentUser) {
      garderBrouillon(cleBrouillon, pathname, form)
      navigate('/inscription', { state: { from: pathname, motif: 'envoi' } })
      return
    }
    setSending(true)
    try {
      const receipt = await createRequest({
        kind: 'RENTAL',
        intent: 'RENT_EQUIPMENT',
        subject: `Location — ${eq.name}`,
        location: auKm ? `${form.villeDepart} — ${form.villeArrivee}` : eq.location,
        contact: {
          name: form.contactName,
          phone: form.contactPhone,
          email: form.contactEmail,
          city: form.contactCity,
        },
        payload: {
          // L'identifiant, et non la seule référence d'affichage : c'est par
          // lui que la réservation née de l'acceptation retrouve la machine.
          equipmentId: eq.id,
          equipmentRef: eq.reference,
          equipmentName: eq.name,
          brandModel: `${eq.brand} ${eq.model}`,
          quantity: String(form.quantity),
          startDate: form.startDate,
          endDate: auKm ? form.startDate : form.endDate,
          ...(auKm ? { villeDepart: form.villeDepart, villeArrivee: form.villeArrivee, km: form.km } : {}),
          description: form.message,
        },
      })
      setRecu(receipt)
      oublierBrouillon(cleBrouillon)
      if (receipt.status !== 'PENDING_VERIFICATION') {
        toast.success(
          'Commande envoyée',
          `Votre référence : ${receipt.reference}. VOLTA confirme votre commande et vous l’écrit par e-mail.`,
        )
      }
    } catch (err) {
      toast.fromError(err, 'Demande non envoyée')
    } finally {
      setSending(false)
    }
  }

  const input = 'w-full rounded-lg border border-papier-200 p-2 text-sm'

  /* La photo regardée en grand.

     La fiche posait la première photo en grand et les autres en vignettes
     inertes : on voyait qu'il y en avait six, on n'en voyait qu'une. Cliquer
     une vignette la met au-dessus — c'est le geste qu'on fait d'instinct, et
     il ne coûte qu'un index. */
  const photos = eq.photos.length > 0 ? eq.photos : ['/images/placeholders/equipment.svg']
  const grande = photos[Math.min(photoActive, photos.length - 1)]

  /** Aujourd'hui, au format du champ date : on ne loue pas dans le passé. */
  const aujourdHui = new Date().toISOString().slice(0, 10)

  /**
   * Le prix de la commande, à partir de la période saisie.
   *
   * Prix catalogue par heure × (8 h × jours) × quantité :
   * exactement le calcul que fait le serveur, qui le refait de son côté et le
   * fige dans la commande. Ce qui s'affiche ici est donc ce qui sera payé.
   *
   * Nul tant que la période n'est pas complète ou cohérente.
   */
  const estimation = (() => {
    if (auKm) {
      const quantite = Math.max(1, form.quantity)
      const p = prixTransport(eq.pricePerDay, Number(form.km), quantite, form.villeDepart, form.villeArrivee)
      return p && { jours: 1, heures: null, quantite, ...p }
    }
    const debut = Date.parse(form.startDate)
    const fin = Date.parse(form.endDate)
    if (Number.isNaN(debut) || Number.isNaN(fin) || fin < debut) return null
    const jours = Math.round((fin - debut) / 86_400_000) + 1
    const quantite = Math.max(1, form.quantity)
    // Huit heures par jour de la période : fixé, non modifiable par le client.
    const heures = jours * 8
    const sousTotal = eq.pricePerDay * heures * quantite
    return { jours, heures, quantite, sousTotal, frais: 0, total: sousTotal }
  })()

  const lienWa = lienWhatsapp({
    /* « Komatsu PC210LC-8 — Komatsu PC210LC-8 » : le nom porte déjà la marque
       et le modèle sur la plupart des fiches. On ne les ajoute que s'ils
       manquent, sinon le message s'ouvre sur une répétition. */
    objet: eq.name.includes(eq.model) ? eq.name : `${eq.name} — ${eq.brand} ${eq.model}`,
    reference: eq.reference,
    precision: `Tarif affiché : ${fmtPrice(eq.pricePerDay)} / ${uniteDuPrix(eq.categoryId)}`,
  })

  return (
    <div className="mx-auto max-w-6xl px-4 pb-16 pt-8">
      <Link to="/catalogue" className="text-sm font-medium text-blue-600 hover:underline">← Retour au catalogue</Link>

      <div className="mt-4 grid gap-6 lg:grid-cols-2">
        <div>
          <img
            loading="eager"
            src={grande}
            alt={eq.name}
            className="h-72 w-full rounded-xl object-cover sm:h-80"
          />
          {photos.length > 1 && (
            <div className="mt-2 flex gap-2 overflow-x-auto pb-1">
              {photos.map((p, i) => (
                <button
                  key={i}
                  type="button"
                  onClick={() => setPhotoActive(i)}
                  aria-label={`Photo ${i + 1} sur ${photos.length}`}
                  aria-current={i === photoActive ? 'true' : undefined}
                  className={`shrink-0 overflow-hidden rounded-lg ring-2 transition ${
                    i === photoActive ? 'ring-btp-500' : 'ring-transparent hover:ring-papier-300'
                  }`}
                >
                  <img loading="lazy" src={p} alt="" className="h-16 w-24 object-cover" />
                </button>
              ))}
            </div>
          )}
        </div>

        <div>
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex flex-wrap items-center gap-2">
              <h1 className="text-2xl font-bold">{eq.name}</h1>
              <LevelBadge level={eq.level} />
            </div>
            {/* Public, et distinct du favori : celui-ci dit aux autres que la
                machine plaît, l'autre la range dans sa propre liste. */}
            <LikeButton equipmentId={eq.id} />
          </div>
          <div className="mt-1 text-sm text-papier-600">
            {cat?.name} · {eq.brand} {eq.model}
          </div>

          {/* Le tarif est le prix de la commande : prix par heure × heures.
              Il est copié dans la commande au moment où le client la passe. */}
          <div className="mt-3">
            <div className="text-2xl font-bold text-blue-700">
              {fmtPrice(eq.pricePerDay)} <span className="text-base font-semibold">/ {uniteDuPrix(eq.categoryId)}</span>
            </div>
            <p className="mt-0.5 text-xs text-papier-600">
              {auKm
                ? `Le total est calculé sur vos kilomètres. Minimum ${fmtPrice(MINIMUM_HORS_ABIDJAN)} hors d’Abidjan.`
                : 'Prix ferme : le total est calculé automatiquement sur vos dates, à 8 h par jour.'}
            </p>
          </div>

          {/* La disponibilité en tête, séparée du reste : c'est la première
              chose qu'on vérifie, et elle décide si l'on lit la suite. */}
          <div
            className={`mt-4 flex items-center gap-2 rounded-lg px-3.5 py-2.5 text-sm font-semibold ${
              eq.available
                ? 'bg-emerald-50 text-emerald-800 ring-1 ring-emerald-200'
                : 'bg-red-50 text-red-800 ring-1 ring-red-200'
            }`}
          >
            {eq.available ? <CheckCircle2 size={16} aria-hidden /> : <XCircle size={16} aria-hidden />}
            {eq.available ? 'Disponible à la location' : 'Indisponible pour le moment'}
          </div>

          <div className="mt-3 grid grid-cols-2 gap-3 text-sm">
            <Card className="flex items-center gap-2 p-3">
              <MapPin size={15} className="shrink-0 text-papier-600" />
              {eq.location}
            </Card>
            <Card className="flex items-center gap-2 p-3">
              <Calendar size={15} className="shrink-0 text-papier-600" />
              Année : {eq.year || '—'}
            </Card>
            <Card className="flex items-center gap-2 p-3">
              <Gauge size={15} className="shrink-0 text-papier-600" />
              {eq.hours.toLocaleString('fr-FR')} h compteur
            </Card>
            <Card className="flex items-center gap-2 p-3">
              <Wrench size={15} className="shrink-0 text-papier-600" />
              {eq.declaredCondition}
            </Card>
            {eq.withOperator && (
              <Card className="flex items-center gap-2 p-3">
                <HardHat size={15} className="shrink-0 text-papier-600" />
                Opérateur possible
              </Card>
            )}
            {/* La date dit depuis quand la machine est contrôlée. Un parc
                inspecté il y a trois ans et un parc inspecté le mois dernier
                portent le même badge ; seule la date les sépare. */}
            {eq.lastInspectionAt && (
              <Card className="flex items-center gap-2 p-3">
                <ShieldCheck size={15} className="shrink-0 text-emerald-600" />
                Inspecté le {new Date(eq.lastInspectionAt).toLocaleDateString('fr-FR')}
              </Card>
            )}
          </div>

          <p className="mt-4 text-sm leading-relaxed text-papier-600">{eq.description}</p>

          <Card className="mt-4 flex items-start gap-3 p-4 text-sm">
            <ShieldCheck size={18} className="mt-0.5 shrink-0 text-btp-500" aria-hidden />
            <span>
              <span className="block font-semibold text-acier-900">Fournisseur vérifié par VOLTA</span>
              {/* L'identité ne sort pas de la plateforme : le client sait qu'il
                  y a un propriétaire contrôlé, et c'est VOLTA qui en répond. */}
              <span className="mt-0.5 block text-papier-600">
                Parc contrôlé avant mise en ligne. VOLTA reste votre interlocuteur du devis à la
                restitution.
              </span>
            </span>
          </Card>

          {/* Deux voies vers la même équipe : le formulaire pour qui veut un
              devis écrit, WhatsApp pour qui est sur un chantier et parle plus
              vite qu'il n'écrit. Le message part déjà rempli de l'objet et de
              la référence — sans quoi il faut trois échanges pour apprendre de
              quelle machine on parle. */}
          <div className="mt-5 grid gap-2">
            <button
              onClick={handleQuoteClick}
              className="flex w-full items-center justify-center gap-2 rounded-lg bg-blue-600 py-3 font-semibold text-white transition hover:bg-blue-700"
            >
              <CalendarCheck size={17} aria-hidden />
              {auKm ? 'Commander — calculer mon trajet' : 'Commander — choisir mes dates'}
            </button>
            <a
              href={lienWa}
              target="_blank"
              rel="noopener noreferrer"
              className="flex w-full items-center justify-center gap-2 rounded-lg bg-[#25D366] py-3 font-semibold text-white transition hover:bg-[#1da851]"
            >
              <MessageCircle size={17} aria-hidden />
              Écrire sur WhatsApp
            </a>
            <p className="text-center text-xs text-papier-600">
              {auKm ? 'Indiquez votre trajet' : 'Choisissez vos dates'} : le total s’affiche avant l’envoi, VOLTA confirme la commande.
            </p>
          </div>
        </div>
      </div>

      {/* Sous le pli : ce qui se lit quand on a déjà décidé que la machine
          pourrait convenir — les chiffres, puis l'avis de ceux qui l'ont eue. */}
      <div className="mt-8 grid gap-5 lg:grid-cols-2">
        <TechnicalSpecs eq={eq} />
        <EquipmentReviews equipmentId={eq.id} equipmentName={eq.name} />
      </div>

      <Modal
        open={modalOpen}
        onClose={() => {
          setModalOpen(false)
          setRecu(null)
        }}
        title={recu ? 'Commande transmise' : `Commande — ${eq.name}`}
      >
        {recu && recu.status === 'PENDING_VERIFICATION' ? (
          <RequestVerification receipt={recu} onVerified={() => setRecu({ ...recu, status: 'RECEIVED' })} />
        ) : recu ? (
          /* L'accusé, et pas un simple « c'est envoyé ».
             Le suivi se fait par référence et jeton : les afficher ailleurs
             qu'ici serait les perdre, car le serveur ne les redonne jamais. */
          <div className="grid gap-4 text-center">
            <p className="text-sm text-papier-700">
              {estimation
                ? `Commande de ${fmtPrice(estimation.total)} reçue. VOLTA la confirme et vous envoie la confirmation par e-mail.`
                : 'Commande reçue. VOLTA la confirme et vous envoie la confirmation par e-mail.'}
            </p>
            <EmailNotice email={form.contactEmail} />
            <div className="rounded-xl border border-emerald-300 bg-emerald-50 px-5 py-4">
              <span className="text-xs font-semibold uppercase tracking-widest text-papier-600">
                Votre référence
              </span>
              <span className="mt-1 block font-mono text-lg font-bold text-acier-900">
                {recu.trackingCode}
              </span>
            </div>
            <div className="flex justify-center">
              <OrderFormLink requestId={recu.id} reference={recu.reference} orderedAt={estimation ? recu.createdAt : null} />
            </div>
            <Link
              to="/client"
              className="rounded-lg bg-acier-900 py-2.5 font-semibold text-white transition hover:bg-acier-800"
            >
              Voir mes commandes
            </Link>
            <Link
              to={`/suivi?ref=${encodeURIComponent(recu.reference)}&token=${encodeURIComponent(recu.trackingToken)}`}
              className="text-sm font-semibold text-btp-700 hover:underline"
            >
              Suivre ma commande
            </Link>
            <p className="text-xs text-papier-600">
              Pas besoin de retenir ce numéro : la commande est dans votre espace, et le lien de suivi
              est dans l’e-mail reçu.
            </p>
          </div>
        ) : (
        <form onSubmit={submit} className="grid gap-3">
          <p className="rounded-lg bg-blue-50 px-3 py-2 text-xs text-blue-800">
            {auKm ? 'Indiquez votre trajet' : 'Choisissez vos dates'} : le total est calculé au prix du catalogue. VOLTA confirme ensuite votre commande.
          </p>
          {/* Le calendrier ne propose pas le passé, et la fin ne précède pas
              le début : une période impossible part sinon au serveur, qui la
              refuse — après que le visiteur a tout rempli. */}
          {auKm && (
            <div className="grid gap-3 sm:grid-cols-2">
              <div>
                <label className="mb-1 block text-xs font-medium text-papier-600" htmlFor="devis-depart">Lieu de départ *</label>
                <VilleInput id="devis-depart" required className={input} value={form.villeDepart}
                  onChange={(villeDepart) => setForm((f) => ({ ...f, villeDepart }))} />
              </div>
              <div>
                <label className="mb-1 block text-xs font-medium text-papier-600" htmlFor="devis-arrivee">Lieu d’arrivée *</label>
                <VilleInput id="devis-arrivee" required className={input} value={form.villeArrivee}
                  onChange={(villeArrivee) => setForm((f) => ({ ...f, villeArrivee }))} />
              </div>
            </div>
          )}
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-xs font-medium text-papier-600" htmlFor="devis-debut">
                {auKm ? 'Date du transport *' : 'Date de début *'}
              </label>
              <input
                id="devis-debut"
                required
                type="date"
                min={aujourdHui}
                className={input}
                value={form.startDate}
                onChange={(e) => setForm({ ...form, startDate: e.target.value })}
              />
            </div>
            {auKm ? (
              <div>
                <label className="mb-1 block text-xs font-medium text-papier-600" htmlFor="devis-km">Kilomètres du trajet *</label>
                <input id="devis-km" required type="number" inputMode="numeric" min={1} max={KM_MAX} step={1} placeholder="ex : 350"
                  className={input} value={form.km} onChange={(e) => setForm({ ...form, km: e.target.value })} />
              </div>
            ) : (
            <div>
              <label className="mb-1 block text-xs font-medium text-papier-600" htmlFor="devis-fin">
                Date de fin *
              </label>
              <input
                id="devis-fin"
                required
                type="date"
                min={form.startDate || aujourdHui}
                className={input}
                value={form.endDate}
                onChange={(e) => setForm({ ...form, endDate: e.target.value })}
              />
            </div>
            )}
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-papier-600" htmlFor="devis-quantite">
              Quantité *
            </label>
            <Stepper
              id="devis-quantite"
              label="quantité"
              max={50}
              value={String(form.quantity)}
              onChange={(q) => setForm({ ...form, quantity: Number(q) || 1 })}
            />
          </div>

          {/* Le prix de la commande, dès que la période est saisie : c'est
              celui que le serveur recalcule et fige, donc celui qui sera payé. */}
          {estimation && (
            <PriceTable
              pricing={{
                unitPrice: eq.pricePerDay,
                unit: auKm ? 'KM' : 'HOUR',
                distanceKm: auKm ? Number(form.km) : null,
                durationDays: estimation.jours,
                durationHours: estimation.heures,
                quantity: estimation.quantite,
                subtotal: estimation.sousTotal,
                extraFees: estimation.frais,
                total: estimation.total,
              }}
            />
          )}
          <div>
            <label className="mb-1 block text-xs font-medium text-papier-600">Message ou détails supplémentaires</label>
            <textarea className={input} rows={2} placeholder="Ex: conditions d'accès, contraintes spéciales..." value={form.message} onChange={(e) => setForm({ ...form, message: e.target.value })} />
          </div>
          <div className="mt-1 border-t border-papier-200 pt-3">
            <p className="mb-2 text-xs font-bold uppercase tracking-wider text-papier-600">
              Vos coordonnées
            </p>
            <div className="grid gap-3 sm:grid-cols-2">
              <div>
                <label className="mb-1 block text-xs font-medium text-papier-600" htmlFor="devis-nom">
                  Nom complet *
                </label>
                <input id="devis-nom" required className={input} value={form.contactName}
                  onChange={(e) => setForm({ ...form, contactName: e.target.value })} />
              </div>
              <div>
                <label className="mb-1 block text-xs font-medium text-papier-600" htmlFor="devis-tel">
                  Téléphone *
                </label>
                <input id="devis-tel" required type="tel" className={input} value={form.contactPhone}
                  onChange={(e) => setForm({ ...form, contactPhone: e.target.value })} />
              </div>
              <div>
                <label className="mb-1 block text-xs font-medium text-papier-600" htmlFor="devis-mail">
                  Email
                </label>
                <input id="devis-mail" type="email" className={input} value={form.contactEmail}
                  onChange={(e) => setForm({ ...form, contactEmail: e.target.value })} />
              </div>
              <div>
                <label className="mb-1 block text-xs font-medium text-papier-600" htmlFor="devis-ville">
                  Ville *
                </label>
                <VilleInput id="devis-ville" required className={input} value={form.contactCity}
                  onChange={(contactCity) => setForm((f) => ({ ...f, contactCity }))} />
              </div>
            </div>
          </div>

          <button
            type="submit"
            disabled={sending}
            className="mt-2 rounded-lg bg-btp-500 py-2.5 font-semibold text-white transition hover:bg-btp-600 disabled:opacity-60"
          >
            {sending
              ? 'Envoi en cours…'
              : currentUser
                ? estimation
                  ? `Commander pour ${fmtPrice(estimation.total)}`
                  : 'Commander'
                : 'Valider et créer mon compte'}
          </button>
        </form>
        )}
      </Modal>
    </div>
  )
}
