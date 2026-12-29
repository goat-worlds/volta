import { useRef, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { AlertTriangle, ArrowLeft, Camera, CheckCircle2, FileText, Loader2, X } from 'lucide-react'
import { useStore, type InspectionFindings } from '../../store/StoreContext'
import { Card, EmptyState, LinkButton, PageTitle, StatusBadge } from '../../components/ui'
import { useToast } from '../../components/feedback/Toaster'
import { uploadInspectionFile } from '../../services/uploads'
import { PrivateImage, PrivateLink } from '../../components/PrivateFile'
import { errorMessage } from '../../store/api'
import type { CheckResult, ChecklistItem } from '../../store/types'

const RESULT_OPTIONS: { value: CheckResult; label: string; cls: string }[] = [
  { value: 'CONFORME', label: 'Conforme', cls: 'bg-emerald-600 text-white' },
  { value: 'A_SURVEILLER', label: 'À surveiller', cls: 'bg-amber-500 text-white' },
  { value: 'NON_CONFORME', label: 'Non conforme', cls: 'bg-red-600 text-white' },
]

export default function TechnicalInspection() {
  const { id } = useParams()
  const navigate = useNavigate()
  const { inspections, equipment, reports, startInspection, updateChecklist, submitReport, updateReport, updateFindings } =
    useStore()
  const inspection = inspections.find((i) => i.id === id)
  const eq = equipment.find((e) => e.id === inspection?.equipmentId)
  const report = reports
    .filter((r) => r.inspectionId === inspection?.id)
    .sort((a, b) => (a.submittedAt < b.submittedAt ? 1 : -1))[0]
  const [checklist, setChecklist] = useState<ChecklistItem[]>(report?.checklist ?? inspection?.checklist ?? [])
  const [observations, setObservations] = useState(report?.summary ?? '')
  const [photos, setPhotos] = useState<string[]>(inspection?.photos ?? [])
  const [customs, setCustoms] = useState<string[]>(inspection?.customsDocuments ?? [])
  const [anomalies, setAnomalies] = useState<string[]>(inspection?.anomalies ?? [])
  const [anomalyDraft, setAnomalyDraft] = useState('')
  const [teamMobility, setTeamMobility] = useState(inspection?.teamMobility ?? '')
  const [leadTime, setLeadTime] = useState(inspection?.availabilityLeadTime ?? '')
  const [uploading, setUploading] = useState<'photos' | 'customs' | null>(null)
  const photoInput = useRef<HTMLInputElement>(null)
  const customsInput = useRef<HTMLInputElement>(null)
  const toast = useToast()
  const [sending, setSending] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)

  const field = 'w-full rounded-lg border border-slate-300 p-2 text-sm'
  const label = 'mb-1 block text-xs font-semibold uppercase tracking-wider text-slate-500'

  // Réattribuée ou annulée pendant qu'elle était ouverte : elle ne se remplit plus.
  if (!inspection || !eq || inspection.status === 'CANCELLED') {
    return (
      <div>
        <EmptyState title="Mission indisponible" subtitle="Elle a été annulée ou confiée à un autre technicien." />
        <div className="mt-4">
          <LinkButton to="/technical/missions" tone="secondary" size="sm">
            <ArrowLeft size={14} />
            Retour aux missions
          </LinkButton>
        </div>
      </div>
    )
  }

  const done = inspection.status === 'DONE'
  /*
   * Le rapport transmis reste modifiable jusqu'à la décision de
   * l'administration : le serveur le refuse ensuite (EquipmentWorkflow),
   * l'écran ne fait que suivre la même règle.
   */
  const editable = done && (eq.status === 'REPORT_SUBMITTED' || eq.status === 'PENDING_ADMIN_REVIEW')
  const locked = done && !editable
  const filled = checklist.filter((c) => c.result !== null).length
  const complete = filled === checklist.length

  /**
   * Enregistre une modification d'un point de contrôle.
   *
   * Le verdict et l'observation passent par le même chemin : ils vivent dans la
   * même ligne, et les sauvegarder séparément ferait perdre l'un quand l'autre
   * part. `patch` dit ce qui change, le reste de la ligne est conservé.
   */
  const majPoint = async (index: number, patch: Partial<(typeof checklist)[number]>) => {
    const next = checklist.map((c, i) => (i === index ? { ...c, ...patch } : c))
    const previous = checklist
    setChecklist(next)
    // Rapport déjà transmis : la checklist part avec le rapport, au bouton
    // d'enregistrement, pour que l'administration lise une pièce cohérente.
    if (done) return
    try {
      if (inspection.status === 'ASSIGNED') await startInspection(inspection.id)
      await updateChecklist(inspection.id, next)
      setSaveError(null)
    } catch {
      // Un contrôle noté sur le terrain qui n'atteint pas le serveur doit se
      // voir : sans ce retour, l'inspecteur croit sa saisie enregistrée et la
      // perd en quittant l'écran.
      setChecklist(previous)
      setSaveError("Ce contrôle n'a pas pu être enregistré. Vérifiez la connexion et réessayez.")
    }
  }

  const setResult = (index: number, result: CheckResult) => majPoint(index, { result })

  const sections = [...new Set(checklist.map((c) => c.section))]

  /**
   * Les points qui appellent une précision écrite.
   *
   * « Conforme » ne dit pas en combien de temps une équipe se déplace, ni quel
   * certificat couvre quel pays. Sur ces trois lignes, le verdict seul ferait
   * perdre ce que l'administration doit confronter à ce que le détenteur
   * annonce. Ailleurs, la zone d'observations générale suffit et un champ par
   * ligne alourdirait une grille de vingt points.
   */
  const PRECISIONS: Record<string, string> = {
    "Certificat de déplacement entre pays": 'Pays couverts, numéro, validité…',
    'Équipe mobile du détenteur': 'Composition, base, moyens de déplacement…',
    "Délai d'intervention constaté": 'Ex. : moins de 24 h, 24–48 h, 48–72 h…',
  }

  /**
   * Enregistre les constats dès qu'ils changent.
   *
   * Une inspection se saisit sur un chantier, souvent debout : attendre un
   * bouton « enregistrer » expose à tout perdre. Chaque ajout de fichier,
   * chaque champ quitté part au serveur.
   */
  const saveFindings = async (findings: InspectionFindings) => {
    try {
      if (inspection.status === 'ASSIGNED') await startInspection(inspection.id)
      await updateFindings(inspection.id, findings)
      setSaveError(null)
    } catch (err) {
      setSaveError(errorMessage(err, "Ce constat n'a pas pu être enregistré."))
    }
  }

  const addFiles = async (files: FileList | null, kind: 'photos' | 'customs') => {
    if (!files || files.length === 0) return
    setUploading(kind)
    const urls: string[] = []
    let echec: string | null = null
    try {
      for (const file of Array.from(files)) {
        const { url } = await uploadInspectionFile(file)
        urls.push(url)
      }
    } catch (err) {
      echec = errorMessage(err, "Le fichier n'a pas pu être envoyé.")
    }
    try {
      // Ce qui est passé est gardé, même si un fichier suivant a échoué.
      if (urls.length > 0) {
        const next = kind === 'photos' ? [...photos, ...urls] : [...customs, ...urls]
        if (kind === 'photos') setPhotos(next)
        else setCustoms(next)
        await saveFindings(kind === 'photos' ? { photos: next } : { customsDocuments: next })
      }
      if (echec) setSaveError(echec)
    } finally {
      setUploading(null)
      if (photoInput.current) photoInput.current.value = ''
      if (customsInput.current) customsInput.current.value = ''
    }
  }

  const removeFile = async (url: string, kind: 'photos' | 'customs') => {
    const next = (kind === 'photos' ? photos : customs).filter((x) => x !== url)
    if (kind === 'photos') setPhotos(next)
    else setCustoms(next)
    await saveFindings(kind === 'photos' ? { photos: next } : { customsDocuments: next })
  }

  const addAnomaly = async () => {
    const text = anomalyDraft.trim()
    if (!text || anomalies.includes(text)) return
    const next = [...anomalies, text]
    setAnomalies(next)
    setAnomalyDraft('')
    await saveFindings({ anomalies: next })
  }

  const removeAnomaly = async (text: string) => {
    const next = anomalies.filter((a) => a !== text)
    setAnomalies(next)
    await saveFindings({ anomalies: next })
  }

  const submit = async () => {
    setSending(true)
    if (editable) {
      try {
        await updateReport(inspection.id, observations || 'Inspection réalisée. Voir la checklist détaillée.', checklist)
        setSaveError(null)
        toast.success('Rapport mis à jour', 'L’administration lira la version complétée.')
      } catch (error) {
        setSaveError(errorMessage(error, "Les modifications du rapport n'ont pas été enregistrées."))
      } finally {
        setSending(false)
      }
      return
    }
    try {
      await submitReport(
        inspection.id,
        observations || 'Inspection réalisée. Voir la checklist détaillée.',
        checklist,
      )
      setSaveError(null)
      toast.success('Rapport transmis', 'L’engin passe en attente de décision.')
      setTimeout(() => navigate('/technical/missions'), 1500)
    } catch (error) {
      // L'écran annonçait la soumission avant même de savoir si elle avait
      // abouti : une panne réseau effaçait une inspection entière sans un mot.
      setSaveError(
        error instanceof Error
          ? `Le rapport n'a pas été transmis : ${error.message}`
          : "Le rapport n'a pas été transmis. Réessayez.",
      )
    } finally {
      setSending(false)
    }
  }

  return (
    <div className="max-w-4xl">
      <LinkButton to="/technical/missions" tone="ghost" size="sm">
        <ArrowLeft size={14} />
        Retour aux missions
      </LinkButton>
      <div className="mt-2">
        <PageTitle
          title={`Inspection — ${eq.name}`}
          subtitle={[`${eq.brand} ${eq.model}`, eq.year, eq.location].filter(Boolean).join(' · ')}
          actions={<StatusBadge status={eq.status} />}
        />
      </div>

      {locked ? (
        <Card className="p-6">
          <div className="flex items-center gap-2 font-semibold text-emerald-700">
            <CheckCircle2 size={18} />
            Rapport transmis, décision prise.
          </div>
          <p className="mt-2 text-sm text-slate-600">
            L'administration VOLTA a statué sur cet engin : le rapport n'est plus modifiable.
          </p>
        </Card>
      ) : (
        <>
          {editable && (
            <Card className="mb-4 flex items-start gap-2 border-emerald-200 bg-emerald-50 p-4 text-sm">
              <CheckCircle2 size={16} className="mt-0.5 shrink-0 text-emerald-700" />
              <span className="text-emerald-900">
                Rapport transmis{report?.submittedAt ? ` le ${report.submittedAt}` : ''}. Vous pouvez encore le
                compléter tant que l'administration n'a pas pris sa décision.
              </span>
            </Card>
          )}
          <Card className="mb-4 flex items-center justify-between p-4 text-sm">
            <span className="font-medium">Progression de la checklist</span>
            <span className="font-bold text-blue-700">{filled} / {checklist.length} contrôles</span>
          </Card>

          {sections.map((section) => (
            <Card key={section} className="mb-4 p-5">
              <h3 className="mb-3 font-bold text-slate-800">{section}</h3>
              <div className="divide-y divide-slate-100">
                {checklist.map((c, i) =>
                  c.section !== section ? null : (
                    <div key={c.label} className="py-2.5">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <span className="text-sm font-medium">{c.label}</span>
                        <div className="flex gap-1.5">
                          {RESULT_OPTIONS.map((o) => (
                            <button
                              key={o.value}
                              onClick={() => setResult(i, o.value)}
                              className={`rounded-full px-3 py-1 text-xs font-semibold transition ${
                                c.result === o.value ? o.cls : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
                              }`}
                            >
                              {o.label}
                            </button>
                          ))}
                        </div>
                      </div>

                      {PRECISIONS[c.label] && (
                        <input
                          value={c.observation ?? ''}
                          onChange={(e) => majPoint(i, { observation: e.target.value })}
                          disabled={locked}
                          placeholder={PRECISIONS[c.label]}
                          aria-label={`Précision — ${c.label}`}
                          className="mt-2 w-full rounded-lg border border-slate-200 px-3 py-2 text-sm focus:border-btp-400 focus:outline-none focus:ring-2 focus:ring-btp-400/25 disabled:bg-slate-50"
                        />
                      )}
                    </div>
                  ),
                )}
              </div>
            </Card>
          ))}

          <Card className="mb-4 grid gap-4 p-5">
            <h3 className="font-bold">Observations & preuves</h3>
            <textarea
              className={field}
              rows={3}
              placeholder="Observations générales…"
              value={observations}
              onChange={(e) => setObservations(e.target.value)}
            />

            <div className="grid gap-4 sm:grid-cols-2">
              <div>
                <label className={label}>Mobilité de l'équipe mécanique</label>
                <textarea
                  className={field}
                  rows={2}
                  placeholder="Ex : mécanicien et hydraulicien sur place, véhicule atelier, intervention possible sous 2 h sur Abidjan."
                  value={teamMobility}
                  onChange={(e) => setTeamMobility(e.target.value)}
                  onBlur={() => void saveFindings({ teamMobility })}
                />
              </div>
              <div>
                <label className={label}>Délai de mise à disposition</label>
                <input
                  className={field}
                  placeholder="Ex : 3 jours ouvrés après accord"
                  value={leadTime}
                  onChange={(e) => setLeadTime(e.target.value)}
                  onBlur={() => void saveFindings({ availabilityLeadTime: leadTime })}
                />
                <p className="mt-1 text-xs text-slate-500">
                  Ce que le fournisseur peut réellement tenir, constaté sur place.
                </p>
              </div>
            </div>

            {/* Photos de terrain : de vrais fichiers, pris devant la machine. */}
            <div>
              <label className={label}>Photos de l'engin ({photos.length})</label>
              <input
                ref={photoInput}
                type="file"
                accept="image/png,image/jpeg"
                multiple
                className="hidden"
                onChange={(e) => void addFiles(e.target.files, 'photos')}
              />
              <div className="mt-1 flex flex-wrap gap-2">
                {photos.map((p) => (
                  <div key={p} className="group relative">
                    <PrivateImage src={p} className="h-20 w-28 rounded-lg border border-slate-200 object-cover" />
                    <button
                      type="button"
                      onClick={() => void removeFile(p, 'photos')}
                      className="absolute right-1 top-1 flex h-5 w-5 items-center justify-center rounded-full bg-slate-900/70 text-white hover:bg-red-600"
                      aria-label="Retirer cette photo"
                    >
                      <X size={11} />
                    </button>
                  </div>
                ))}
                <button
                  type="button"
                  disabled={uploading !== null}
                  onClick={() => photoInput.current?.click()}
                  className="flex h-20 w-28 flex-col items-center justify-center gap-1 rounded-lg border-2 border-dashed border-slate-300 text-slate-500 hover:border-btp-500 hover:text-btp-600 disabled:opacity-50"
                >
                  {uploading === 'photos' ? <Loader2 size={16} className="animate-spin" /> : <Camera size={16} />}
                  <span className="text-xs font-medium">{uploading === 'photos' ? 'Envoi…' : 'Ajouter'}</span>
                </button>
              </div>
            </div>

            {/* Papiers de douane : souvent des scans PDF. */}
            <div>
              <label className={label}>Papiers de douane ({customs.length})</label>
              <input
                ref={customsInput}
                type="file"
                accept="image/png,image/jpeg,application/pdf"
                multiple
                className="hidden"
                onChange={(e) => void addFiles(e.target.files, 'customs')}
              />
              <p className="mb-2 text-xs text-slate-500">
                Déclaration d'importation, quittance, certificat de dédouanement. Sans ces pièces, l'engin ne
                peut ni changer de main ni franchir une frontière.
              </p>
              <ul className="mb-2 space-y-1">
                {customs.map((doc) => (
                  <li key={doc} className="flex items-center gap-2 text-sm">
                    <FileText size={14} className="shrink-0 text-slate-400" />
                    <PrivateLink href={doc} className="truncate text-acier-700 hover:underline">
                      {doc.split('/').pop()}
                    </PrivateLink>
                    <button
                      type="button"
                      onClick={() => void removeFile(doc, 'customs')}
                      className="text-slate-400 hover:text-red-600"
                      aria-label="Retirer ce document"
                    >
                      <X size={13} />
                    </button>
                  </li>
                ))}
              </ul>
              <button
                type="button"
                disabled={uploading !== null}
                onClick={() => customsInput.current?.click()}
                className="rounded-lg bg-slate-100 px-3 py-1.5 text-sm font-medium hover:bg-slate-200 disabled:opacity-50"
              >
                {uploading === 'customs' ? 'Envoi…' : '+ Téléverser un document'}
              </button>
            </div>

            {/* Anomalies : décrites par le technicien, jamais générées. */}
            <div>
              <label className={label}>Anomalies relevées ({anomalies.length})</label>
              <div className="flex gap-2">
                <input
                  className={field}
                  placeholder="Décrire l'anomalie constatée…"
                  value={anomalyDraft}
                  onChange={(e) => setAnomalyDraft(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') {
                      e.preventDefault()
                      void addAnomaly()
                    }
                  }}
                />
                <button
                  type="button"
                  onClick={() => void addAnomaly()}
                  disabled={!anomalyDraft.trim()}
                  className="shrink-0 rounded-lg bg-slate-100 px-3 py-1.5 text-sm font-medium hover:bg-slate-200 disabled:opacity-50"
                >
                  Ajouter
                </button>
              </div>
              {anomalies.length > 0 && (
                <ul className="mt-2 space-y-1 text-sm">
                  {anomalies.map((a) => (
                    <li key={a} className="flex items-center gap-2 text-red-600">
                      <AlertTriangle size={14} className="shrink-0" />
                      <span className="flex-1">{a}</span>
                      <button
                        type="button"
                        onClick={() => void removeAnomaly(a)}
                        className="text-slate-400 hover:text-red-700"
                        aria-label="Retirer cette anomalie"
                      >
                        <X size={13} />
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </Card>

          {saveError && (
            <div className="mb-3 flex items-start gap-2 rounded-lg border border-red-200 bg-red-50 p-3">
              <AlertTriangle size={16} className="mt-0.5 shrink-0 text-red-600" />
              <p className="text-sm font-medium text-red-700">{saveError}</p>
            </div>
          )}

          <button
            onClick={submit}
            disabled={!complete || sending}
            className="w-full rounded-lg bg-emerald-600 py-3 font-semibold text-white hover:bg-emerald-700 disabled:cursor-not-allowed disabled:opacity-50"
          >
            {sending
              ? 'Envoi du rapport…'
              : !complete
                ? `Compléter la checklist (${filled}/${checklist.length})`
                : editable
                  ? 'Enregistrer les modifications du rapport'
                  : 'Soumettre le rapport'}
          </button>
        </>
      )}
    </div>
  )
}
