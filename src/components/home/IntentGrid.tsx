import { Link } from 'react-router-dom'
import { ArrowRight, ChevronDown, FileText } from 'lucide-react'
import { PARCOURS_ACCUEIL, intentById } from '../../lib/intents'
import { Reveal, Section } from '../site/SiteKit'
import { useCoverLock } from '../../lib/useCoverLock'

/**
 * « Que souhaitez-vous faire ? »
 *
 * C'est l'entrée du site : huit parcours, chacun menant à son formulaire ou
 * au catalogue.
 *
 * <h2>Pourquoi une photo par carte</h2>
 *
 * Les huit parcours ont été un sommaire numéroté, puis huit cartes de texte
 * distinguées par un seul pictogramme : il fallait lire les huit titres pour
 * trouver le sien. Une photo se reconnaît avant d'être lue — un chef de
 * chantier repère sa pelle sans déchiffrer « Je veux louer un engin ».
 *
 * <h2>Deux colonnes sur téléphone</h2>
 *
 * Une colonne unique donnait huit cartes pleine largeur : le huitième parcours
 * arrivait après deux écrans et demi de défilement, et personne ne le voyait.
 * À deux par ligne la grille tient en un écran et demi — mais une carte fait
 * alors 160 px, d'où le titre bridé à deux lignes, la phrase masquée et la
 * pastille réduite. Sans ces réglages, deux colonnes donneraient huit cartes
 * déformées plutôt qu'une grille lisible.
 */
