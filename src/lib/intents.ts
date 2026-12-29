/**
 * Les intentions.
 *
 * La plateforme demandait à l'arrivant de se désigner : client, fournisseur,
 * technicien. C'est lui faire porter une organisation qui n'est pas la sienne —
 * un chef de chantier qui cherche une pelle pour lundi ne se pense pas comme
 * « client », et l'entreprise qui loue son matériel le matin en cherche l'après-
 * midi. La question posée est donc devenue : que voulez-vous faire ?
 *
 * Chaque intention porte le formulaire qu'elle ouvre et la nature de demande
 * qu'elle produit. Le rôle, lui, reste interne : il gouverne les permissions
 * (§30), jamais l'entrée.
 *
 * Une seule liste, tenue ici : l'accueil, le menu et les pages d'atterrissage
 * la lisent tous. Trois formulations divergentes du même parcours donneraient
 * trois promesses différentes pour un même traitement.
 */
import {
  Boxes,
  Building2,
  ClipboardList,
  HardHat,
  Package,
  Truck,
  TrendingUp,
  Wrench,
  Settings,
  GraduationCap,
  type LucideIcon,
} from 'lucide-react'
import type { Audience, IntentId, RequestKind } from '../types/domain'

export interface Intent {
  id: IntentId
  /** Formulé à la première personne : c'est l'utilisateur qui parle. */
  title: string
  /** Ce que VOLTA fait de la demande — la promesse, pas la mécanique. */
  description: string
  /**
   * La phrase d'appel, en bas de la carte.
   *
   * C'était un libellé de bouton — « Voir les engins », « Demander une piece ».
   * Un verbe seul dit où l'on clique, pas ce qu'on obtient : le visiteur lisait
   * huit fois « demander » sans savoir ce qui lui reviendrait. La phrase dit
   * l'acte et sa suite — « Indiquez votre besoin et recevez votre proposition
   * de pièces » — pour que le parcours soit choisi, pas essayé.
   */
  cta: string
  to: string
  icon: LucideIcon
  /**
   * La photo de tête de la carte.
   *
   * Les huit parcours se présentaient en cartes de texte, distinguées par
   * un seul pictogramme : il fallait lire les huit titres pour trouver le
   * sien. Une photo se reconnaît avant d'être lue — un chef de chantier
   * repère sa pelle sans avoir à déchiffrer « Je veux louer un engin ».
   *
   * Elle montre le métier du parcours, jamais un engin pris au hasard :
   * une chargeuse sous « rejoindre l'équipe technique » tromperait.
   */
  image: string
  /**
   * Le cadrage d'une photo qui porte déjà sa marque.
   *
   * Les photos du catalogue sont filigranées au centre, et la carte pose son
   * badge en bas à droite. Un visuel livré avec son propre bandeau VOLTA se
   * comporte autrement : le recadrage `object-cover` le coupe à mi-hauteur sur
   * un téléphone, et le badge de la carte vient s'y superposer. On voyait deux
   * marques empilées, dont une tronquée.
   *
   * `image` place la photo pour que le bandeau soit entier ou absent, jamais
   * coupé. `badge` retire le badge de la carte là où le bandeau est visible.
   * Les deux vont ensemble : ils dépendent de la même ligne de l'image.
   */
  frame?: { image: string; badge: string }
  audience: Audience
  kind: RequestKind
}

