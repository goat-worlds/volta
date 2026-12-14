/**
 * Les parcours.
 *
 * Huit intentions, huit formulaires — mais une seule mécanique. Chaque parcours
 * est une suite d'étapes et de champs déclarés ici ; le composant qui les rend
 * ne connaît aucun d'eux en particulier. Écrire huit pages de saisie aurait
 * donné huit validations, huit fils d'étapes et huit écrans de confirmation à
 * maintenir en accord, pour des questions qui ne diffèrent que par leur objet.
 *
 * L'étape des coordonnées est ajoutée automatiquement en fin de parcours : elle
 * est identique partout, et la répéter dans chaque définition finirait par la
 * faire diverger d'un formulaire à l'autre.
 */
import type { FieldOption } from '../components/requests/fields'
import type { IntentId, RequestKind } from '../types/domain'

export type FieldKind =
  | 'text'
  | 'textarea'
  | 'select'
  | 'date'
  | 'number'
  | 'tel'
  | 'email'
  | 'checkbox'
  | 'tags'
  | 'file'

export interface FieldDef {
  name: string
  label: string
  kind: FieldKind
  required?: boolean
  help?: string
  placeholder?: string
  options?: FieldOption[]
  /** Occupe les deux colonnes : descriptions, contraintes, listes de pastilles. */
  full?: boolean
  /** Types acceptés par un champ de fichier, au format de l'attribut HTML. */
  accept?: string
  /** Nombre maximal de choix, pour un champ à pastilles. */
  max?: number
  /**
   * Liste puisée dans les données plutôt qu'écrite ici.
   *
   * Une demande de maintenance porte sur une machine qui existe déjà au
   * catalogue : faire retaper sa marque, son modèle et son année revient à
   * demander ce qu'on sait. Le formulaire propose donc le parc, et la demande
   * part avec l'identifiant — l'administration retrouve la fiche, ses
   * caractéristiques et son historique sans rien ressaisir.
   *
   * La liste est résolue au rendu par {@code JourneyForm} : la déclarer ici
   * la figerait au chargement du module, avant que le parc soit connu.
   */
  optionsFrom?: 'equipment'
  /**
   * Champ qui ne se montre que dans certains cas — « Autre » coché, par
   * exemple. Toujours affiché quand la fonction est absente, et un champ
   * masqué ne peut pas bloquer la validation de l'étape.
   */
  showIf?: (values: Record<string, string>) => boolean
}

export interface StepDef {
  title: string
  intro?: string
  fields: FieldDef[]
  /**
   * Ce que l'étape suivante dit de ce qui vient d'être saisi.
   *
   * Un formulaire qui affiche « Étape 2 sur 3 · Votre projet » pourrait servir
   * n'importe qui. Celui qui affiche « Votre pelle hydraulique, à Yopougon »
   * montre qu'il a lu. La fonction renvoie null quand il n'y a rien à
   * reprendre — mieux vaut ne rien dire qu'une phrase à trous.
   */
  echo?: (values: Record<string, string>) => string | null
}

export interface Journey {
  intent: IntentId
  kind: RequestKind
  /** Titre de la page — reprend la formulation de l'intention. */
  title: string
  subtitle: string
  steps: StepDef[]
  /** Objet de la demande tel qu'il apparaîtra dans le centre des demandes. */
  subject: (values: Record<string, string>) => string
  /** Ce que l'écran de confirmation promet — jamais un délai non tenu. */
  promise: string
  /**
   * La demande relue à la première personne, avant l'envoi.
   *
   * Chaque parcours écrit la sienne : une candidature de mécanicien et une
   * demande de pelle ne se racontent pas avec les mêmes mots, et une phrase
   * assemblée mécaniquement à partir des libellés de champs se reconnaîtrait
   * immédiatement. Les lignes vides sont écartées par l'appelant.
   */
  recap: (values: Record<string, string>) => (string | null)[]
}

/** Raccourci de rédaction : « 3 semaines » plutôt que « undefined ». */
const said = (value: string | undefined, fallback = ''): string =>
  (value ?? '').trim() || fallback

/**
 * Une date d'input telle qu'on la dirait au téléphone : « 3 octobre ».
 *
 * Relire sa propre demande sous la forme « 2026-10-03 » donne le sentiment de
 * vérifier une ligne de base de données. La valeur brute est renvoyée telle
 * quelle si elle n'est pas une date — un champ à moitié saisi ne doit pas
 * produire « Invalid Date » en plein récapitulatif.
 */
const frenchDate = (value: string | undefined): string => {
  const raw = (value ?? '').trim()
  if (!raw) return ''
  const parsed = new Date(raw)
  if (Number.isNaN(parsed.getTime())) return raw
  return parsed.toLocaleDateString('fr-FR', { day: 'numeric', month: 'long' })
}

/* ------------------------------------------------------------------ */
/* Vocabulaire partagé                                                 */
/* ------------------------------------------------------------------ */

const opts = (...labels: string[]): FieldOption[] =>
  labels.map((label) => ({ value: label, label }))

const EQUIPMENT_CATEGORIES = opts(
  'Terrassement',
  'Levage',
  'Transport',
  'Compactage',
  'Forage',
  'Énergie',
  'Manutention',
  'Autre',
)

const URGENCY = opts('Immédiate', 'Sous 24 h', 'Sous 48 h', 'Cette semaine', 'Planifiée')

const DOMAINES_FORMATION = opts(
  'Conduite d’engins',
  'Sécurité sur chantier',
  'Maintenance et mécanique',
  'Élingage et levage',
  'Habilitation électrique',
  'Autre',
)

const NIVEAUX_FORMATION = opts(
  'Débutants',
  'Expérimentés, à mettre à niveau',
  'À recertifier',
  'Niveaux mélangés',
)

const FORMATS_FORMATION = opts('Sur site', 'En centre', 'À distance', 'Mixte')

const TYPES_MAINTENANCE = opts(
  'Entretien préventif',
  'Réparation après panne',
  'Diagnostic',
  'Révision complète',
)

const TRADES = opts(
  // Un seul mécanicien.
  //
  // La liste en comptait trois — général, auto, diesel — plus un hydraulicien.
  // Sur un parc d'engins, celui qui ouvre un moteur ouvre aussi le circuit
  // hydraulique : la distinction venait du garage automobile, pas du chantier,
  // et obligeait le candidat à choisir une case qui ne décrit pas son travail.
  'Mécanicien engins',
  'Électricien',
  'Électromécanicien',
  // Les cabines d'engins, les groupes et les bases vie sont climatisés : le
  // frigoriste intervient sur le parc comme les autres métiers.
  'Technicien climatisation',
  'Technicien de maintenance',
  'Opérateurs d’engins',
  'Soudeur',
  // Une liste fermée écarte des métiers réels — tôlier, pneumaticien,
  // grutier… — et force le candidat à se ranger dans une case qui n'est pas
  // la sienne. « Autre » ouvre un champ libre plutôt que de perdre le profil.
  'Autre',
)

