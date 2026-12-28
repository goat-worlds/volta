/**
 * Villes de Côte d'Ivoire proposées dans les formulaires.
 *
 * La liste aide à saisir, elle n'enferme pas : un chantier peut se trouver dans
 * un village ou un campement qui n'y figure pas, et le champ accepte alors ce
 * que la personne écrit (voir components/VilleInput). Rien ne doit donc
 * valider une localisation contre cette liste.
 */

/** Les communes d'Abidjan, en tête de liste : l'essentiel des demandes en vient. */
const COMMUNES_ABIDJAN = [
  'Abobo', 'Adjamé', 'Attécoubé', 'Cocody', 'Koumassi', 'Marcory', 'Plateau',
  'Port-Bouët', 'Treichville', 'Yopougon',
].map((commune) => `${commune}, Abidjan`)

const AUTRES_VILLES = [
  'Abengourou', 'Aboisso', 'Adiaké', 'Adzopé', 'Afféry', 'Agboville', 'Agnibilékrou',
  'Akoupé', 'Alépé', 'Anoumaba', 'Anyama', 'Arrah', 'Assinie', 'Assuéfry', 'Attiégouakro', 'Ayamé',
  'Azaguié', 'Bangolo', 'Bassawa', 'Béoumi', 'Bettié', 'Biankouma', 'Bingerville', 'Bin-Houyé',
  'Bloléquin', 'Bocanda', 'Bodokro', 'Bondoukou', 'Bongouanou', 'Bonon', 'Bonoua', 'Booko', 'Borotou',
  'Botro', 'Bouaflé', 'Bouaké', 'Bouna', 'Boundiali', 'Brobo', 'Buyo', 'Dabakala', 'Dabou', 'Daloa',
  'Danané', 'Daoukro', 'Diabo', 'Dianra', 'Diawala', 'Didiévi', 'Diégonéfla', 'Dikodougou',
  'Dimbokro', 'Dioulatiédougou', 'Divo', 'Djébonoua', 'Djékanou', 'Djibrosso', 'Doropo', 'Dualla',
  'Duékoué', 'Ettrokro', 'Facobly', 'Ferkessédougou', 'Foumbolo', 'Fresco', 'Fronan', 'Gagnoa',
  'Gbéléban', 'Gboguhé', 'Gbon', 'Gohitafla', 'Goulia', 'Grabo', 'Grand-Bassam',
  'Grand-Béréby', 'Grand-Lahou', 'Grand-Zattry', 'Guéyo', 'Guibéroua', 'Guiembé', 'Guiglo',
  'Guinteguéla', 'Guitry', 'Hiré', 'Issia', 'Jacqueville', 'Kani', 'Kaniasso', 'Karakoro', 'Kasséré',
  'Katiola', 'Kokoumbo', 'Kolia', 'Kong', 'Kongasso', 'Koonan', 'Korhogo', 'Koro',
  'Kouassi-Datékro', 'Kouassi-Kouassikro', 'Kouibly', 'Koumbala', 'Koun-Fao', 'Kounahiri', 'Kouto',
  'Lakota', 'Logoualé', "M'Bahiakro", "M'Batto", "M'Bengué", 'Madinani', 'Maféré', 'Man', 'Mankono',
  'Massala', 'Méagui', 'Minignan', 'Morondo', "N'Douci", 'Napié', 'Nassian', 'Niablé',
  'Niakaramadougou', 'Niellé', 'Niofoin', 'Odienné', 'Ouangolodougou', 'Ouaninou', 'Ouellé', 'Oumé',
  'Ouragahio', 'Prikro', 'Rubino', 'Saïoua', 'Sakassou', 'Samatiguila', 'San-Pédro', 'Sandégué',
  'Sangouiné', 'Sarhala', 'Sassandra', 'Satama-Sokoro', 'Satama-Sokoura', 'Séguéla', 'Séguélon',
  'Sifié', 'Sikensi', 'Sinématiali', 'Sinfra', 'Sipilou', 'Sirasso', 'Songon', 'Soubré',
  'Taabo', 'Tabou', 'Tafiré', 'Taï', 'Tanda', 'Téhini', 'Tengréla', 'Tiapoum', 'Tiassalé',
  'Tiébissou', 'Tiémé', 'Tiémélékro', 'Tienko', 'Tiéningboué', 'Tioroniaradougou',
  'Tortiya', 'Touba', 'Toulepleu', 'Toumodi', 'Transua', 'Vavoua', 'Worofla', 'Yakassé-Attobrou',
  'Yamoussoukro', 'Zikisso', 'Zouan-Hounien', 'Zoukougbeu', 'Zuénoula',
].sort((a, b) => a.localeCompare(b, 'fr'))

export const VILLES_CI: string[] = ['Abidjan', ...COMMUNES_ABIDJAN, ...AUTRES_VILLES]

/** « san pedro », « San-Pédro » et « SAN PEDRO » désignent la même ville. */
export const normaliserVille = (texte: string): string =>
  texte
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, ' ')
    .trim()

const INDEX = VILLES_CI.map((nom) => ({ nom, cle: normaliserVille(nom) }))

/** L'écriture de la liste pour une ville connue, quelle que soit la saisie. */
export const villeConnue = (saisie: string): string | undefined => {
  const cle = normaliserVille(saisie)
  return cle ? INDEX.find((v) => v.cle === cle)?.nom : undefined
}

/** Celles qui commencent par la saisie d'abord, puis celles qui la contiennent. */
export const chercherVilles = (saisie: string): string[] => {
  const cle = normaliserVille(saisie)
  if (!cle) return VILLES_CI
  const debut = INDEX.filter((v) => v.cle.startsWith(cle))
  const dedans = INDEX.filter((v) => !v.cle.startsWith(cle) && v.cle.includes(cle))
  return [...debut, ...dedans].map((v) => v.nom)
}