export const INTENTS: Intent[] = [
  // ---------------------------------------------------------------- Maquette
  // Quatre parcours ajoutes d'apres la maquette d'accueil.
  //
  // Chacun rejoint une route qui existe deja et qui lui correspond : la
  // maintenance et la flotte ont leur formulaire, les pieces se cherchent
  // sur Volta Market, la formation est traitee par l'equipe technique.
  // Leur inventer une route neuve aurait donne quatre pages a batir et,
  // en attendant, quatre cartes tombant sur l'ecran d'erreur.
  //
  // `kind` reprend une nature que le serveur traite deja : c'est une chaine
  // libre, mais en inventer une nouvelle rendrait la demande invisible aux
  // filtres de l'espace DG.
  {
    id: 'MAINTAIN_EQUIPMENT',
    title: 'Faire la maintenance de mon engin',
    description:
      'Entretien courant, panne ou révision : un technicien intervient sur votre machine.',
    cta: 'Ne perdez plus de temps : demandez une intervention de maintenance.',
    // Menait au formulaire de recherche de technicien, qui ne demandait
    // jamais de quelle machine il s'agissait.
    to: '/demande/maintenance',
    icon: Wrench,
    image: '/engins/technicien-maintenance.jpeg',
    audience: 'CLIENT',
    kind: 'TECHNICIAN',
  },
  {
    id: 'FLEET_NEED',
    title: 'Besoin d’une flotte pour votre projet ?',
    description:
      'Listez les engins nécessaires à votre projet : nous vous proposons une solution.',
    cta: 'Décrivez vos besoins : VOLTA vous propose une solution adaptée.',
    to: '/demande/flotte',
    icon: Truck,
    image: '/engins/camion-kamaz.jpeg',
    audience: 'CLIENT',
    kind: 'RENTAL',
  },
  {
    id: 'BUY_PARTS',
    title: 'Acheter des pièces de rechange',
    description:
      'Indiquez la pièce et la machine concernées : VOLTA la recherche et vous répond.',
    cta: 'Indiquez votre besoin et recevez votre proposition de pièces.',
    // Menait au catalogue des machines à vendre : on cherchait un joint de
    // vérin, on tombait sur des pelles de vingt tonnes. Le formulaire promis
    // par la carte existe désormais.
    to: '/demande/pieces',
    icon: Settings,
    image: '/engins/pieces-rechange.jpeg',
    audience: 'CLIENT',
    kind: 'PURCHASE',
  },
  {
    id: 'TRAIN_TEAM',
    title: 'Je veux former mon équipe',
    description:
      'Conduite d’engins, sécurité, maintenance : des formations pratiques et certifiantes.',
    cta: 'Envoyez-nous votre planning : nous préparons votre programme de formation.',
    // Menait au dépôt de CV : un chef d'entreprise qui voulait faire
    // certifier six conducteurs arrivait sur une candidature individuelle.
    to: '/demande/formation',
    icon: GraduationCap,
    image: '/engins/formation-equipe.jpeg',
    audience: 'CLIENT',
    kind: 'SUPPORT',
  },
  // Louer et acheter mènent au catalogue, pas à un formulaire : celui qui
  // cherche un engin veut d'abord voir ce qui existe. La demande vient
  // ensuite, depuis la fiche de l'engin choisi. Le formulaire libre
  // (/demande/location) reste servi pour qui n'a rien trouvé, mais n'est plus
  // la porte d'entrée.
  {
    id: 'RENT_EQUIPMENT',
    title: 'Je veux louer un engin',
    description: 'Parcourez les engins inspectés, disponibles à la location.',
    cta: 'Demandez votre devis de location dès maintenant.',
    to: '/catalogue',
    icon: Truck,
    image: '/engins/pelle-cat-6015b.jpeg',
    audience: 'CLIENT',
    kind: 'RENTAL',
  },
  {
    id: 'BUY_EQUIPMENT',
    title: 'Avez-vous des engins à mettre en location ?',
    description: 'Créez votre espace fournisseur : VOLTA inspecte votre engin avant sa mise en location.',
    cta: 'Soumettez votre engin à VOLTA pour inspection et mise en location.',
    to: '/proposer-un-engin',
    icon: Truck,
    image: '/engins/parc-chargeuses.jpeg',
    audience: 'OWNER',
    kind: 'EQUIPMENT_OFFER',
  },
  {
    id: 'FIND_TECHNICIAN',
    title: 'Besoin de techniciens ou d’opérateurs qualifiés ?',
    description:
      'Des profils vérifiés, testés et sélectionnés par l’équipe VOLTA.',
    cta: 'Décrivez votre besoin : nous vous proposons le profil adapté.',
    to: '/demande/technicien',
    icon: Wrench,
    // Partageait la photo de la carte maintenance : deux portes différentes
    // montraient la même machine. Celle-ci montre des gens, ceux qu'on vient
    // chercher. Le bandeau VOLTA est dans le visuel livré, pas ajouté par
    // outils/filigrane.py, d'où son absence de sources-images/.
    image: '/engins/techniciens-operateurs.jpeg?v=27',
    // Le bandeau occupe les lignes 666 à 810 de l'image (sur 853), les visages
    // les lignes 230 à 400. Mesuré de 320 à 1920 px :
    //  - sous 460 px, la vignette fait 1,4 à 2,1 fois sa hauteur et montre
    //    presque toute l'image. Calée en bas, le bandeau y est entier et tient
    //    lieu de badge ;
    //  - de 460 à 1023 px, calée à 25 % du haut, le bandeau sort du cadre et
    //    les visages restent ;
    //  - de 1024 à 1279 px, les cartes passent à quatre par ligne et
    //    redeviennent étroites : seul le haut garde le bandeau hors cadre ;
    //  - à partir de 1280 px, la vignette s'élargit assez pour redescendre à
    //    45 % et montrer la tablette, qui est le geste de la photo.
    frame: {
      image: 'object-bottom min-[460px]:object-[center_25%] lg:object-top xl:object-[center_45%]',
      badge: 'hidden min-[460px]:flex',
    },
    audience: 'CLIENT',
    kind: 'TECHNICIAN',
  },
  {
    id: 'OFFER_EQUIPMENT',
    // « Louer mon engin » se lit dans les deux sens : le propriétaire croyait
    // qu'il allait en louer un. « Mettre en location » ne laisse aucun doute.
    title: 'Je veux mettre mon engin en location',
    description:
      'Présentez votre équipement et laissez VOLTA identifier les opportunités correspondant à votre matériel.',
    cta: 'Mettre mon engin en location',
    to: '/proposer-un-engin',
    icon: Package,
    image: '/engins/pelle-komatsu.jpeg',
    audience: 'OWNER',
    kind: 'EQUIPMENT_OFFER',
  },
  {
    id: 'LIST_CATALOG',
    title: 'Je veux présenter mes équipements',
    description: 'Référencez vos équipements, produits et solutions sur VOLTA.',
    cta: 'Présenter mon catalogue',
    to: '/catalogue-entreprise',
    icon: Boxes,
    image: '/engins/camion-kamaz.jpeg',
    audience: 'OWNER',
    kind: 'EQUIPMENT_OFFER',
  },
  {
    id: 'BUILD_BASE_LIFE',
    title: 'J’ai un projet de construction',
    description:
      'Études, engins, équipe, logistique et conseils pour réussir votre projet de construction.',
    cta: 'Confiez-nous votre projet de construction.',
    to: '/demande/base-vie',
    icon: Building2,
    image: '/engins/agence-volta.jpeg',
    audience: 'CLIENT',
    kind: 'CONSTRUCTION',
  },
  {
    id: 'GROW_SALES',
    title: 'Je veux développer mes ventes',
    description:
      'VOLTA vous accompagne dans la structuration et la présentation de votre offre.',
    cta: 'Développer mes ventes',
    to: '/accompagnement',
    icon: TrendingUp,
    image: '/engins/partenaires-poignee-main.jpeg',
    audience: 'COMPANY',
    kind: 'SUPPORT',
  },
  {
    id: 'JOIN_TECHNICAL_TEAM',
    title: 'Je veux rejoindre l’équipe technique',
    description: 'Déposez votre CV et rejoignez notre processus de sélection.',
    cta: 'Rejoindre l’équipe',
    to: '/recrutement',
    icon: HardHat,
    image: '/engins/formation-equipe.jpeg',
    audience: 'TECHNICIAN',
    kind: 'SUPPORT',
  },
]

