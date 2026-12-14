import { useRef, useState } from 'react'
import { FileText, Loader2, Upload, X } from 'lucide-react'
import { uploadDocument, uploadEquipmentPhoto } from '../../services/uploads'
import { PrivateLink } from '../PrivateFile'
import type { DocumentInfo } from '../../store/types'

/**
 * Dépôt réel de photos et de documents, pour la fiche d'engin comme pour
 * l'annonce Market.
 *
 * Chaque fichier part au serveur dès qu'il est choisi ; seule l'adresse
 * rendue rejoint le formulaire.
 */

const errorText = (err: unknown, fallback: string) => (err instanceof Error && err.message ? err.message : fallback)

export function PhotoUploader({
  value,
  onChange,
  label = 'Photos',
  help = 'JPEG ou PNG, 8 Mo maximum. La première sert de vignette.',
}: {
  value: string[]
  onChange: (next: string[]) => void
  label?: string
  help?: string
}) {
  const input = useRef<HTMLInputElement>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const pick = async (files: FileList | null) => {
    if (!files?.length) return
    setBusy(true)
    setError(null)
    let next = value
    try {
      for (const file of Array.from(files)) {
        const { url } = await uploadEquipmentPhoto(file)
        next = [...next, url]
        onChange(next)
      }
    } catch (err) {
      setError(errorText(err, 'L’envoi de la photo a échoué.'))
    } finally {
      setBusy(false)
      if (input.current) input.current.value = ''
    }
  }

  return (
    <div>
      <p className="text-sm font-medium text-slate-700">
        {label} ({value.length})
      </p>
      <p className="mb-2 text-xs text-slate-500">{help}</p>
      <input
        ref={input}
        type="file"
        accept="image/jpeg,image/png"
        multiple
        className="hidden"
        onChange={(e) => void pick(e.target.files)}
      />
      <div className="grid grid-cols-3 gap-2 sm:grid-cols-4">
        {value.map((url, i) => (
          <div key={url} className="relative overflow-hidden rounded-lg border border-slate-200">
            <img loading="lazy" src={url} alt={`Photo ${i + 1}`} className="h-20 w-full object-cover" />
            {i === 0 && (
              <span className="absolute bottom-1 left-1 rounded bg-acier-900/80 px-1.5 text-[10px] font-semibold text-white">
                Vignette
              </span>
            )}
            <button
              type="button"
              onClick={() => onChange(value.filter((x) => x !== url))}
              aria-label={`Retirer la photo ${i + 1}`}
              className="absolute right-1 top-1 grid size-6 place-items-center rounded-full bg-slate-900/70 text-white hover:bg-red-600"
            >
              <X size={13} />
            </button>
          </div>
        ))}
        <button
          type="button"
          disabled={busy}
          onClick={() => input.current?.click()}
          className="flex h-20 flex-col items-center justify-center gap-1 rounded-lg border-2 border-dashed border-slate-300 text-slate-500 hover:border-btp-500 hover:text-btp-600 disabled:opacity-50"
        >
          {busy ? <Loader2 size={18} className="animate-spin" aria-hidden /> : <Upload size={18} aria-hidden />}
          <span className="text-xs font-medium">{busy ? 'Envoi…' : 'Ajouter'}</span>
        </button>
      </div>
      {error && (
        <p role="alert" className="mt-2 text-xs font-medium text-red-600">
          {error}
        </p>
      )}
    </div>
  )
}

export function DocumentUploader({
  value,
  onChange,
  label = 'Documents',
  help = 'Certificat CE, facture d’achat, carte grise… PDF, JPEG ou PNG, 10 Mo maximum.',
}: {
  value: DocumentInfo[]
  onChange: (next: DocumentInfo[]) => void
  label?: string
  help?: string
}) {
  const input = useRef<HTMLInputElement>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const pick = async (files: FileList | null) => {
    if (!files?.length) return
    setBusy(true)
    setError(null)
    let next = value
    try {
      for (const file of Array.from(files)) {
        const doc = await uploadDocument(file)
        next = [...next, { name: doc.name, type: doc.type, url: doc.url }]
        onChange(next)
      }
    } catch (err) {
      setError(errorText(err, 'L’envoi du document a échoué.'))
    } finally {
      setBusy(false)
      if (input.current) input.current.value = ''
    }
  }

  return (
    <div>
      <div className="flex items-center justify-between gap-2">
        <p className="text-sm font-medium text-slate-700">
          {label} ({value.length})
        </p>
        <button
          type="button"
          disabled={busy}
          onClick={() => input.current?.click()}
          className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 px-3 py-1.5 text-sm font-medium text-slate-700 hover:border-btp-500 hover:text-btp-700 disabled:opacity-50"
        >
          {busy ? <Loader2 size={14} className="animate-spin" aria-hidden /> : <Upload size={14} aria-hidden />}
          {busy ? 'Envoi…' : 'Ajouter un document'}
        </button>
      </div>
      <p className="mb-2 text-xs text-slate-500">{help}</p>
      <input
        ref={input}
        type="file"
        accept="application/pdf,image/jpeg,image/png"
        multiple
        className="hidden"
        onChange={(e) => void pick(e.target.files)}
      />
      {value.length > 0 && (
        <ul className="divide-y divide-slate-100 rounded-lg border border-slate-200">
          {value.map((d, i) => (
            <li key={`${d.url ?? d.name}-${i}`} className="flex items-center gap-2 px-3 py-2 text-sm">
              <FileText size={15} className="shrink-0 text-slate-400" aria-hidden />
              {d.url ? (
                <PrivateLink href={d.url} className="min-w-0 flex-1 truncate font-medium text-acier-800 hover:underline">
                  {d.name}
                </PrivateLink>
              ) : (
                <span className="min-w-0 flex-1 truncate">{d.name}</span>
              )}
              <span className="text-xs text-slate-400">{d.type}</span>
              <button
                type="button"
                onClick={() => onChange(value.filter((_, j) => j !== i))}
                aria-label={`Retirer ${d.name}`}
                className="grid size-6 place-items-center rounded text-slate-400 hover:text-red-600"
              >
                <X size={14} />
              </button>
            </li>
          ))}
        </ul>
      )}
      {error && (
        <p role="alert" className="mt-2 text-xs font-medium text-red-600">
          {error}
        </p>
      )}
    </div>
  )
}

/** Liste de documents en lecture, chacun ouvrable s'il a un fichier. */
export function DocumentList({ documents }: { documents: DocumentInfo[] }) {
  if (documents.length === 0) return <span>Aucun</span>
  return (
    <span className="inline-flex flex-wrap gap-x-3 gap-y-1">
      {documents.map((d, i) =>
        d.url ? (
          <PrivateLink key={i} href={d.url} className="font-medium text-acier-800 underline">
            {d.name}
          </PrivateLink>
        ) : (
          <span key={i}>{d.name}</span>
        ),
      )}
    </span>
  )
}
