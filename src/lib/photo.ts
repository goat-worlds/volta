/** Côté le plus long d'une photo envoyée : net à l'écran, léger sur le réseau. */
const COTE_MAX = 2000

/**
 * Une photo de téléphone, prête à partir : redressée et allégée.
 *
 * Un cliché de 12 millions de pixels occupait le serveur plusieurs secondes,
 * et le filigrane y perdait l'orientation : une photo prise debout s'affichait
 * couchée. Le navigateur, lui, la redresse en l'ouvrant. Un PDF, ou une image
 * qu'il ne sait pas ouvrir, repart tel quel.
 */
export async function preparerPhoto(file: File): Promise<File> {
  if (!file.type.startsWith('image/')) return file
  const adresse = URL.createObjectURL(file)
  try {
    const image = new Image()
    image.src = adresse
    await image.decode()
    const echelle = Math.min(1, COTE_MAX / Math.max(image.naturalWidth, image.naturalHeight))
    const toile = document.createElement('canvas')
    toile.width = Math.max(1, Math.round(image.naturalWidth * echelle))
    toile.height = Math.max(1, Math.round(image.naturalHeight * echelle))
    const pinceau = toile.getContext('2d')
    if (!pinceau) return file
    // Le JPEG n'a pas de transparence : sans fond, elle deviendrait noire.
    pinceau.fillStyle = '#fff'
    pinceau.fillRect(0, 0, toile.width, toile.height)
    pinceau.drawImage(image, 0, 0, toile.width, toile.height)
    const blob = await new Promise<Blob | null>((ok) => toile.toBlob(ok, 'image/jpeg', 0.88))
    if (!blob) return file
    return new File([blob], file.name.replace(/\.[^.]*$/, '') + '.jpg', { type: 'image/jpeg' })
  } catch {
    return file
  } finally {
    URL.revokeObjectURL(adresse)
  }
}