const SKILLS = opts(
  'Mécanique',
  'Mécanique diesel',
  'Hydraulique',
  'Électricité',
  'Électromécanique',
  'Climatisation',
  'Diagnostic',
  'Maintenance préventive',
  'Maintenance corrective',
  'Engins lourds',
)

const AVAILABILITY = opts(
  'Immédiatement',
  'À partir d’une date',
  'Sous délai',
  'Indisponible',
)

/**
 * Étape des coordonnées.
 *
 * Elle vient toujours en dernier : demander qui vous êtes avant de savoir ce
 * que vous voulez fait abandonner ceux qui n'étaient venus que se renseigner.
 */
const CONTACT_STEP: StepDef = {
  title: 'Vos coordonnées',
  intro: 'Pour que VOLTA puisse revenir vers vous avec une proposition.',
  fields: [
    { name: 'contactName', label: 'Nom et prénom', kind: 'text', required: true },
    { name: 'contactCompany', label: 'Entreprise', kind: 'text' },
    {
      name: 'contactPhone',
      label: 'Téléphone',
      kind: 'tel',
      required: true,
      // Pas d'exemple chiffré : un numéro écrit en exemple finit par être
      // composé, et le seul que le site affiche est celui de VOLTA.
      placeholder: 'Votre numéro, 10 chiffres',
    },
    { name: 'contactEmail', label: 'Email', kind: 'email', required: true },
    { name: 'contactCity', label: 'Localisation', kind: 'text', required: true },
  ],
}

/* ------------------------------------------------------------------ */
/* Parcours                                                            */
/* ------------------------------------------------------------------ */

const RENT: Journey = {
  intent: 'RENT_EQUIPMENT',
  kind: 'RENTAL',
  title: 'Je veux louer un engin',
  subtitle:
    'Décrivez votre besoin. VOLTA identifie l’équipement adapté et vous revient avec une proposition.',
  promise:
    'Notre équipe analyse votre besoin et reviendra vers vous avec une solution adaptée.',
  subject: (v) => `Location — ${v.equipmentType || 'engin'} à ${v.siteLocation || 'préciser'}`,
  recap: (v) => [
    `Je cherche ${said(v.equipmentType, 'un engin').toLowerCase()}${
      Number(v.quantity) > 1 ? ` — ${v.quantity} unités` : ''
    }${v.brandModel ? `, de préférence un ${v.brandModel}` : ''}.`,
    v.siteLocation
      ? `Le chantier est à ${v.siteLocation}${v.siteType ? `, en ${v.siteType.toLowerCase()}` : ''}.`
      : null,
    v.startDate
      ? `J’en ai besoin à partir du ${frenchDate(v.startDate)}${v.duration ? `, pour ${v.duration}` : ''}.`
      : null,
    // L'opérateur n'est plus mentionné : toutes les locations VOLTA se font
    // avec, il n'y a donc rien à demander ni à répéter au client.
    v.needsTransport === 'oui' ? 'Il me faut aussi le transport jusqu’au chantier.' : null,
    v.constraints ? `À savoir : ${v.constraints}` : null,
  ],
  steps: [
    {
      title: 'Votre besoin',
      intro: 'Ce que vous cherchez, pour combien de temps et où.',
      fields: [
        {
          name: 'equipmentType',
          label: 'Type d’engin',
          kind: 'text',
          required: true,
          placeholder: 'Pelle hydraulique, camion benne…',
        },
        {
          name: 'category',
          label: 'Catégorie',
          kind: 'select',
          options: EQUIPMENT_CATEGORIES,
          required: true,
        },
        {
          name: 'brandModel',
          label: 'Marque / modèle',
          kind: 'text',
          help: 'Si vous avez une préférence.',
        },
        { name: 'quantity', label: 'Quantité', kind: 'number', required: true },
        {
          name: 'duration',
          label: 'Durée',
          kind: 'text',
          required: true,
          placeholder: '3 semaines',
        },
        { name: 'startDate', label: 'Date de début', kind: 'date', required: true },
        { name: 'endDate', label: 'Date de fin', kind: 'date' },
        {
          name: 'siteLocation',
          label: 'Localisation du chantier',
          kind: 'text',
          required: true,
          full: true,
        },
      ],
    },
    {
      title: 'Votre projet',
      intro: 'Le contexte nous évite de vous proposer un engin inadapté au terrain.',
      echo: (v) =>
        v.equipmentType
          ? `${v.equipmentType}${Number(v.quantity) > 1 ? ` ×${v.quantity}` : ''}${
              v.siteLocation ? ` · ${v.siteLocation}` : ''
            }${v.startDate ? ` · dès le ${frenchDate(v.startDate)}` : ''}`
          : null,
      fields: [
        {
          name: 'siteType',
          label: 'Type de chantier',
          kind: 'text',
          required: true,
          placeholder: 'Voirie, bâtiment, carrière…',
        },
        { name: 'intendedUse', label: 'Utilisation prévue', kind: 'text' },
        {
          name: 'description',
          label: 'Description du besoin',
          kind: 'textarea',
          required: true,
          full: true,
        },
        {
          name: 'constraints',
          label: 'Contraintes',
          kind: 'textarea',
          full: true,
          help: 'Accès, horaires, sol, hauteur disponible…',
        },
        {
          name: 'needsTransport',
          label: 'J’ai besoin du transport ou de la livraison',
          kind: 'checkbox',
        },
      ],
    },
    CONTACT_STEP,
  ],
}

const BUY: Journey = {
  intent: 'BUY_EQUIPMENT',
  kind: 'PURCHASE',
  title: 'Je veux acheter un engin',
  subtitle:
    'Votre demande est adressée à VOLTA, qui vérifie la disponibilité et prépare votre offre.',
  promise:
    'VOLTA vérifie la disponibilité et l’état de l’équipement, puis vous adresse une offre.',
  subject: (v) => `Achat — ${v.equipmentType || 'équipement'} × ${v.quantity || '1'}`,
  recap: (v) => [
    `Je veux acheter ${said(v.equipmentType, 'un équipement').toLowerCase()}${
      Number(v.quantity) > 1 ? ` — ${v.quantity} unités` : ''
    }${v.brandModel ? `, de préférence un ${v.brandModel}` : ''}.`,
    v.condition ? `Je le cherche en ${v.condition.toLowerCase()}.` : null,
    v.budget ? `Mon budget indicatif tourne autour de ${v.budget}.` : null,
    v.deadline ? `Mon délai : ${v.deadline.toLowerCase()}.` : null,
    v.details ? `Précision : ${v.details}` : null,
  ],
  steps: [
    {
      title: 'L’équipement recherché',
      fields: [
        { name: 'equipmentType', label: 'Équipement', kind: 'text', required: true },
        {
          name: 'category',
          label: 'Catégorie',
          kind: 'select',
          options: EQUIPMENT_CATEGORIES,
          required: true,
        },
        { name: 'brandModel', label: 'Marque / modèle', kind: 'text' },
        { name: 'quantity', label: 'Quantité', kind: 'number', required: true },
        {
          name: 'condition',
          label: 'État souhaité',
          kind: 'select',
          options: opts('Neuf', 'Occasion', 'Indifférent'),
        },
        {
          name: 'budget',
          label: 'Budget indicatif',
          kind: 'text',
          help: 'Facultatif — il oriente la recherche, il n’engage pas.',
        },
        { name: 'deadline', label: 'Délai souhaité', kind: 'select', options: URGENCY },
        {
          name: 'details',
          label: 'Informations complémentaires',
          kind: 'textarea',
          full: true,
        },
      ],
    },
    CONTACT_STEP,
  ],
}

