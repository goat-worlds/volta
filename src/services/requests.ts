/**
 * Demandes adressées à Génie Sélect.
 *
 * Tous les parcours publics — louer, acheter, chercher un technicien, proposer
 * un engin, candidater GOLD, demander un accompagnement, rejoindre l'équipe
 * technique — aboutissent ici, sur le serveur (`/api/public/requests`). Le
 * client ne contacte jamais le détenteur du matériel directement (§8) : il
 * dépose une demande, et l'opérateur qualifie depuis la console
 * d'administration (`/admin/demandes`).
 *
 * Le déposant n'a pas de compte : il ne revoit son dossier que par sa
 * référence et le secret de suivi reçus à l'instant du dépôt (`trackingCode`),
 * jamais autrement — les revoir suppose de les avoir notés.
 */
import { saveFile } from '../native/saveFile'
import { flowIndex, type Contact, type IntentId, type Priority, type RequestKind, type RequestStatus } from '../types/domain'
import { apiDownload, apiGet, apiPost } from '../store/api'
import { trackLead } from '../lib/analytics'

export interface RequestAttachmentInput {
  field: string
  name: string
  type: string
  size: number
  contentBase64: string
}

export interface NewRequest {
  kind: RequestKind
  intent: IntentId
  subject: string
  contact: Contact
  location: string
  priority?: Priority
  payload: Record<string, string>
  attachments?: RequestAttachmentInput[]
}

/** Ce que le déposant garde : à défaut, il ne pourra plus jamais retrouver son dossier. */
export interface RequestReceipt {
  id: string
  reference: string
  trackingToken: string
  trackingCode: string
  status: RequestStatus
  createdAt: string
}

export async function createRequest(input: NewRequest): Promise<RequestReceipt> {
  const receipt = await apiPost<RequestReceipt>('/public/requests', {
    kind: input.kind,
    intent: input.intent,
    subject: input.subject,
    location: input.location,
    priority: input.priority ?? 'NORMAL',
    contact: input.contact,
    payload: input.payload,
    attachments: input.attachments ?? [],
  })
  // Le parcours seulement : la référence et le secret de suivi restent chez le déposant.
  trackLead(input.intent)
  return receipt
}

/** État du code de vérification d'une demande déposée. */
export interface RequestCodeStatus {
  reference: string
  state: 'NONE' | 'PENDING' | 'EXPIRED' | 'VERIFIED' | 'NOT_REQUIRED'
  channel?: 'SMS' | 'EMAIL' | null
  sentTo?: string | null
  expiresAt?: string | null
  resendInSeconds: number
  attemptsLeft: number
  requestStatus: RequestStatus
}

const codeUrl = (reference: string) => `/public/requests/${encodeURIComponent(reference)}/otp`

/** Envoie (ou renvoie) le code : SMS vers un mobile ivoirien, sinon e-mail. */
export function sendRequestCode(reference: string, token: string): Promise<RequestCodeStatus> {
  return apiPost<RequestCodeStatus>(`${codeUrl(reference)}/send`, { token })
}

/** Le serveur seul décide : le code saisi est comparé à son empreinte, côté serveur. */
export function verifyRequestCode(reference: string, token: string, code: string): Promise<RequestCodeStatus> {
  return apiPost<RequestCodeStatus>(`${codeUrl(reference)}/verify`, { token, code })
}

export function requestCodeStatus(reference: string, token: string): Promise<RequestCodeStatus> {
  return apiGet<RequestCodeStatus>(`${codeUrl(reference)}?token=${encodeURIComponent(token)}`)
}

/** Ce que le suivi public montre : l'avancement, jamais les coordonnées ni les réponses saisies. */
export interface Reponse {
  at: string
  action: string
  rendezVous?: string | null
}

export interface RequestTrackingInfo {
  reference: string
  subject: string
  location: string
  status: RequestStatus
  priority: Priority
  createdAt: string
  updatedAt: string
  /** Décide des mots du suivi : candidature ou demande de matériel. */
  intent?: string | null
  /** Rendez-vous fixé par VOLTA : c'est ce que le candidat vient lire. */
  meetingAt?: string | null
  meetingNote?: string | null
  /** Orientation décidée après les rencontres, une fois prononcée. */
  orientation?: Orientation | null
  /** Le prix figé d'une commande passée depuis une fiche du catalogue. */
  pricing?: PriceBreakdown | null
  /** L'étape atteinte avant que VOLTA ne clôture ; null sinon. */
  statusBeforeClosing?: RequestStatus | null
  /** Ce que VOLTA a répondu, daté. */
  reponses?: Reponse[]
}

