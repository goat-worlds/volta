const MOTS = ['Chantier', 'Grue', 'Pelle', 'Niveleuse', 'Camion', 'Moteur', 'Boulon', 'Godet', 'Treuil', 'Casque']

/**
 * Un mot de passe facile à dicter, différent à chaque compte : « Godet-Treuil-4827 ».
 *
 * Il sert à la première connexion ; la personne le change ensuite dans son compte.
 */
export function motDePasseSimple(): string {
  const [a, b, n] = crypto.getRandomValues(new Uint32Array(3))
  const i = a % MOTS.length
  const j = (i + 1 + (b % (MOTS.length - 1))) % MOTS.length
  return `${MOTS[i]}-${MOTS[j]}-${1000 + (n % 9000)}`
}