/*
 * Les pièces de rechange.
 *
 * La carte promettait « indiquez la pièce et la machine concernée, VOLTA la
 * recherche et vous répond », et menait au catalogue des machines à vendre :
 * on cherchait un joint de vérin, on tombait sur des pelles de vingt tonnes.
 * Le formulaire n'avait jamais été écrit, et le lien vers le Market tenait
 * lieu de pis-aller.
 *
 * Ce que demande une pièce et que ne demande pas une machine : la machine
 * d'abord. Une référence de filtre ne veut rien dire seule — c'est le couple
 * marque-modèle-année qui dit lequel convient. Un fournisseur à qui l'on
 * transmet « filtre hydraulique » sans la machine répond par une question, et
 * la demande perd deux jours.
 */
const PIECES: Journey = {
  intent: 'BUY_PARTS',
  kind: 'PURCHASE',
  title: 'Acheter des pièces de rechange',
  subtitle:
    'Indiquez la pièce et la machine concernée. VOLTA la recherche et vous répond.',
  promise:
    'VOLTA interroge ses fournisseurs, vérifie la compatibilité avec votre machine, puis vous adresse une proposition chiffrée.',
  subject: (v) => `Pièces — ${v.partName || 'pièce'}${v.machineModel ? ` pour ${v.machineModel}` : ''}`,
  recap: (v) => [
    `Je cherche ${said(v.partName, 'une pièce').toLowerCase()}${
      Number(v.quantity) > 1 ? ` — ${v.quantity} unités` : ''
    }${v.partReference ? `, référence ${v.partReference}` : ''}.`,
    v.machineModel
      ? `Pour ${v.machineModel}${v.machineYear ? ` (${v.machineYear})` : ''}.`
      : null,
    v.serialNumber ? `Numéro de série ou de châssis : ${v.serialNumber}.` : null,
    v.condition ? `Je l'accepte en ${v.condition.toLowerCase()}.` : null,
    v.deadline ? `Mon délai : ${v.deadline.toLowerCase()}.` : null,
    v.details ? `Précision : ${v.details}` : null,
    v.partPhoto ? 'Une photo de la pièce est jointe.' : null,
  ],
  steps: [
    {
      title: 'La machine concernée',
      /* Avant la pièce : sans la machine, aucune référence ne se vérifie. */
      fields: [
        {
          name: 'machineModel',
          label: 'Marque et modèle de la machine',
          kind: 'text',
          required: true,
          help: 'Par exemple : Komatsu PC210LC-8.',
        },
        {
          name: 'category',
          label: 'Catégorie',
          kind: 'select',
          options: EQUIPMENT_CATEGORIES,
          required: true,
        },
        { name: 'machineYear', label: 'Année', kind: 'text' },
        {
          name: 'serialNumber',
          label: 'Numéro de série ou de châssis',
          kind: 'text',
          help: 'Facultatif, mais c’est lui qui lève les doutes sur les séries proches.',
        },
      ],
    },
    {
      title: 'La pièce recherchée',
      fields: [
        { name: 'partName', label: 'Pièce', kind: 'text', required: true },
        {
          name: 'partReference',
          label: 'Référence constructeur',
          kind: 'text',
          help: 'Si vous l’avez relevée sur l’ancienne pièce ou au catalogue.',
        },
        { name: 'quantity', label: 'Quantité', kind: 'number', required: true },
        {
          name: 'condition',
          label: 'État accepté',
          kind: 'select',
          options: opts('Neuve d’origine', 'Adaptable', 'Occasion', 'Indifférent'),
        },
        { name: 'deadline', label: 'Délai souhaité', kind: 'select', options: URGENCY },
        {
          name: 'details',
          label: 'Informations complémentaires',
          kind: 'textarea',
          full: true,
          help: 'Dites-nous ce qui a lâché, ou ce que vous cherchez à remplacer.',
        },
        /*
         * Le champ que la phrase précédente promettait.
         *
         * L'aide disait « une photo de la pièce usée vaut souvent mieux qu'une
         * description » — sans qu'aucun champ ne permette d'en joindre une. On
         * invitait donc à faire quelque chose d'impossible, et la pièce partait
         * décrite avec des mots là où une image aurait tranché.
         *
         * C'est le cas qui compte ici : une pièce absente du catalogue, dont le
         * client n'a ni la référence ni le nom exact. Il a l'objet dans la main.
         * Qu'il le photographie.
         */
        {
          name: 'partPhoto',
          label: 'Photo de la pièce (facultatif)',
          kind: 'file',
          full: true,
          accept: 'image/*,.pdf',
          help: 'Une photo de l’ancienne pièce, de son étiquette ou de son emplacement. C’est souvent ce qui permet de l’identifier sans référence.',
        },
      ],
    },
    CONTACT_STEP,
  ],
}

const TECHNICIAN: Journey = {
  intent: 'FIND_TECHNICIAN',
  kind: 'TECHNICIAN',
  title: 'Besoin de techniciens ou d’opérateurs qualifiés ?',
  subtitle:
    'Nos profils sont vérifiés, testés et sélectionnés par VOLTA avant de vous être proposés.',
  promise:
    'VOLTA recherche dans son vivier le profil correspondant et vous adresse une proposition.',
  subject: (v) => `Technicien ${v.trade || ''} — ${v.city || 'à préciser'}`.trim(),
  recap: (v) => [
    `Je cherche un ${said(v.trade, 'technicien').toLowerCase()}${
      v.specialty ? ` spécialisé en ${v.specialty.toLowerCase()}` : ''
    }.`,
    v.city ? `L’intervention est à ${v.city}.` : null,
    v.startDate
      ? `Je le voudrais pour le ${frenchDate(v.startDate)}${
          v.urgency ? ` — urgence : ${v.urgency.toLowerCase()}` : ''
        }${v.duration ? `, sur ${v.duration}` : ''}.`
      : null,
    v.description ? `Ce qu’il y a à faire : ${v.description}` : null,
  ],
  steps: [
    {
      title: 'Le profil recherché',
      fields: [
        { name: 'trade', label: 'Métier', kind: 'select', options: TRADES, required: true },
        { name: 'specialty', label: 'Spécialité', kind: 'text' },
        { name: 'city', label: 'Lieu d’intervention', kind: 'text', required: true },
        { name: 'startDate', label: 'Date souhaitée', kind: 'date', required: true },
        { name: 'urgency', label: 'Urgence', kind: 'select', options: URGENCY, required: true },
        { name: 'duration', label: 'Durée de la mission', kind: 'text' },
        {
          name: 'description',
          label: 'Description du besoin',
          kind: 'textarea',
          required: true,
          full: true,
          help: 'Panne constatée, équipement concerné, conditions d’accès.',
        },
      ],
    },
    CONTACT_STEP,
  ],
}