/** Suivi public : référence et secret remis au dépôt, l'avancement seulement. */
export function trackRequest(reference: string, token: string): Promise<RequestTrackingInfo> {
  const ref = encodeURIComponent(reference.trim().toUpperCase())
  return apiGet<RequestTrackingInfo>(`/public/requests/track/${ref}?token=${encodeURIComponent(token)}`)
}

// ------------------------------------------------------------------
// Console d'administration
// ------------------------------------------------------------------

/** Fiche complète d'une demande, telle que l'équipe VOLTA la voit et la traite. */
export interface AdminRequestView {
  /** Le compte ouvert ou retrouvé à l'acceptation d'une candidature. */
  createdUserId?: string | null
  id: string
  reference: string
  kind: RequestKind
  intent: IntentId
  subject: string
  contact: Contact
  location: string
  status: RequestStatus
  priority: Priority
  ownerId: string | null
  payload: Record<string, string>
  /** Historique horodaté des décisions de traitement, en texte libre. */
  notes: string
  createdAt: string
  updatedAt: string
  /** Rencontre fixée par VOLTA, publiée telle quelle dans le suivi du candidat. */
  meetingAt?: string | null
  meetingNote?: string | null
  /** Décision du responsable académie après les rencontres. */
  orientation?: Orientation | null
  /** Le fournisseur à qui VOLTA a transmis la demande, s'il y en a un. */
  supplierId?: string | null
  /** Le prix proposé au client, s'il a été chiffré. */
  offerAmount?: number | null
  /** Quand le client a passé commande ; null tant qu'il ne l'a pas fait. */
  orderedAt?: string | null
  /** Le prix figé d'une commande passée depuis une fiche du catalogue. */
  pricing?: PriceBreakdown | null
  /** Qui gère la location : VOLTA, ou le fournisseur de l'engin. */
  managementMode?: ManagementMode | null
  /** Réponse du fournisseur à une commande transmise ; null tant qu'il n'a pas répondu. */
  supplierDecision?: 'ACCEPTED' | 'REFUSED' | null
  /** Quand le client a signé (coché « J'accepte ») son bon de commande. */
  clientSignedAt?: string | null
  /** Le calcul du prix proposé, une ligne par poste. */
  offerDetail?: string | null
}

export type ManagementMode = 'VOLTA_MANAGED' | 'SUPPLIER_MANAGED'

/**
 * Ce qui attend une décision de VOLTA : une demande qui vient d'arriver, ou
 * une commande que le fournisseur a confirmée. Le compteur « à traiter » monte
 * à chaque arrivée et descend dès que VOLTA a décidé.
 */
export function attendVolta(r: AdminRequestView): boolean {
  // Refusée par le fournisseur, commande ou demande libre : elle revient à VOLTA.
  if (r.status === 'RECEIVED' || (r.status === 'QUALIFYING' && (r.pricing || r.supplierDecision === 'REFUSED'))) return true
  return r.status === 'SEARCHING' && r.pricing != null && r.supplierDecision === 'ACCEPTED'
}

/** Une commande transmise qui attend la réponse de ce fournisseur. */
export function attendFournisseur(r: AdminRequestView): boolean {
  return r.status === 'SEARCHING' && (r.pricing == null || r.supplierDecision == null)
}

/** L'administration fixe le mode de gestion d'un engin. */
export const setManagementMode = (equipmentId: string, mode: ManagementMode) =>
  apiPost<unknown>(`/admin/equipment/${equipmentId}/management-mode`, { mode })

/** Commande au catalogue transmise au fournisseur propriétaire de l'engin. */
export const transmitOrder = (id: string, note?: string) =>
  apiPost<AdminRequestView>(`/admin/requests/${id}/transmit-order`, { note })

/** VOLTA reprend une commande transmise que le fournisseur n'a pas encore confirmée, et l'accepte. */
export const takeBackOrder = (id: string, note?: string) =>
  apiPost<AdminRequestView>(`/admin/requests/${id}/take-back`, { note })

/** Le client signe son bon de commande : la case « J'accepte » cochée vaut signature. */
export const signOrder = (id: string) => apiPost<MyRequestView>(`/requests/${id}/sign-order`, { accepte: true })

/** Le fournisseur confirme ou refuse la commande transmise ; le prix ne change pas. */
/** Commande : accepter ou refuser. Demande à chiffrer : refuser seulement, le prix vaut accord. */
export const supplierRespondToOrder = (id: string, accepted: boolean, motif?: string) =>
  apiPost<AdminRequestView>(`/supplier/requests/${id}/order-response`, { accepted, motif })

/**
 * Le prix d'une commande au catalogue, copié au moment de la commande.
 * Jamais recalculé : si le tarif de l'engin change, la commande garde le sien.
 */