export default function IntentGrid({
  /**
   * Niveau du titre. Les parcours ouvrent l'accueil : ils y portent le titre
   * de la page. Ailleurs, la couverture le porte avant eux.
   */
  heading = 'h2',
  /**
   * Mode couverture : la grille retient la page jusqu'au clic sur « Découvrir ».
   *
   * Les huit parcours sont ce que VOLTA a à offrir ; les donner d'emblée vaut
   * mieux que de les faire défiler au milieu d'un argumentaire.
   *
   * Les cartes gardent leur taille pleine — photo, phrase et flèche. La grille
   * dépasse alors un écran sur bien des portables, et c'est pourquoi le verrou
   * se mesure avant de se poser : il ne retient la page que s'il peut la
   * retenir sans couper son propre bouton (voir `useCoverLock`).
   */
  cover = false,
}: {
  heading?: 'h1' | 'h2'
  cover?: boolean
} = {}) {
  const Titre = heading
  const { sectionRef, locked, reveal } = useCoverLock()

  // L'ordre vient de la maquette, pas du classement par public : les quatre
  // parcours partenaires vivent sur « Collaborons », pas sur la premiere page.
  const ordered = PARCOURS_ACCUEIL.map(intentById).filter((x) => x !== undefined)

  return (
    <Section
      id="intentions"
      tone="muted"
      ref={cover ? sectionRef : undefined}
      // La couverture ouvre la page, juste sous la barre : les 80 px de respir
      // du rythme commun y creusent un vide avant le premier mot, et repoussent
      // la huitième carte sous la ligne de flottaison. Elle garde sa respiration
      // en bas, pour ne pas coller à la section suivante.
      padding={cover ? 'none' : 'default'}
      /*
       * Un écran plein, exactement.
       *
       * `100svh` et non `100vh` : sur mobile, `vh` compte la barre d'adresse du
       * navigateur comme si elle n'existait pas, et la couverture dépasse de sa
       * hauteur. Les 4rem retirés sont ceux de la barre, qui est en `sticky` et
       * ne se soustrait donc pas d'elle-même.
       *
       * Le contenu se centre verticalement : sur un grand écran, les huit cartes
       * se poseraient sinon en haut avec un vide sous le bouton.
       */
      className={
        cover
          ? /*
             * Tant que le verrou tient, la couverture est sa propre zone de
             * défilement.
             *
             * Sur un téléphone, les huit cartes font 1060 px pour 844 px
             * d'écran : verrouiller la page sans cela cacherait les quatre
             * dernières derrière un défilement qu'on vient d'interdire. Ici,
             * on parcourt les huit, on ne passe pas au-delà — ce qui est
             * exactement ce que la couverture promet.
             *
             * `overscroll-contain` empêche le geste de se propager au document
             * quand on atteint le bas : sans lui, un doigt insistant reprend la
             * page là où le verrou l'avait arrêtée.
             *
             * Les 28 rem du bas dégagent le bouton, qui flotte au-dessus : la
             * huitième carte s'arrêterait sinon dessous.
             */
            `flex min-h-[calc(100svh-4rem)] flex-col justify-center pt-6 sm:pt-8 ${
              locked
                ? 'max-h-[calc(100svh-4rem)] overflow-y-auto overscroll-contain pb-28'
                : 'pb-10'
            }`
          : ''
      }
    >
      {/* La couverture n'a pas de chapeau : huit cartes illustrées disent
          d'elles-mêmes ce qu'on peut faire, et le titre leur prenait la hauteur
          qui manquait au bouton pour tenir à l'écran. Le titre reste, pour les
          lecteurs d'écran et les moteurs : une page sans <h1> n'a pas de sujet. */}
      {cover && <Titre className="sr-only">Que recherchez-vous ?</Titre>}

      <div
        className={`flex flex-col gap-5 sm:flex-row sm:items-end sm:justify-between ${
          cover ? 'hidden' : ''
        }`}
      >
        <Reveal>
          <span className="volta-eyebrow text-btp-600">
            <span aria-hidden className="mr-2 inline-block h-4 w-1 rounded-sm bg-btp-500 align-middle" />
            Parcours VOLTA
          </span>
          <Titre className="volta-display mt-3 text-4xl text-acier-900 sm:text-5xl">
            Que recherchez-vous ?
          </Titre>
          <p className="mt-3 max-w-2xl text-base leading-relaxed text-papier-600">
            Choisissez votre besoin et accédez au bon parcours. Pas besoin de créer un compte.
          </p>
        </Reveal>

        {/* Celui qui a déjà déposé une demande ne vient pas en déposer une
            seconde : il vient voir où en est la sienne. */}
        <Reveal delay={0.08}>
          <Link
            to="/suivi"
            className="inline-flex items-center gap-2 rounded-full border border-papier-200 bg-white px-5 py-3 text-sm font-semibold text-acier-900 shadow-xs transition hover:border-btp-300 hover:text-btp-700"
          >
            <FileText size={15} className="text-btp-500" aria-hidden />
            J’ai déjà un numéro de demande
            <ArrowRight size={15} aria-hidden />
          </Link>
        </Reveal>
      </div>

      <div
        className={`grid grid-cols-2 gap-3 sm:gap-5 lg:grid-cols-4 ${
          cover ? 'mt-6' : 'mt-8'
        }`}
      >
        {ordered.map((intent, i) => (
          <Reveal key={intent.id} delay={(i % 4) * 0.06}>
            <Link
              to={intent.to}
              className="group flex h-full flex-col overflow-hidden rounded-xl border border-papier-200 bg-white shadow-xs transition hover:-translate-y-0.5 hover:border-btp-300 hover:shadow-md focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-btp-400 focus-visible:ring-offset-2"
            >
              <span className="relative block h-24 overflow-hidden bg-papier-200 sm:h-28">
                <img
                  src={intent.image}
                  alt=""
                  aria-hidden
                  loading="lazy"
                  className={`h-full w-full object-cover transition duration-500 group-hover:scale-105 ${
                    intent.frame?.image ?? ''
                  }`}
                />

                {/* La marque, posée par la carte et non par le fichier.
                    
                    Les photos portent déjà un filigrane incrusté, mais il vit en
                    bas à droite et ces vignettes font 303 x 112 : `object-cover`
                    rogne une photo en 1,5:1 pour la faire entrer dans du 2,7:1,
                    et ce coin-là est le premier à partir. Sur les huit cartes,
                    on n'en voyait qu'un éclat tronqué, ou rien.
                    
                    Aucun placement dans le fichier ne survit à la fois au plein
                    format et à ce recadrage : l'un garde les bords, l'autre le
                    centre. La vignette pose donc sa propre marque, à une taille
                    qu'elle maîtrise. Le filigrane du fichier continue de
                    protéger l'image là où elle circule. */}
                <span className={`pointer-events-none absolute bottom-1.5 right-1.5 ${intent.frame?.badge ?? 'flex'} items-center gap-1 rounded-md bg-acier-900/70 px-1.5 py-1 backdrop-blur-[2px]`}>
                  <img src="/images/logo-volta-mark.png" alt="" aria-hidden className="h-3.5 w-auto" />
                  <span className="text-[8px] font-bold uppercase leading-none tracking-wider text-white">
                    Volta
                    <span className="mt-px block text-[6px] font-semibold tracking-normal text-acier-200">
                      by Génie Sélect Digital
                    </span>
                  </span>
                </span>
              </span>

              <span className="relative flex flex-1 flex-col p-3 pt-6 sm:p-4 sm:pt-7">
                {/* La pastille chevauche la photo, comme sur la maquette :
                    elle rattache le pictogramme à l'image sans lui prendre
                    de hauteur dans le texte. */}
                <span className="absolute -top-5 left-3 grid size-10 place-items-center rounded-xl bg-btp-500 text-white shadow-sm sm:left-4 sm:size-11">
                  <intent.icon size={19} aria-hidden />
                </span>

                <span className="line-clamp-2 text-sm font-bold leading-snug text-acier-900 transition group-hover:text-btp-700">
                  {intent.title}
                </span>

                {/* Masquée à deux colonnes : sous 170 px, trois lignes de gris
                    poussent la flèche hors de vue sans rien apprendre. */}
                <span className="mt-1 hidden text-xs leading-relaxed text-papier-600 sm:block">
                  {intent.description}
                </span>

                {/* L'appel à l'action, et non une flèche nue.
                    
                    La carte se terminait sur un rond fléché : il disait qu'on
                    pouvait cliquer, jamais ce qu'on obtiendrait en cliquant.
                    La phrase le dit — « Demandez votre devis de location dès
                    maintenant » — et c'est elle qui décide du parcours choisi.
                    
                    Elle est posée en bas par `mt-auto` : les huit phrases n'ont
                    pas la même longueur, et sans cela les bandes se seraient
                    décalées d'une carte à l'autre sur une même ligne.
                    
                    Sous `sm` — deux colonnes, 160 px — seule la flèche reste :
                    la phrase y prendrait quatre lignes et chasserait le titre. */}
                <span className="mt-auto flex items-center justify-end gap-2 pt-3 sm:justify-between sm:rounded-lg sm:bg-papier-100 sm:px-2.5 sm:py-2 sm:transition sm:group-hover:bg-btp-50">
                  <span className="hidden text-[11px] font-semibold leading-snug text-acier-800 transition group-hover:text-btp-700 sm:block">
                    {intent.cta}
                  </span>
                  <span
                    aria-hidden
                    className="grid size-8 shrink-0 place-items-center rounded-full bg-btp-500 text-white transition group-hover:bg-btp-600 sm:size-7"
                  >
                    <ArrowRight size={15} />
                  </span>
                </span>
              </span>
            </Link>
          </Reveal>
        ))}
      </div>

      {cover && (
        <Reveal
          delay={0.2}
          /* Épinglé au bas de la fenêtre tant que la page est retenue : c'est
             la sortie qu'on promet au visiteur, elle ne peut pas être la seule
             chose qu'il doive deviner sous le pli. Rendu au flux dès le verrou
             levé — un bouton qui flotte indéfiniment masque le contenu. */
          className={
            locked
              ? 'fixed inset-x-0 bottom-6 z-40 flex flex-col items-center px-4'
              : 'mt-6 text-center'
          }
        >
          <button
            type="button"
            onClick={reveal}
            className={`group inline-flex items-center gap-2.5 rounded-full bg-acier-900 px-7 py-3.5 text-sm font-bold text-white transition hover:bg-btp-500 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-btp-400 focus-visible:ring-offset-2 ${
              locked ? 'shadow-xl ring-1 ring-white/15' : 'shadow-sm'
            }`}
          >
            Découvrir VOLTA
            <ChevronDown
              size={17}
              aria-hidden
              className={locked ? 'animate-bounce' : 'transition group-hover:translate-y-0.5'}
            />
          </button>

          {/* Dit une fois, sous le bouton : un visiteur retenu sans savoir
              pourquoi croit à une page cassée, et le clavier doit annoncer sa
              propre sortie. */}
          {locked && (
            <p className="mt-3 rounded-full bg-white/90 px-4 py-1.5 text-xs text-papier-700 shadow-sm backdrop-blur">
              Choisissez un parcours ci-dessus, ou continuez vers le reste du site.
            </p>
          )}
        </Reveal>
      )}
    </Section>
  )
}
