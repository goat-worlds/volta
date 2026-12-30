import { contratSelonSignature } from './contrat'

/**
 * Le contrat renseigné pour un compte donné.
 *
 * <h2>Pourquoi au rendu, et non dans le texte</h2>
 *
 * Les crochets du texte source marquent ce qui se renseigne à la signature
 * (voir contrat.ts). Les remplir ici, pour l'écran comme pour le PDF, laisse
 * le texte juridique intact — et donc sa version, qui ne change que si une
 * clause change.
 *
 * <h2>VOLTA</h2>
 *
 * VOLTA signe d'office : sa signature est acquise dès que le cocontractant
 * accepte. Ses champs entre crochets — dénomination, RCCM, siège,
 * représentant — ne sont ni renseignés ni affichés : un contrat montré à un
 * fournisseur ne doit pas porter de trous.
 *
 * <h2>Le cocontractant</h2>
 *
 * Le bloc des signatures et l'annexe d'acceptation portent ce que le compte a
 * déclaré : sa société, son représentant, ses numéros (RCCM, DFE), ses
 * contacts, et la date de son acceptation. Un champ vide n'est pas imprimé ;
 * tant que le compte n'a pas signé, la signature est dite « en attente ».
 */

export interface CocontractantContrat {
  /** « Fournisseur » ou « Entreprise cliente ». */
  qualite: string
  nom?: string | null
  entreprise?: string | null
  rccm?: string | null
  dfe?: string | null
  email?: string | null
  telephone?: string | null
  ville?: string | null
  emailGerant?: string | null
  signeLe?: string | null
  valideLe?: string | null
}

/**
 * La société qui exploite VOLTA et signe pour elle — Génie Select.
 *
 * Servie par le serveur (/api/public/societe), qui la lit dans son
 * environnement : les numéros réels n'entrent pas dans le dépôt, et un champ
 * que personne n'a renseigné arrive vide et n'est pas imprimé.
 */
export interface SocieteVolta {
  denomination?: string | null
  rccm?: string | null
  ncc?: string | null
  dirigeant?: string | null
  telephone?: string | null
  emailContrats?: string | null
}

/** Date et heure d'Abidjan, en toutes lettres. */
export function dateHeure(iso: string): string {
  return new Date(iso).toLocaleString('fr-FR', {
    day: '2-digit', month: 'long', year: 'numeric', hour: '2-digit', minute: '2-digit', timeZone: 'Africa/Abidjan',
  })
}

/** Une ligne « **Libellé :** valeur », omise quand la valeur manque. */
const champ = (libelle: string, valeur?: string | null) =>
  valeur && valeur.trim() ? [`**${libelle} :** ${valeur.trim()}`] : []

const PARTIE_VOLTA = /^\*\*VOLTA\*\*, plateforme exploitée par la société .*$/m
const ANNEXE_ACCEPTATION = /^\*\*Version du contrat acceptée :\*\*[\s\S]*?\*\*Référence de preuve :\*\*.*$/m
const SIGNATURES = /^## SIGNATURES[\s\S]*$/m

export function renseignerContrat(
  source: string,
  c?: CocontractantContrat | null,
  societe?: SocieteVolta | null,
): string {
  const signe = c?.signeLe ? dateHeure(c.signeLe) : null
  const s = (v?: string | null) => (v && v.trim() ? v.trim() : '')

  // La partie VOLTA ne dit que ce qui est connu : chaque mention manquante
  // est omise, jamais remplacée par un crochet ou un zéro.
  const partieVolta = s(societe?.denomination)
    ? [
        `**VOLTA**, plateforme exploitée par la société **${s(societe?.denomination)}**, société de droit ivoirien`,
        s(societe?.rccm) ? `, immatriculée au RCCM sous le numéro **${s(societe?.rccm)}**` : '',
        s(societe?.ncc) ? `, NCC **${s(societe?.ncc)}**` : '',
        s(societe?.dirigeant) ? `, représentée par **${s(societe?.dirigeant)}**` : '',
        ', ci-après dénommée « VOLTA » ou « la Plateforme » ;',
      ].join('')
    : '**VOLTA**, plateforme de mise en relation professionnelle, ci-après dénommée « VOLTA » ou « la Plateforme » ;'

  const annexe = [
    `**Version du contrat acceptée :** ${contratSelonSignature(c?.signeLe).version}`,
    ...champ('Identité du compte', [c?.entreprise, c?.rccm ? `RCCM ${c.rccm}` : ''].filter(Boolean).join(', ')),
    `**Date et heure :** ${signe ?? 'à la signature'}`,
    "**Mode d'acceptation :** validation explicite dans l'espace professionnel VOLTA",
    ...(signe ? [`**Référence de preuve :** journal d'audit VOLTA, signature du ${signe}`] : []),
  ].join('\n')

  const signatures = [
    '## SIGNATURES',
    '',
    '### Pour VOLTA',
    '',
    ...champ('Dénomination', societe?.denomination),
    ...champ('RCCM', societe?.rccm),
    ...champ('NCC', societe?.ncc),
    ...champ('Représentant habilité', societe?.dirigeant),
    ...champ('Téléphone', societe?.telephone),
    ...champ('E-mail', societe?.emailContrats),
    `**Signature :** signé électroniquement par VOLTA${signe ? `, le ${signe}` : ", à l'acceptation du cocontractant"}`,
    '',
    c?.qualite === 'Entreprise cliente' ? "### Pour l'Entreprise cliente" : '### Pour le Fournisseur',
    '',
    ...champ('Dénomination', c?.entreprise),
    ...champ('Représentant habilité', c?.nom),
    ...champ('RCCM', c?.rccm),
    ...champ('DFE', c?.dfe),
    ...champ('Téléphone', c?.telephone),
    ...champ('E-mail', c?.email),
    ...champ('Ville', c?.ville),
    `**Signature :** ${signe ? `signé électroniquement le ${signe}` : 'en attente de signature'}`,
    ...(c?.valideLe ? [`**Validé par VOLTA :** le ${dateHeure(c.valideLe)}`] : []),
    '',
  ].join('\n')

  return source
    .replace(PARTIE_VOLTA, partieVolta)
    .replace(ANNEXE_ACCEPTATION, annexe)
    .replace(SIGNATURES, signatures)
}