export interface PriceBreakdown {
  /** Prix catalogue de l'engin, par heure, à l'instant de la commande. */
  unitPrice: number
  unit: 'HOUR' | 'KM' | 'DAY' | string
  durationDays: number
  /** Heures facturées (prix à l'heure). */
  durationHours?: number | null
  /** Kilomètres facturés (porte-char). */
  distanceKm?: number | null
  quantity: number
  subtotal: number
  extraFees: number
  total: number
}

export interface AttachmentMeta {
  id: string
  fieldName: string
  originalName: string
  contentType: string
  size: number
}

export interface RequestDetail {
  request: AdminRequestView
  attachments: AttachmentMeta[]
}

/** Toutes les demandes, du plus récent au plus ancien — réservé à l'administration. */
export const listRequests = () => apiGet<AdminRequestView[]>('/admin/requests')

/**
 * Les trois décisions de VOLTA sur une demande.
 *
 * L'écran offrait un bouton par statut atteignable — « Qualification »,
 * « Recherche », « Devis en préparation »… — soit les rouages de la machine
 * plutôt que des décisions. Il n'y en a que trois à prendre : passer la main,
 * s'en charger, refermer. Chacune pose le statut qui lui correspond dans la
 * machine existante.
 */
export const transmitRequest = (id: string, supplierId: string, note?: string) =>
  apiPost<AdminRequestView>(`/admin/requests/${id}/transmit`, { supplierId, note })

export const handleRequest = (id: string, note?: string) =>
  apiPost<AdminRequestView>(`/admin/requests/${id}/handle`, { note })

export const closeRequest = (id: string, note?: string) =>
  apiPost<AdminRequestView>(`/admin/requests/${id}/close`, { note })

/** Refus d'une commande au prix catalogue : le client est prévenu avec le motif. */
export const refuseOrder = (id: string, note?: string) =>
  apiPost<AdminRequestView>(`/admin/requests/${id}/close`, { note, refus: true })

/** VOLTA accepte une commande au prix catalogue, sans toucher au prix. */
export const acceptOrder = (id: string, note?: string) =>
  apiPost<AdminRequestView>(`/admin/requests/${id}/accept-order`, { note })

/** Le prix : par VOLTA si elle a pris en charge, par le fournisseur si elle a transmis. */
export const proposeOnRequest = (id: string, amount: number, detail?: string) =>
  apiPost<AdminRequestView>(`/requests/${id}/propose`, { amount, detail })

export const startRequest = (id: string) => apiPost<AdminRequestView>(`/requests/${id}/start`)

export const completeRequest = (id: string) => apiPost<AdminRequestView>(`/requests/${id}/complete`)

/** Ce que le fournisseur connecté s'est vu transmettre, et rien d'autre. */
export const listSupplierRequests = () => apiGet<AdminRequestView[]>('/supplier/requests')

/**
 * Ce que le client voit de ses propres demandes.
 *
 * Volontairement plus pauvre que la vue d'administration : ni notes internes,
 * ni orientation, ni administrateur en charge. Le déposant a droit à son
 * dossier, pas au carnet de l'équipe.
 */
export interface MyRequestView {
  id: string
  reference: string
  kind: RequestKind
  intent: string
  subject: string
  location: string
  status: RequestStatus
  createdAt: string
  updatedAt: string
  /** Le prix proposé par VOLTA ou son fournisseur, tant qu'il n'y en a pas : null. */
  offerAmount: number | null
  /** Ouvre la page de suivi public sans ressortir l'accusé de dépôt. */
  trackingToken: string
  /** Quand le client a passé commande ; null tant qu'il ne l'a pas fait. */
  orderedAt?: string | null
  /** Le prix figé d'une commande passée depuis une fiche du catalogue. */
  pricing?: PriceBreakdown | null
  /** Quand le client a signé (coché « J'accepte ») son bon de commande. */
  clientSignedAt?: string | null
  /** Le calcul du prix proposé, une ligne par poste. */
  offerDetail?: string | null
  meetingAt?: string | null
  meetingNote?: string | null
  /** L'étape atteinte avant que VOLTA ne clôture ; null sinon. */
  statusBeforeClosing?: RequestStatus | null
  /** Ce que VOLTA a répondu, daté. */
  reponses?: Reponse[]
}

/** Où en est une commande, dit au client avec ses mots. */
export function etatCommande(r: { status: RequestStatus }): { libelle: string; classe: string } {
  switch (r.status) {
    case 'VALIDATED':
    case 'MATCHED':
      return { libelle: 'Confirmée', classe: 'bg-emerald-50 text-emerald-700' }
    case 'MISSION':
      return { libelle: 'En cours', classe: 'bg-blue-50 text-blue-700' }
    case 'DONE':
      return { libelle: 'Terminée', classe: 'bg-slate-100 text-slate-700' }
    case 'CLOSED':
      return { libelle: 'Refusée', classe: 'bg-red-50 text-red-700' }
    default:
      return { libelle: 'En attente de confirmation', classe: 'bg-amber-50 text-amber-800' }
  }
}

