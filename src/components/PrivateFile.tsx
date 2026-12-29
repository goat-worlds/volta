import { useEffect, useState, type ReactNode } from 'react'
import { FileWarning, Loader2 } from 'lucide-react'
import { getToken } from '../store/api'
import { isNative, SERVER_ORIGIN } from '../native/platform'
import { saveFile } from '../native/saveFile'

/**
 * Les pièces d'inspection, affichées à ceux qui ont le droit de les voir.
 *
 * <h2>Pourquoi l'image restait cassée</h2>
 *
 * Les photos de terrain et les papiers de douane sont servis sous
 * `/uploads/inspections/`, une route réservée à l'équipe technique, à
 * l'administration et au fournisseur. Une balise `<img src>` ou un lien
 * `<a href>` n'envoie pas l'en-tête de session : le navigateur demandait le
 * fichier sans jeton, recevait 401 et affichait une image cassée. Les photos
 * d'engins échappaient au problème parce que leur route est publique.
 *
 * <h2>Pourquoi ne pas ouvrir la route</h2>
 *
 * Ce sont des documents de chantier — pièces d'identité de l'engin, papiers
 * de douane — et non des photos de catalogue. Le fichier est donc demandé ici
 * par le code, avec la session, puis montré depuis la mémoire du navigateur :
 * la règle d'accès du serveur reste la seule qui décide.
 *
 * Un échec ne signale pas le serveur comme injoignable : une pièce manquante
 * ne doit pas masquer tout l'écran derrière l'avis de panne.
 */
async function chargerPrive(url: string): Promise<Blob> {
  const token = getToken()
  const res = await fetch(url, { headers: token ? { 'X-Session-Token': token } : {} })
  if (!res.ok) throw new Error(`HTTP ${res.status}`)
  return res.blob()
}

/** Vrai pour un fichier que la session doit accompagner. */
export const estPrive = (url: string) =>
  [`${SERVER_ORIGIN}/uploads/inspections/`, `${SERVER_ORIGIN}/uploads/documents/`].some((p) => url.startsWith(p))

function useFichierPrive(url: string): { src: string | null; erreur: boolean } {
  const prive = estPrive(url)
  const [etat, setEtat] = useState<{ url: string; src: string | null; erreur: boolean }>({
    url: '',
    src: null,
    erreur: false,
  })

  useEffect(() => {
    if (!prive) return
    let annule = false
    let objet: string | null = null
    chargerPrive(url)
      .then((blob) => {
        if (annule) return
        objet = URL.createObjectURL(blob)
        setEtat({ url, src: objet, erreur: false })
      })
      .catch(() => {
        if (!annule) setEtat({ url, src: null, erreur: true })
      })
    return () => {
      annule = true
      if (objet) URL.revokeObjectURL(objet)
    }
  }, [url, prive])

  if (!prive) return { src: url, erreur: false }
  return etat.url === url ? { src: etat.src, erreur: etat.erreur } : { src: null, erreur: false }
}

/** Une image d'inspection, chargée avec la session. */
export function PrivateImage({ src, alt = '', className = '' }: { src: string; alt?: string; className?: string }) {
  const { src: affichable, erreur } = useFichierPrive(src)
  if (erreur) {
    return (
      <span
        className={`flex items-center justify-center bg-slate-50 text-slate-400 ${className}`}
        title="Image indisponible"
      >
        <FileWarning size={16} />
      </span>
    )
  }
  if (!affichable) {
    return (
      <span className={`flex items-center justify-center bg-slate-50 text-slate-400 ${className}`}>
        <Loader2 size={16} className="animate-spin" />
      </span>
    )
  }
  return <img loading="lazy" src={affichable} alt={alt} className={className} />
}

/**
 * Un lien vers une pièce d'inspection : le fichier est chargé au clic, avec la
 * session, puis ouvert dans un nouvel onglet.
 */
export function PrivateLink({ href, className = '', children }: { href: string; className?: string; children: ReactNode }) {
  const [erreur, setErreur] = useState(false)
  if (!estPrive(href)) {
    return (
      <a href={href} target="_blank" rel="noreferrer" className={className}>
        {children}
      </a>
    )
  }
  const ouvrir = async () => {
    if (isNative) {
      try {
        await saveFile(await chargerPrive(href), href.split('/').pop() || 'piece')
        setErreur(false)
      } catch {
        setErreur(true)
      }
      return
    }
    // L'onglet s'ouvre pendant le clic : ouvert après le chargement, il serait
    // pris pour une fenêtre surgissante et bloqué.
    const onglet = window.open('', '_blank')
    try {
      const blob = await chargerPrive(href)
      const objet = URL.createObjectURL(blob)
      if (onglet) onglet.location.href = objet
      else window.location.href = objet
      setTimeout(() => URL.revokeObjectURL(objet), 60_000)
      setErreur(false)
    } catch {
      onglet?.close()
      setErreur(true)
    }
  }
  return (
    <button type="button" onClick={() => void ouvrir()} className={`text-left ${className}`}>
      {children}
      {erreur && <span className="ml-1 text-xs text-red-600">(indisponible)</span>}
    </button>
  )
}
