/** Où ouvrir la boîte mail, pour les messageries grand public. */
const BOITES: [RegExp, string][] = [
  [/^(gmail|googlemail)\./, 'https://mail.google.com/'],
  [/^(yahoo|ymail|rocketmail)\./, 'https://mail.yahoo.com/'],
  [/^(outlook|hotmail|live|msn)\./, 'https://outlook.live.com/mail/'],
  [/^(icloud|me|mac)\.com$/, 'https://www.icloud.com/mail'],
]

/** L'adresse web de la boîte, ou null pour un domaine d'entreprise : on ne devine pas. */
export function lienBoiteMail(email: string | null | undefined): string | null {
  const domaine = email?.trim().toLowerCase().split('@')[1] ?? ''
  return BOITES.find(([motif]) => motif.test(domaine))?.[1] ?? null
}