const OFFER_EQUIPMENT: Journey = {
  intent: 'OFFER_EQUIPMENT',
  kind: 'EQUIPMENT_OFFER',
  title: 'Je veux mettre mon engin en location',
  subtitle:
    'Présentez votre équipement. VOLTA le vérifie, puis identifie les opportunités qui lui correspondent.',
  promise:
    'Votre fiche est étudiée par VOLTA. Une vérification sera planifiée avant toute publication.',
  subject: (v) => `Engin proposé — ${v.brand || ''} ${v.model || ''}`.trim(),
  recap: (v) => [
    `Je propose à la location ${said(v.equipmentType, 'mon engin').toLowerCase()}${
      v.brand || v.model ? ` — ${said(v.brand)} ${said(v.model)}`.trimEnd() : ''
    }${v.year ? `, de ${v.year}` : ''}.`,
    v.condition
      ? `Je le déclare en ${v.condition.toLowerCase()} état${
          v.hours ? `, avec ${Number(v.hours).toLocaleString('fr-FR')} heures au compteur` : ''
        }.`
      : null,
    v.city ? `Il est basé à ${v.city}${v.zone ? ` et je peux couvrir ${v.zone}` : ''}.` : null,
    v.availability ? `Disponibilité : ${v.availability.toLowerCase()}.` : null,
    v.dailyRate ? `Mon tarif indicatif : ${v.dailyRate}.` : null,
    v.transport === 'oui' ? 'Je peux assurer le transport.' : null,
  ],
  steps: [
    {
      title: 'Identification',
      fields: [
        { name: 'equipmentType', label: 'Type d’engin', kind: 'text', required: true },
        {
          name: 'category',
          label: 'Catégorie',
          kind: 'select',
          options: EQUIPMENT_CATEGORIES,
          required: true,
        },
        { name: 'brand', label: 'Marque', kind: 'text', required: true },
        { name: 'model', label: 'Modèle', kind: 'text', required: true },
        { name: 'year', label: 'Année', kind: 'number' },
        { name: 'serial', label: 'Numéro de série / référence interne', kind: 'text' },
      ],
    },
    {
      title: 'État et disponibilité',
      intro:
        'Ces informations sont enregistrées comme déclarées. Elles seront confrontées à une vérification avant publication.',
      echo: (v) =>
        v.brand || v.model
          ? `${said(v.brand)} ${said(v.model)}${v.year ? ` · ${v.year}` : ''}`.trim()
          : null,
      fields: [
        {
          name: 'condition',
          label: 'État général',
          kind: 'select',
          options: opts('Excellent', 'Bon', 'Correct', 'À réviser'),
          required: true,
        },
        { name: 'hours', label: 'Heures d’utilisation', kind: 'number' },
        { name: 'maintenance', label: 'Entretien', kind: 'text' },
        {
          name: 'lastWork',
          label: 'Dernières interventions',
          kind: 'textarea',
          full: true,
        },
        {
          name: 'availability',
          label: 'Disponibilité',
          kind: 'select',
          options: AVAILABILITY,
          required: true,
        },
        { name: 'availableFrom', label: 'Disponible à partir du', kind: 'date' },
        { name: 'city', label: 'Ville', kind: 'text', required: true },
        { name: 'zone', label: 'Zone', kind: 'text' },
      ],
    },
    {
      title: 'Conditions commerciales',
      echo: (v) =>
        v.city ? `Basé à ${v.city}${v.availability ? ` · ${v.availability.toLowerCase()}` : ''}` : null,
      fields: [
        {
          name: 'dailyRate',
          label: 'Tarif indicatif',
          kind: 'text',
          help: 'Indicatif : il ne sera pas publié comme un prix ferme.',
        },
        { name: 'minDuration', label: 'Durée minimale', kind: 'text' },
        { name: 'terms', label: 'Conditions', kind: 'textarea', full: true },
        { name: 'transport', label: 'Le transport peut être assuré', kind: 'checkbox' },
        {
          name: 'documents',
          label: 'Documents disponibles',
          kind: 'tags',
          full: true,
          options: opts(
            'Titre de propriété',
            'Mise à disposition',
            'Carte grise',
            'Assurance',
            'Documents techniques',
            'Documents douaniers',
          ),
        },
      ],
    },
    CONTACT_STEP,
  ],
}

const LIST_CATALOG: Journey = {
  intent: 'LIST_CATALOG',
  kind: 'EQUIPMENT_OFFER',
  title: 'Je veux présenter mes équipements',
  subtitle: 'Référencez vos équipements, produits et solutions sur Volta.',
  promise:
    'VOLTA étudie votre catalogue et vous accompagne dans sa structuration avant publication.',
  subject: (v) => `Catalogue — ${v.legalName || 'entreprise'}`,
  recap: (v) => [
    `${said(v.legalName, 'Mon entreprise')} veut référencer son catalogue sur VOLTA.`,
    v.sector
      ? `Nous travaillons dans ${v.sector.toLowerCase()}${v.city ? `, depuis ${v.city}` : ''}.`
      : null,
    v.catalogSize ? `Nous avons environ ${v.catalogSize} équipements ou produits à présenter.` : null,
    v.families ? `Familles concernées : ${v.families.split(';').join(', ')}.` : null,
    v.coverage ? `Nous intervenons sur ${v.coverage}.` : null,
  ],
  steps: [
    {
      title: 'Votre entreprise',
      fields: [
        { name: 'legalName', label: 'Raison sociale', kind: 'text', required: true },
        { name: 'sector', label: 'Secteur', kind: 'text', required: true },
        { name: 'city', label: 'Localisation', kind: 'text', required: true },
        {
          name: 'coverage',
          label: 'Zones d’intervention',
          kind: 'text',
          help: 'Séparées par des virgules.',
        },
        { name: 'description', label: 'Description', kind: 'textarea', full: true },
      ],
    },
    {
      title: 'Votre catalogue',
      echo: (v) => (v.legalName ? `${v.legalName}${v.sector ? ` · ${v.sector}` : ''}` : null),
      fields: [
        {
          name: 'catalogSize',
          label: 'Nombre d’équipements ou de produits',
          kind: 'number',
          required: true,
        },
        {
          name: 'families',
          label: 'Familles de produits',
          kind: 'tags',
          full: true,
          options: EQUIPMENT_CATEGORIES,
        },
        { name: 'services', label: 'Services associés', kind: 'textarea', full: true },
        {
          name: 'catalogUrl',
          label: 'Catalogue en ligne',
          kind: 'text',
          help: 'Lien vers un catalogue existant, s’il y en a un.',
        },
      ],
    },
    CONTACT_STEP,
  ],
}

