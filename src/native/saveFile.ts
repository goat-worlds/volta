import { isNative } from './platform'

const enBase64 = (blob: Blob) =>
  new Promise<string>((resolve, reject) => {
    const lecteur = new FileReader()
    lecteur.onload = () => resolve(String(lecteur.result).split(',')[1] ?? '')
    lecteur.onerror = () => reject(lecteur.error)
    lecteur.readAsDataURL(blob)
  })

/**
 * Remettre un fichier à l'utilisateur.
 *
 * Le navigateur le télécharge. Dans l'application, un lien de téléchargement
 * ne fait rien : le fichier est écrit dans le cache, puis la feuille de partage
 * du téléphone propose de l'ouvrir, l'enregistrer ou l'envoyer.
 */
export async function saveFile(blob: Blob, filename: string): Promise<void> {
  if (isNative) {
    const [{ Filesystem, Directory }, { Share }] = await Promise.all([
      import('@capacitor/filesystem'),
      import('@capacitor/share'),
    ])
    const { uri } = await Filesystem.writeFile({
      path: filename.replace(/[^\w.-]+/g, '_'),
      data: await enBase64(blob),
      directory: Directory.Cache,
    })
    // Fermer la feuille de partage sans choisir n'est pas une erreur.
    await Share.share({ title: filename, files: [uri] }).catch(() => {})
    return
  }
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  document.body.appendChild(a)
  a.click()
  a.remove()
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}
