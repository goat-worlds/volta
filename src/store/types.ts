export type EquipmentStatus =
  | 'DRAFT'
  | 'SUBMITTED'
  | 'PENDING_INSPECTION'
  | 'INSPECTION_IN_PROGRESS'
  | 'REPORT_SUBMITTED'
  | 'PENDING_ADMIN_REVIEW'
  | 'REJECTED'
  | 'CORRECTIONS_REQUESTED'
  | 'REFERENCED'
  | 'PUBLISHED'
  | 'UNPUBLISHED'

export type Level = 'BASIC' | 'SILVER' | 'GOLD'

export type Role = 'ADMIN' | 'SUPPLIER' | 'TECHNICAL' | 'CLIENT'

/**
 * Les deux profils de client.
 *
 * Un compte créé avant la distinction n'en porte aucun : il vaut particulier,
 * ce qu'il était de fait — on ne lui avait jamais rien demandé d'autre.
 */
export type ClientType = 'PARTICULIER' | 'ENTREPRISE'

export interface User {
  id: string
  name: string
  role: Role
  company: string
  email: string
  phone: string
  city: string
  clientType?: ClientType | null
  rccm?: string | null
  dfe?: string | null
  managerEmail?: string | null
  /** Quand l'entreprise a signé le contrat de collaboration. */
  contractAcceptedAt?: string | null
  /** Quand VOLTA a validé son dossier — c'est cela qui ouvre les fonctions. */
  contractValidatedAt?: string | null
  contractValidatedBy?: string | null
  /** Date de suspension ; visible de l'administration. */
  suspendedAt?: string | null
}

export interface Category {
  id: string
  name: string
  icon: string
  /** Photo de la catégorie ; à défaut, la carte retombe sur son pictogramme. */
  image?: string | null
}

export interface Equipment {
  id: string
  name: string
  /**
   * La référence que le serveur a attribuée — « ENG-26-0042 ».
   *
   * Elle vient d'un compteur en base, pas d'un calcul dans le navigateur.
   * Les écrans affichaient jusqu'ici une empreinte de l'identifiant,
   * « VOL-ENG-00182 », qui ne correspondait à rien de ce que le serveur
   * connaissait : un client citant sa référence au téléphone nommait un
   * dossier introuvable.
   */
  reference: string
  categoryId: string
  brand: string
  model: string
  /** Vide quand le fournisseur ne l'a pas donnée : jamais affichée « 0 ». */
  year: number | null
  hours: number
  location: string
  /**
   * Tarif indicatif, en FCFA **par heure**.
   *
   * Le nom dit « jour » : il date de la premiere version, ou la location se
   * comptait en journees. Le metier compte en heures, et tous les ecrans
   * affichent desormais « / heure ». Le champ n'a pas ete renomme parce qu'il
   * traverse l'entite Java, la colonne en base et le contrat de l'API — un
   * renommage se fait d'un bout a l'autre ou pas du tout, sous peine de laisser
   * deux noms pour une meme valeur.
   */
  pricePerDay: number
  available: boolean
  /**
   * Proposé à la location : une offre que le fournisseur bascule, distincte
   * de la disponibilité et du statut de vérification. Absent sur les fiches
   * antérieures, qui étaient toutes à louer.
   */
  forRent?: boolean | null
  /** Qui gère la location : VOLTA, ou le fournisseur (nul = déduit du propriétaire). */
  managementMode?: 'VOLTA_MANAGED' | 'SUPPLIER_MANAGED' | null
  withOperator: boolean
  description: string
  photos: string[]
  documents: DocumentInfo[]
  supplierId: string
  status: EquipmentStatus
  level: Level | null
  /** Niveau décidé par l'administration, sans inspection : elle peut le corriger. */
  adminQualified?: boolean | null
  declaredCondition: string
  createdAt: string
  /**
   * Les caractéristiques de la plaque, telles qu'elles y sont écrites.
   *
   * Des chaînes et non des nombres : une puissance se lit « 148 kW (198 ch) »,
   * un godet « 1,2 m³ ». On ne calcule rien avec, on les affiche.
   */
  power?: string | null
  operatingWeight?: string | null
  bucketCapacity?: string | null
  dimensions?: string | null
  /** Ce que la liste ne prévoit pas : attache rapide, flèche, options. */
  otherSpecs?: string | null
  /** Date du dernier rapport d'inspection transmis. */
  lastInspectionAt?: string | null
}