const GOLD: Journey = {
  intent: 'BECOME_GOLD',
  kind: 'GOLD',
  title: 'Je veux devenir GOLD',
  subtitle:
    'Valorisez votre entreprise, améliorez votre référencement et augmentez votre visibilité auprès des opportunités correspondant à vos capacités.',
  promise:
    'Votre candidature entre en analyse documentaire. VOLTA vous transmettra ses recommandations avant l’audit.',
  subject: (v) => `Candidature GOLD — ${v.legalName || 'entreprise'}`,
  recap: (v) => [
    `${said(v.legalName, 'Mon entreprise')} candidate à la qualification GOLD.`,
    v.sector
      ? `Nous sommes dans ${v.sector.toLowerCase()}${v.city ? `, à ${v.city}` : ''}${
          v.staff ? `, à ${v.staff} personnes` : ''
        }.`
      : null,
    v.services ? `Ce que nous savons faire : ${v.services}` : null,
    v.certifications ? `Nos certifications : ${v.certifications}` : null,
    v.coverage ? `Nous couvrons ${v.coverage}.` : null,
  ],
  steps: [
    {
      title: 'Votre entreprise',
      fields: [
        { name: 'legalName', label: 'Raison sociale', kind: 'text', required: true },
        { name: 'sector', label: 'Secteur', kind: 'text', required: true },
        { name: 'city', label: 'Localisation', kind: 'text', required: true },
        { name: 'staff', label: 'Effectif', kind: 'number' },
        { name: 'description', label: 'Description', kind: 'textarea', required: true, full: true },
      ],
    },
    {
      title: 'Capacités et références',
      intro: 'Ce sont ces éléments qui fondent l’évaluation.',
      echo: (v) => (v.legalName ? `Candidature de ${v.legalName}` : null),
      fields: [
        { name: 'services', label: 'Services proposés', kind: 'textarea', required: true, full: true },
        { name: 'certifications', label: 'Certifications', kind: 'textarea', full: true },
        { name: 'clientRefs', label: 'Références clients', kind: 'textarea', full: true },
        {
          name: 'coverage',
          label: 'Zones d’intervention',
          kind: 'text',
          required: true,
          full: true,
        },
      ],
    },
    CONTACT_STEP,
  ],
}

const SUPPORT: Journey = {
  intent: 'GROW_SALES',
  kind: 'SUPPORT',
  title: 'Je veux développer mes ventes',
  subtitle:
    'VOLTA vous accompagne dans la structuration et la présentation de votre offre.',
  promise:
    'Un conseiller VOLTA étudie votre situation et vous propose un plan d’accompagnement.',
  subject: (v) => `Accompagnement — ${v.legalName || 'entreprise'}`,
  recap: (v) => [
    `${said(v.legalName, 'Mon entreprise')} cherche à développer son activité avec VOLTA.`,
    v.sector ? `Nous sommes dans ${v.sector.toLowerCase()}${v.city ? `, à ${v.city}` : ''}.` : null,
    v.goals ? `Ce que nous visons : ${v.goals.split(';').join(', ').toLowerCase()}.` : null,
    v.context ? `Notre situation : ${v.context}` : null,
  ],
  steps: [
    {
      title: 'Votre situation',
      fields: [
        { name: 'legalName', label: 'Raison sociale', kind: 'text', required: true },
        { name: 'sector', label: 'Secteur', kind: 'text', required: true },
        { name: 'city', label: 'Localisation', kind: 'text', required: true },
        {
          name: 'goals',
          label: 'Ce que vous cherchez à obtenir',
          kind: 'tags',
          full: true,
          options: opts(
            'Développer mes ventes',
            'Améliorer mon profil',
            'Structurer mon offre',
            'Trouver de nouvelles opportunités',
            'Présenter mon catalogue',
          ),
        },
        { name: 'context', label: 'Votre contexte', kind: 'textarea', required: true, full: true },
      ],
    },
    CONTACT_STEP,
  ],
}

const JOIN_TEAM: Journey = {
  intent: 'JOIN_TECHNICAL_TEAM',
  kind: 'SUPPORT',
  title: 'Je veux rejoindre l’équipe technique',
  subtitle: 'Mettez vos compétences au service de projets industriels et techniques.',
  promise:
    'Votre candidature est enregistrée. Elle sera étudiée, puis vous serez contacté pour la suite du processus.',
  subject: (v) => `Candidature — ${v.trade || 'technicien'}`,
  recap: (v) => [
    `Je suis ${said(v.trade, 'technicien').toLowerCase()}${
      v.specialty ? `, spécialisé en ${v.specialty.toLowerCase()}` : ''
    }${v.experience ? `, avec ${v.experience} ans de métier` : ''}.`,
    v.skills ? `Je sais faire : ${v.skills.split(';').join(', ').toLowerCase()}.` : null,
    v.certifications ? `Mes permis et habilitations : ${v.certifications}` : null,
    v.availability
      ? `Je suis disponible ${v.availability.toLowerCase()}${
          v.mobility ? ` et je peux intervenir sur ${v.mobility}` : ''
        }.`
      : null,
    v.cv ? 'Mon CV est joint à cette candidature.' : null,
  ],
  steps: [
    {
      title: 'Profil professionnel',
      fields: [
        // Deux métiers au plus, trois compétences au plus : beaucoup de
        // profils de terrain en exercent réellement deux. Qui coche tout ne dit
        // plus rien de lui, et l'équipe qui lit ne sait plus quoi retenir.
        {
          name: 'trade',
          label: 'Métier',
          kind: 'tags',
          options: TRADES,
          required: true,
          max: 3,
          full: true,
        },
        {
          name: 'tradeOther',
          label: 'Précisez votre métier',
          kind: 'text',
          required: true,
          full: true,
          placeholder: 'Tôlier, pneumaticien, grutier…',
          showIf: (v) => (v.trade ?? '').split(';').includes('Autre'),
        },
        { name: 'specialty', label: 'Spécialité', kind: 'text', required: true },
        {
          name: 'experience',
          label: 'Années d’expérience',
          kind: 'number',
          required: true,
        },
        {
          name: 'availability',
          label: 'Disponibilité',
          kind: 'select',
          options: AVAILABILITY,
          required: true,
        },
        {
          name: 'mobility',
          label: 'Mobilité géographique',
          kind: 'text',
          full: true,
          help: 'Villes ou régions où vous pouvez intervenir.',
        },
      ],
    },
    {
      title: 'Compétences et certifications',
      echo: (v) =>
        v.trade
          ? `${v.trade}${v.specialty ? ` · ${v.specialty}` : ''}${
              v.experience ? ` · ${v.experience} ans` : ''
            }`
          : null,
      fields: [
        {
          name: 'skills',
          label: 'Compétences',
          kind: 'tags',
          required: true,
          full: true,
          options: SKILLS,
          max: 3,
        },
        {
          name: 'certifications',
          label: 'Permis, habilitations, certificats',
          kind: 'textarea',
          full: true,
        },
        { name: 'training', label: 'Formations', kind: 'textarea', full: true },
      ],
    },
    {
      title: 'Votre CV',
      echo: (v) => (v.skills ? v.skills.split(';').slice(0, 3).join(' · ') : null),
      intro:
        'Le CV aide VOLTA à situer votre parcours, mais il n’est pas obligatoire : beaucoup de bons profils de terrain n’en ont pas sous la main. Ce que vous avez décrit aux étapes précédentes suffit à être lu.',
      fields: [
        {
          name: 'cv',
          label: 'Curriculum vitæ (facultatif)',
          kind: 'file',
          full: true,
          accept: '.pdf,.doc,.docx',
          help: 'PDF de préférence. Conservé avec votre candidature. Vous pouvez postuler sans.',
        },
        {
          name: 'motivation',
          label: 'Quelques mots sur vous',
          kind: 'textarea',
          full: true,
          placeholder: 'Vos chantiers marquants, les engins que vous connaissez le mieux, ce que vous cherchez.',
        },
      ],
    },
    CONTACT_STEP,
  ],
}

