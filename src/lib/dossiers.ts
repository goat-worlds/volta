import type { User } from '../store/types'

const piecesDeposees = (u: User) => Boolean(u.rccm?.trim() && u.dfe?.trim())

/** Contrat signé et pièces déposées : c'est à VOLTA de jouer. */
export const dossierAVerifier = (u: User) =>
  Boolean(u.contractAcceptedAt) && !u.contractValidatedAt && !u.suspendedAt && piecesDeposees(u)

/** Contrat signé, pièces manquantes : la main est au titulaire du compte. */
export const dossierSansPieces = (u: User) =>
  Boolean(u.contractAcceptedAt) && !u.contractValidatedAt && !u.suspendedAt && !piecesDeposees(u)