export type CheckResult = 'CONFORME' | 'A_SURVEILLER' | 'NON_CONFORME' | null

export interface ChecklistItem {
  section: string
  label: string
  result: CheckResult
  observation: string
}

export interface Inspection {
  id: string
  equipmentId: string
  /** La référence attribuée par le serveur. */
  reference: string
  technicalTeamId: string
  assignedAt: string
  status: 'ASSIGNED' | 'IN_PROGRESS' | 'DONE' | 'CANCELLED'
  checklist: ChecklistItem[]
  photos: string[]
  anomalies: string[]
  /** Papiers de douane televerses par le technicien. */
  customsDocuments?: string[]
  /** Moyens de deplacement de l equipe mecanique du fournisseur. */
  teamMobility?: string | null
  /** Delai reel de mise a disposition constate sur place. */
  availabilityLeadTime?: string | null
}

export interface Report {
  id: string
  inspectionId: string
  equipmentId: string
  submittedAt: string
  /** Dernière reprise par le technicien, avant la décision de l'administration. */
  updatedAt?: string | null
  summary: string
  checklist: ChecklistItem[]
}

/**
 * Parcours d'une réservation, tel que le serveur le tient (RentalWorkflow) :
 *   PENDING → QUALIFIED → ACCEPTED → CONFIRMED → IN_PROGRESS → COMPLETED
 * avec sorties DECLINED (fournisseur) et CANCELLED (administration).
 */
export type RentalStatus =
  | 'PENDING'
  | 'QUALIFIED'
  | 'ACCEPTED'
  | 'DECLINED'
  | 'CONFIRMED'
  | 'IN_PROGRESS'
  | 'COMPLETED'
  | 'CANCELLED'

/** Transitions que l'administration déclenche ; accept/decline restent au fournisseur. */
export type RentalAdminAction = 'qualify' | 'confirm' | 'start' | 'complete' | 'cancel'

export interface RentalRequest {
  id: string
  reference: string
  equipmentId: string
  supplierId: string
  clientId?: string | null
  startDate: string
  endDate: string
  location: string
  withOperator: boolean
  transport: boolean
  comment: string
  clientName: string
  clientPhone: string
  clientEmail: string
  status: RentalStatus
  adminNote?: string | null
  createdAt: string
  updatedAt?: string | null
}

/** Pipeline commercial (OpportunityWorkflow) : NEW → … → WON, LOST depuis toute étape ouverte. */
export type OpportunityStage = 'NEW' | 'CONTACTED' | 'QUALIFIED' | 'PROPOSAL' | 'NEGOTIATION' | 'WON' | 'LOST'

export interface Opportunity {
  id: string
  reference: string
  title: string
  stage: OpportunityStage
  clientId?: string | null
  prospectName?: string | null
  prospectCompany?: string | null
  prospectContact?: string | null
  ownerId?: string | null
  linkedType?: string | null
  linkedId?: string | null
  amount?: number | null
  notes?: string | null
  createdAt: string
  updatedAt?: string | null
  closedAt?: string | null
}

export interface OpportunityInput {
  title: string
  clientId?: string | null
  prospectName?: string | null
  prospectCompany?: string | null
  prospectContact?: string | null
  ownerId?: string | null
  linkedType?: string | null
  linkedId?: string | null
  amount?: number | null
  notes?: string | null
}

/** Anomalie relevée en vérification (AnomalyWorkflow). */
export type AnomalyStatus = 'OPEN' | 'IN_PROGRESS' | 'SUBMITTED' | 'UNDER_REVIEW' | 'RESOLVED' | 'CLOSED'
export type AnomalySeverity = 'MINEURE' | 'MAJEURE' | 'CRITIQUE'

export interface Anomaly {
  id: string
  reference: string
  inspectionId: string
  equipmentId: string
  origin?: string | null
  description: string
  severity: AnomalySeverity
  status: AnomalyStatus
  reportedBy?: string | null
  assignedTo?: string | null
  correctiveAction?: string | null
  reviewNote?: string | null
  createdAt: string
  updatedAt?: string | null
  resolvedAt?: string | null
}

export interface AuditEvent {
  id: string
  at: string
  actorId?: string | null
  actorName?: string | null
  actorRole?: string | null
  action: string
  entityType: string
  entityId: string
  entityReference?: string | null
  details?: string | null
}