/**
 * Construction de base vie.
 *
 * Un chantier qui dure a besoin d'un endroit où dormir, manger et se réunir.
 * Ce n'est pas une location d'engin : on ne choisit pas un bungalow dans un
 * catalogue, on décrit un site, un effectif et une durée, et Génie Sélect
 * Construction compose l'installation.
 *
 * D'où un parcours à part plutôt qu'une ligne dans la demande de location :
 * les questions n'ont rien en commun avec celles d'une pelle.
 */
const BASE_VIE: Journey = {
  intent: 'BUILD_BASE_LIFE',
  kind: 'CONSTRUCTION',
  title: 'J’ai un projet de construction',
  // Le sous-titre tient en deux temps : ce qu'on construit, puis l'invitation.
  // La coupure est portée par la chaîne et rendue par `whitespace-pre-line` —
  // en un seul bloc, l'invitation se perdait au bout de l'énumération.
  subtitle:
    'Base vie, villa, duplex, bâtiment à usage public (hôpital, école, marché).' +
    "\n" +
    'Confiez-nous votre projet de construction et de rénovation.',
  promise:
    'Génie Sélect Construction étudie votre site et vous propose une installation adaptée.',
  subject: (v) => {
    const type = v.projectType === 'Autre' ? v.projectTypeAutre || 'Autre' : v.projectType
    return `${type || 'Construction'} — ${v.siteLocation || 'site à préciser'}`
  },
  recap: (v) => [
    v.projectType
      ? `Mon projet : ${v.projectType === 'Autre' ? v.projectTypeAutre || 'autre' : v.projectType}.`
      : null,
    v.siteLocation ? `Le chantier se trouve à ${v.siteLocation}.` : null,
    v.headcount ? `Nous serons ${v.headcount} personnes sur place.` : null,
    v.duration ? `L'installation doit tenir ${v.duration}.` : null,
    v.besoins ? `Il nous faut : ${v.besoins.split(';').join(', ')}.` : null,
    v.description ? `À savoir : ${v.description}` : null,
  ],
  steps: [
    {
      title: 'Votre chantier',
      intro: 'Où s’installe la base, pour combien de personnes et combien de temps.',
      fields: [
        {
          name: 'projectType',
          label: 'Type de projet',
          kind: 'select',
          required: true,
          full: true,
          options: opts(
            'Base vie',
            'Villa',
            'Duplex',
            'Bâtiment à usage public (hôpital, école, marché)',
            'Autre',
          ),
        },
        {
          // La liste fermée range les projets connus ; « Autre » ouvre un champ
          // plutôt que de forcer un maître d'ouvrage à ranger son entrepôt ou
          // son atelier dans une case qui n'est pas la sienne — et de nous
          // priver de ce qu'il voulait bâtir.
          name: 'projectTypeAutre',
          label: 'Précisez le type de projet',
          kind: 'text',
          required: true,
          full: true,
          placeholder: 'Entrepôt, atelier, logement de fonction…',
          showIf: (v) => v.projectType === 'Autre',
        },
        {
          name: 'siteLocation',
          label: 'Lieu du chantier',
          kind: 'text',
          required: true,
          full: true,
          placeholder: 'Ville, zone, accès',
        },
        { name: 'headcount', label: 'Effectif à loger ou accueillir', kind: 'number', required: true },
        { name: 'duration', label: 'Durée prévue', kind: 'text', required: true, placeholder: '8 mois' },
        { name: 'startDate', label: 'Installation souhaitée à partir du', kind: 'date' },
        {
          name: 'terrain',
          label: 'État du terrain',
          kind: 'select',
          options: opts('Nu et viabilisé', 'Nu sans réseaux', 'Déjà aménagé', 'À confirmer'),
        },
      ],
    },
    {
      title: 'Ce qu’il vous faut',
      fields: [
        {
          name: 'besoins',
          label: 'Installations attendues',
          kind: 'tags',
          required: true,
          full: true,
          options: opts(
            'Bungalows de vie',
            'Sanitaires et douches',
            'Bureaux',
            'Salle de réunion',
            'Réfectoire',
            'Magasin / stockage',
            'Poste de garde',
            'Groupe électrogène',
            'Adduction d’eau',
          ),
        },
        {
          name: 'description',
          label: 'Précisions sur le projet',
          kind: 'textarea',
          full: true,
          placeholder: 'Contraintes d’accès, raccordements existants, délais imposés…',
        },
      ],
    },
    CONTACT_STEP,
  ],
}

/**
 * Besoin d'une flotte.
 *
 * Le parcours renvoyait vers la demande de location, taillée pour une machine :
 * un chef de projet qui a besoin de six engins y décrivait le premier et
 * ajoutait les autres en commentaire — VOLTA recevait une phrase à relire au
 * lieu d'une liste à chiffrer.
 *
 * Il coche donc ce qu'il lui faut, et dit en une ligne ce que la liste ne
 * contient pas. « Autres » ouvre un champ plutôt que de l'obliger à ranger un
 * matériel dans une famille qui n'est pas la sienne.
 */