/** Après avoir accepté, le client passe la commande : VOLTA la reçoit avec son bon de commande. */
export const orderRequest = (id: string) => apiPost<MyRequestView>(`/requests/${id}/order`)

/** Le client accepte ou refuse la proposition qu'on lui a faite. */
export const respondToRequest = (id: string, accepted: boolean, motif?: string) =>
  apiPost<MyRequestView>(`/requests/${id}/response`, { accepted, motif })

/**
 * Les demandes déposées par le compte connecté.
 *
 * Une demande partie d'un parcours ou d'une fiche d'engin ne vivait que dans
 * la console d'administration : le client recevait sa référence puis ne
 * retrouvait plus rien chez lui, alors que l'écran de ses devis s'appelle
 * « Mes demandes de devis ».
 */
export const listMyRequests = () => apiGet<MyRequestView[]>('/requests/mine')

export const getRequestDetail = (id: string) => apiGet<RequestDetail>(`/admin/requests/${id}`)

/**
 * Transitions autorisées (§31), pour activer ou griser les actions à l'écran.
 * Le serveur applique la même règle et tranche en dernier ressort.
 */
export function canTransition(from: RequestStatus, to: RequestStatus): boolean {
  if (to === 'CLOSED') return true
  const current = flowIndex(from)
  const next = flowIndex(to)
  if (current < 0 || next < 0) return false
  // En avant, aussi loin qu'on veut ; en arrière, d'un cran seulement. Un
  // dossier peut sauter des étapes — VOLTA prend parfois en charge et répond
  // dans la minute — mais revenir de « terminée » à « reçue » serait réécrire
  // l'histoire, pas la corriger.
  return current >= 0 && next !== current && next >= current - 1
}

/**
 * Compte créé pour le candidat dont la candidature technique vient d'être
 * validée. Le mot de passe n'apparaît qu'ici, une seule fois : à transmettre
 * au candidat par un canal distinct, comme la clé d'un transfert chiffré.
 */
export interface ProvisionedAccount {
  email: string
  temporaryPassword: string
  role: string
}

export interface AdvanceResult {
  request: AdminRequestView
  account: ProvisionedAccount | null
}

/**
 * Ce que devient le candidat après les rencontres.
 *
 * Le recrutement ne produit pas qu'un seul profil : seul « technicien » ouvre
 * un compte d'équipe technique à la validation, les deux autres orientations
 * versent le candidat au réseau de consultants.
 */
export type Orientation = 'TECHNICIAN' | 'STAGE_CONSULTANT' | 'EXTERNAL_CONSULTANT'

export const ORIENTATION_LABELS: Record<Orientation, string> = {
  TECHNICIAN: 'Équipe technique',
  STAGE_CONSULTANT: 'Consultant en stage',
  EXTERNAL_CONSULTANT: 'Consultant externe',
}

/**
 * VOLTA retient le dossier.
 *
 * Un seul geste pour la décision qui n'en est qu'une : « ce dossier est bon,
 * on le traite ». Le serveur enchaîne les mêmes transitions que le suivi pas
 * à pas, sans en sauter aucune.
 */
export const selectRequest = (id: string, note?: string) =>
  apiPost<AdvanceResult>(`/admin/requests/${id}/select`, { note })

/** Le responsable académie oriente ; une valeur vide efface la décision. */
export const setOrientation = (id: string, orientation: Orientation | '', note: string) =>
  apiPost<AdminRequestView>(`/admin/requests/${id}/orientation`, { orientation, note })

/** VOLTA fixe la rencontre ; une date vide l'annule. */
export const scheduleMeeting = (id: string, meetingAt: string, meetingNote: string) =>
  apiPost<AdminRequestView>(`/admin/requests/${id}/meeting`, { meetingAt, meetingNote })

export const advanceRequest = (id: string, status: RequestStatus, notes?: string) =>
  apiPost<AdvanceResult>(`/admin/requests/${id}/status`, { status, notes })

/** Télécharge une pièce jointe (protégée par la session admin) et déclenche son enregistrement. */
export async function downloadAttachment(requestId: string, attachmentId: string, fallbackName: string) {
  const { blob, filename } = await apiDownload(`/admin/requests/${requestId}/attachments/${attachmentId}`)
  await saveFile(blob, filename ?? fallbackName)
}