export interface AuthUser {
  id: string
  name: string
  role: Role
  company: string
  email: string
  phone: string
  city: string
}

export interface Notification {
  id: string
  role: Role
  message: string
  date: string
  read: boolean
}

export type QuoteRequestStatus = 'AWAITING_VALIDATION' | 'PENDING' | 'ACCEPTED' | 'DECLINED' | 'REJECTED'

export interface QuoteRequest {
  id: string
  equipmentId: string
  /** La référence attribuée par le serveur. */
  reference: string
  clientId: string
  supplierId: string
  status: QuoteRequestStatus
  message?: string
  quantity: number
  startDate: string
  endDate: string
  clientName: string
  clientPhone: string
  clientEmail: string
  createdAt: string
}

export type QuoteStatus = 'SENT' | 'ACCEPTED' | 'REJECTED'

export interface Quote {
  id: string
  quoteRequestId: string
  /** La référence attribuée par le serveur. */
  reference: string
  supplierId: string
  price: number
  deliveryTime: number
  conditions: string
  status: QuoteStatus
  validUntil: string
  createdAt: string
}

/* ------------------------------------------------------------------ */
/* Volta Market — servi par /api/market                                 */
/* ------------------------------------------------------------------ */

export type ListingStatus = 'DRAFT' | 'SUBMITTED' | 'PUBLISHED' | 'REJECTED' | 'WITHDRAWN' | 'SOLD'

export type ListingCondition = 'NEUF' | 'OCCASION'

/** Ce que la vitrine publique reçoit : jamais l'identité du vendeur. */
export interface PublicListing {
  id: string
  reference: string
  title: string
  categoryId: string
  brand: string
  model: string
  year: number | null
  hours: number | null
  location: string
  condition: ListingCondition
  askingPrice: number
  negotiable: boolean
  description: string
  photos: string[]
  documents: DocumentInfo[]
  featured: boolean
  publishedAt: string | null
  /** Attribué par VOLTA ; vide quand l'annonce n'a pas été classée. */
  level?: Level | null
}

/** L'annonce telle que le vendeur et l'administration la voient. */
export interface SaleListing extends PublicListing {
  equipmentId: string | null
  sellerId: string
  status: ListingStatus
  reviewNote: string | null
  createdAt: string
  updatedAt: string
  soldAt: string | null
}

export interface ListingInput {
  title: string
  categoryId: string
  brand: string
  model: string
  year: number | null
  hours: number | null
  location: string
  condition: ListingCondition
  askingPrice: number
  negotiable: boolean
  description: string
  photos: string[]
  documents: DocumentInfo[]
  equipmentId?: string | null
  /** Lu seulement quand l'administration écrit ; '' retire le niveau. */
  level?: Level | '' | null
}

export type PurchaseStage =
  | 'RECEIVED'
  | 'QUALIFYING'
  | 'AVAILABILITY_CHECK'
  | 'COMMERCIAL_REVIEW'
  | 'OFFER'
  | 'NEGOTIATION'
  | 'VALIDATED'
  | 'SOLD'
  | 'DELIVERED'
  | 'CLOSED'

export interface PurchaseRequest {
  id: string
  reference: string
  listingId: string
  sellerId: string
  clientId: string | null
  contactName: string
  contactCompany: string
  contactPhone: string
  contactEmail: string
  contactCity: string
  quantity: number
  message: string
  status: PurchaseStage
  offerAmount: number | null
  notes: string
  createdAt: string
  updatedAt: string
  /** Titre de l'annonce, joint par le serveur aux listes (non stocké). */
  listingTitle?: string | null
}

export interface PurchaseInput {
  contactName: string
  contactCompany?: string
  contactPhone: string
  contactEmail: string
  contactCity?: string
  quantity: number
  message?: string
}

/** Suivi public d'une demande d'offre, par sa référence. */
export interface PurchaseTracking {
  reference: string
  listingId: string
  listingTitle: string
  status: PurchaseStage
  offerAmount: number | null
  quantity: number
  createdAt: string
  updatedAt: string
}

/** Document joint à un engin ou une annonce ; `url` manque aux anciens, qui n'avaient qu'un libellé. */
export interface DocumentInfo {
  name: string
  type: string
  url?: string | null
}