const FLEET: Journey = {
  intent: 'FLEET_NEED',
  kind: 'RENTAL',
  title: 'Besoin d’une flotte pour votre projet ?',
  subtitle: 'Listez les engins dont vous avez besoin pour votre projet.',
  promise:
    'VOLTA compose la flotte et vous revient avec une proposition d’ensemble.',
  subject: (v) => `Flotte — ${v.siteLocation || 'chantier à préciser'}`,
  recap: (v) => [
    v.engins ? `Il me faut : ${v.engins.split(';').join(', ')}.` : null,
    v.autresEngins ? `Et aussi : ${v.autresEngins}.` : null,
    v.siteLocation ? `Le chantier se trouve à ${v.siteLocation}.` : null,
    v.duration ? `Pour ${v.duration}.` : null,
  ],
  steps: [
    {
      title: 'Les engins',
      intro: 'Cochez ce dont vous avez besoin. Les quantités se précisent juste après.',
      fields: [
        {
          name: 'engins',
          label: 'Engins nécessaires',
          kind: 'tags',
          required: true,
          full: true,
          options: opts(
            'Pelle hydraulique',
            'Chargeuse',
            'Bulldozer',
            'Niveleuse',
            'Compacteur',
            'Camion benne',
            'Grue',
            'Foreuse',
            'Groupe électrogène',
            'Autres équipements',
          ),
        },
        {
          name: 'autresEngins',
          label: 'Précisez les autres équipements',
          kind: 'text',
          required: true,
          full: true,
          placeholder: 'Compresseur, pompe, nacelle…',
          showIf: (v) => (v.engins ?? '').split(';').includes('Autres équipements'),
        },
        {
          name: 'quantites',
          label: 'Quantités souhaitées',
          kind: 'textarea',
          full: true,
          placeholder: '2 pelles, 3 camions bennes, 1 grue…',
          help: 'Une ligne par engin suffit.',
        },
      ],
    },
    {
      title: 'Votre chantier',
      fields: [
        {
          name: 'siteLocation',
          label: 'Lieu du chantier',
          kind: 'text',
          required: true,
          full: true,
          placeholder: 'Ville, zone, accès',
        },
        { name: 'duration', label: 'Durée du besoin', kind: 'text', required: true, placeholder: '4 mois' },
        { name: 'startDate', label: 'Date de début', kind: 'date' },
        {
          name: 'description',
          label: 'Le projet en quelques mots',
          kind: 'textarea',
          full: true,
          placeholder: 'Nature des travaux, contraintes d’accès, phasage…',
        },
      ],
    },
    CONTACT_STEP,
  ],
}

/**
 * Former son équipe.
 *
 * <h2>Pourquoi ce parcours n'existait pas</h2>
 *
 * La carte « Je veux former mon équipe » menait à la page de recrutement —
 * celle où l'on dépose son CV pour rejoindre l'équipe technique de VOLTA. Un
 * chef d'entreprise qui voulait faire certifier six conducteurs arrivait donc
 * sur un formulaire de candidature individuelle. Il n'y avait aucun chemin
 * entre son besoin et nous.
 *
 * <h2>Ce qu'on demande, et ce qu'on ne demande pas</h2>
 *
 * Le besoin se décrit en six réponses : quoi, combien, où, quand, sous quelle
 * forme, et pourquoi. Aucun nom de participant, aucun CV, aucune pièce : à ce
 * stade on cherche un organisme et un programme, pas à inscrire des gens. Les
 * listes nominatives viendront quand une proposition aura été retenue — les
 * demander maintenant ferait saisir douze lignes pour une formation qui ne se
 * fera peut-être pas.
 */
const FORMATION: Journey = {
  intent: 'TRAIN_TEAM',
  kind: 'SUPPORT',
  title: 'Je veux former mon équipe',
  subtitle:
    'Conduite d’engins, sécurité, maintenance. Décrivez le besoin : nous cherchons l’organisme, ' +
    'le programme et les dates, puis nous vous proposons.',
  promise:
    'Génie Select Academy et nos organismes partenaires étudient votre besoin et vous proposent un programme.',
  steps: [
    {
      title: 'La formation recherchée',
      intro: 'Ce que vos équipes doivent savoir faire à la fin.',
      fields: [
        {
          name: 'domaine',
          label: 'Domaine',
          kind: 'select',
          options: DOMAINES_FORMATION,
          required: true,
        },
        {
          name: 'domaineAutre',
          label: 'Précisez le domaine',
          kind: 'text',
          required: true,
          showIf: (v) => v.domaine === 'Autre',
        },
        {
          name: 'objectif',
          label: 'Objectif de la formation',
          kind: 'textarea',
          required: true,
          full: true,
          placeholder:
            'Ex. : six conducteurs doivent être habilités à la pelle hydraulique avant l’ouverture du chantier.',
        },
        {
          name: 'headcount',
          label: 'Nombre de collaborateurs',
          kind: 'number',
          required: true,
        },
        {
          name: 'niveau',
          label: 'Niveau actuel des participants',
          kind: 'select',
          options: NIVEAUX_FORMATION,
          required: true,
        },
      ],
    },
    {
      title: 'Où et quand',
      intro: 'Le format et la période décident de l’organisme autant que le domaine.',
      fields: [
        {
          name: 'format',
          label: 'Format souhaité',
          kind: 'select',
          options: FORMATS_FORMATION,
          required: true,
        },
        {
          name: 'siteLocation',
          label: 'Lieu',
          kind: 'text',
          required: true,
          help: 'Le site si la formation vient à vous, la ville sinon.',
        },
        { name: 'startDate', label: 'À partir du', kind: 'date', required: true },
        {
          name: 'duree',
          label: 'Durée envisagée',
          kind: 'text',
          placeholder: 'Ex. : 5 jours, 2 semaines',
        },
        {
          name: 'certification',
          label: 'Une attestation ou une certification est nécessaire',
          kind: 'checkbox',
          full: true,
        },
        {
          name: 'contraintes',
          label: 'Contraintes particulières',
          kind: 'textarea',
          full: true,
          help: 'Horaires décalés, langue, accès au site, équipes à ne pas immobiliser en même temps.',
        },
      ],
    },
    CONTACT_STEP,
  ],
  subject: (v) => {
    const domaine = v.domaine === 'Autre' ? v.domaineAutre || 'Formation' : v.domaine
    return `Formation ${domaine || ''} — ${v.headcount || '?'} personne(s)`.replace('  ', ' ')
  },
  recap: (v) => [
    v.domaine
      ? `Je veux former mon équipe en ${v.domaine === 'Autre' ? v.domaineAutre || 'un domaine à préciser' : v.domaine}.`
      : null,
    v.headcount ? `Nous serons ${v.headcount} participant(s).` : null,
    v.niveau ? `Leur niveau actuel : ${v.niveau.toLowerCase()}.` : null,
    v.format ? `Je souhaite une formation ${v.format.toLowerCase()}.` : null,
    v.siteLocation ? `Elle se tiendrait à ${v.siteLocation}.` : null,
    v.startDate ? `À partir du ${v.startDate}${v.duree ? `, sur ${v.duree}` : ''}.` : null,
    v.certification === 'true' ? 'Une attestation ou certification est nécessaire.' : null,
    v.objectif ? `Objectif : ${v.objectif}` : null,
    v.contraintes ? `À savoir : ${v.contraintes}` : null,
  ],
}