/**
 * Regroupement des intentions.
 *
 * Les libellés décrivent une situation, jamais une qualité : « vous avez du
 * matériel » et non « vous êtes fournisseur ». La même entreprise se reconnaît
 * dans deux groupes le même jour, ce qu'un intitulé de rôle lui interdirait.
 */
export const AUDIENCE_LABELS: Record<Audience, string> = {
  CLIENT: 'Vous avez un besoin',
  OWNER: 'Vous avez du matériel',
  COMPANY: 'Vous développez votre activité',
  TECHNICIAN: 'Vous cherchez des missions',
}

/** Ordre d'apparition des groupes sur les écrans qui les présentent tous. */
export const AUDIENCE_ORDER: Audience[] = ['CLIENT', 'OWNER', 'COMPANY', 'TECHNICIAN']

export function intentsFor(audience: Audience): Intent[] {
  return INTENTS.filter((intent) => intent.audience === audience)
}

export function intentById(id: IntentId): Intent | undefined {
  return INTENTS.find((intent) => intent.id === id)
}

/** Icône neutre pour un écran qui affiche une demande sans intention connue. */
export const FALLBACK_INTENT_ICON = ClipboardList

/**
 * Les huit cartes de l'accueil, dans l'ordre de la maquette.
 *
 * La grille affichait tous les parcours classes par public. Il y en a
 * desormais douze : les quatre derniers — proposer son parc, referencer son
 * catalogue, developper ses ventes, rejoindre l'equipe — s'adressent aux
 * partenaires et vivent sur « Collaborons », pas sur la premiere page.
 *
 * Une liste explicite plutot qu'un filtre : l'ordre vient de la maquette et
 * ne se deduit d'aucun champ.
 */
export const PARCOURS_ACCUEIL: IntentId[] = [
  // Ordre demandé le 14/12/2026 : flotte, projet de construction, louer,
  // mettre en location ; technicien et formation ferment la grille.
  'FLEET_NEED',
  'BUILD_BASE_LIFE',
  'RENT_EQUIPMENT',
  'BUY_EQUIPMENT',
  'BUY_PARTS',
  'MAINTAIN_EQUIPMENT',
  'FIND_TECHNICIAN',
  'TRAIN_TEAM',
]
