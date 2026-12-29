import { ApiError, apiPost } from '../store/api'
import type { User } from '../store/types'
import type { SignupPending } from '../store/StoreContext'

/**
 * Parcours de code du compte : confirmation de l'adresse à l'inscription, et
 * mot de passe oublié.
 *
 * Le serveur tient l'état (code, essais, délais) ; l'écran ne garde que
 * l'identifiant du parcours, en `sessionStorage`, pour qu'un rechargement ou un
 * aller-retour vers la messagerie ne fasse pas tout recommencer. Il disparaît
 * à la fermeture de l'onglet.
 */

export interface FlowView {
  flowId: string
  maskedEmail: string
  resendInSeconds: number
  expiresAt: string | null
}

export interface Session {
  token: string
  user: User
}

const SIGNUP_KEY = 'volta.signup.flow'
const RESET_KEY = 'volta.reset.flow'

export interface SavedSignup {
  flowId: string
  maskedEmail: string
  /** Page à rouvrir une fois le compte confirmé. */
  retour?: string | null
}

export type ResetStep = 'identifiant' | 'email' | 'code' | 'motdepasse'

export interface SavedReset {
  flowId: string
  maskedEmail: string
  step: ResetStep
  resetToken?: string
}

function read<T>(key: string): T | null {
  try {
    const raw = sessionStorage.getItem(key)
    return raw ? (JSON.parse(raw) as T) : null
  } catch {
    return null
  }
}

function write(key: string, value: unknown) {
  try {
    if (value == null) sessionStorage.removeItem(key)
    else sessionStorage.setItem(key, JSON.stringify(value))
  } catch {
    // Navigation privée stricte : le parcours marche quand même, sans reprise.
  }
}

export const savedSignup = () => read<SavedSignup>(SIGNUP_KEY)
export const saveSignup = (s: SavedSignup | null) => write(SIGNUP_KEY, s)
export const savedReset = () => read<SavedReset>(RESET_KEY)
export const saveReset = (s: SavedReset | null) => write(RESET_KEY, s)

export const signupStatus = (flowId: string) => apiPost<SignupPending>('/auth/signup/status', { flowId })
export const resendSignup = (flowId: string) => apiPost<SignupPending>('/auth/signup/resend', { flowId })
export const verifySignup = (flowId: string, code: string) =>
  apiPost<Session>('/auth/signup/verify', { flowId, code })

export const startReset = (identifier: string) => apiPost<FlowView>('/auth/password/start', { identifier })
export const confirmResetEmail = (flowId: string, email: string) =>
  apiPost<FlowView>('/auth/password/email', { flowId, email })
export const resendReset = (flowId: string) => apiPost<FlowView>('/auth/password/resend', { flowId })
export const verifyReset = (flowId: string, code: string) =>
  apiPost<{ resetToken: string }>('/auth/password/verify', { flowId, code })
export const resetPassword = (resetToken: string, password: string) =>
  apiPost<Session>('/auth/password/reset', { resetToken, password })

/** Secondes d'attente qu'un refus « trop tôt » annonce, s'il en annonce. */
export function retryAfter(err: unknown): number | null {
  if (err instanceof ApiError) {
    const v = err.data.retryAfterSeconds ?? err.data.resendInSeconds
    if (typeof v === 'number' && v > 0) return v
  }
  return null
}

/**
 * Le message à afficher pour un refus du parcours.
 *
 * Le serveur écrit déjà ses refus en français ; on ne réécrit que ceux dont la
 * suite à donner mérite d'être dite autrement à l'écran.
 */
export function authMessage(err: unknown, fallback = 'Une erreur est survenue. Réessayez.'): string {
  if (!(err instanceof ApiError)) {
    return err instanceof Error && err.message ? err.message : fallback
  }
  switch (err.code) {
    case 'CODE_INVALID': {
      const left = err.data.attemptsLeft
      return typeof left === 'number'
        ? `Code incorrect. ${left} essai${left > 1 ? 's' : ''} restant${left > 1 ? 's' : ''}.`
        : 'Code incorrect.'
    }
    case 'CODE_EXPIRED':
      return 'Ce code a expiré. Demandez-en un nouveau.'
    case 'TOO_MANY_ATTEMPTS':
      return 'Trop d’essais. Demandez un nouveau code.'
    case 'RESEND_TOO_SOON': {
      const s = retryAfter(err)
      return s ? `Patientez ${s} s avant de redemander un code.` : 'Patientez avant de redemander un code.'
    }
    case 'TOO_MANY_CODES':
      return 'Trop de codes demandés. Réessayez dans une heure ou appelez le 05 00 98 13 13.'
    case 'FLOW_NOT_FOUND':
    case 'RESET_EXPIRED':
      return 'Cette demande a expiré. Recommencez.'
    default:
      return err.message || fallback
  }
}

/** Changer son mot de passe en étant connecté : rend la nouvelle session. */
export const changePassword = (currentPassword: string, newPassword: string) =>
  apiPost<Session>('/auth/password/change', { currentPassword, newPassword })