/**
 * Faire entretenir ou réparer une machine.
 *
 * <h2>Pourquoi ce parcours n'existait pas</h2>
 *
 * La carte « Faire la maintenance de mon engin » ouvrait le formulaire
 * de recherche de technicien. On y demandait un métier, une spécialité et une
 * date — sans jamais demander de quelle machine il s'agissait. L'équipe
 * recevait « Mécanicien engins — Abidjan » et devait téléphoner pour apprendre
 * ce qui était en panne.
 *
 * <h2>La machine d'abord</h2>
 *
 * Le premier champ est l'engin, choisi dans le catalogue. La demande part avec
 * son identifiant : l'administration retrouve la fiche, ses caractéristiques
 * et son historique d'inspection sans que personne n'ait retapé une marque.
 * L'engin hors catalogue reste possible — on ne refuse pas une panne parce que
 * la machine vient d'ailleurs — et c'est alors, et alors seulement, qu'on
 * demande de la décrire.
 *
 * <h2>Le compteur</h2>
 *
 * Demandé à chaque fois, même pour une machine connue : c'est la seule donnée
 * qui bouge entre deux interventions, et c'est elle qui décide d'une révision.
 * Le reste est déjà en base.
 */
const MAINTENANCE: Journey = {
  intent: 'MAINTAIN_EQUIPMENT',
  kind: 'TECHNICIAN',
  title: 'Faire la maintenance de mon engin',
  subtitle:
    'Entretien courant, panne ou révision. Dites-nous quelle machine et ce qu’elle a : ' +
    'un technicien intervient sur place.',
  promise:
    'VOLTA qualifie la panne, choisit le technicien capable d’intervenir et vous propose une date.',
  steps: [
    {
      title: 'La machine',
      intro: 'Si elle est au catalogue VOLTA, nous avons déjà ses caractéristiques.',
      fields: [
        {
          name: 'equipmentId',
          label: 'Engin concerné',
          kind: 'select',
          optionsFrom: 'equipment',
          help: 'Laissez vide si votre machine n’est pas au catalogue.',
          full: true,
        },
        {
          name: 'equipmentLibre',
          label: 'Votre machine : marque, modèle, année',
          kind: 'text',
          required: true,
          full: true,
          placeholder: 'Ex. : Caterpillar 320D, 2016',
          showIf: (v) => !v.equipmentId,
        },
        {
          name: 'hours',
          label: 'Compteur horaire actuel',
          kind: 'number',
          required: true,
          help: 'C’est lui qui décide d’une révision : il change entre deux interventions.',
        },
      ],
    },
    {
      title: 'Ce qu’elle a',
      fields: [
        {
          name: 'maintenanceType',
          label: 'Type d’intervention',
          kind: 'select',
          options: TYPES_MAINTENANCE,
          required: true,
        },
        {
          name: 'urgency',
          label: 'Priorité',
          kind: 'select',
          options: URGENCY,
          required: true,
        },
        {
          name: 'symptomes',
          label: 'Ce que vous constatez',
          kind: 'textarea',
          required: true,
          full: true,
          placeholder:
            'Bruit, fuite, voyant, perte de puissance, depuis quand, dans quelles conditions.',
        },
        {
          name: 'immobilise',
          label: 'La machine est à l’arrêt',
          kind: 'checkbox',
          full: true,
          help: 'Une machine arrêtée passe devant une machine qui tourne encore.',
        },
      ],
    },
    {
      title: 'L’intervention',
      fields: [
        {
          name: 'siteLocation',
          label: 'Lieu de l’intervention',
          kind: 'text',
          required: true,
          help: 'Chantier, dépôt, atelier — l’adresse où le technicien se rend.',
        },
        { name: 'startDate', label: 'Date souhaitée', kind: 'date', required: true },
        {
          name: 'acces',
          label: 'Contraintes d’accès ou de sécurité',
          kind: 'textarea',
          full: true,
          help: 'Horaires d’ouverture, badge, piste difficile, équipement obligatoire.',
        },
        {
          name: 'photo',
          label: 'Photo de la panne (facultatif)',
          kind: 'file',
          accept: 'image/jpeg,image/png,application/pdf',
          full: true,
          help: 'Une photo du voyant, de la fuite ou de la pièce évite souvent un déplacement.',
        },
      ],
    },
    CONTACT_STEP,
  ],
  subject: (v) =>
    `Maintenance ${v.maintenanceType || ''} — ${v.equipmentLibre || v.equipmentId || 'engin'}`.replace(
      '  ',
      ' ',
    ),
  recap: (v) => [
    v.equipmentId
      ? 'Il s’agit d’un engin de votre sélection au catalogue VOLTA.'
      : v.equipmentLibre
        ? `Il s’agit de mon ${v.equipmentLibre}.`
        : null,
    v.hours ? `Le compteur affiche ${v.hours} heures.` : null,
    v.maintenanceType ? `Je demande une intervention de type ${v.maintenanceType.toLowerCase()}.` : null,
    v.immobilise === 'true' ? 'La machine est à l’arrêt.' : null,
    v.symptomes ? `Ce que je constate : ${v.symptomes}` : null,
    v.siteLocation ? `L’intervention a lieu à ${v.siteLocation}.` : null,
    v.startDate ? `Je la souhaite à partir du ${v.startDate}.` : null,
    v.urgency ? `Priorité : ${v.urgency.toLowerCase()}.` : null,
    v.acces ? `Accès : ${v.acces}` : null,
  ],
}

export const JOURNEYS: Journey[] = [
  RENT,
  FLEET,
  BASE_VIE,
  BUY,
  PIECES,
  TECHNICIAN,
  OFFER_EQUIPMENT,
  LIST_CATALOG,
  GOLD,
  SUPPORT,
  JOIN_TEAM,
  FORMATION,
  MAINTENANCE,
]

export function journeyFor(intent: IntentId): Journey | undefined {
  return JOURNEYS.find((journey) => journey.intent === intent)
}
