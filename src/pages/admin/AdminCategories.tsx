import { useState } from 'react'
import { ImageIcon, ImageOff, Pencil, Plus, Trash2, Upload } from 'lucide-react'
import { useStore } from '../../store/StoreContext'
import { apiDelete, apiPost, apiPut } from '../../store/api'
import { uploadEquipmentPhoto } from '../../services/uploads'
import { Button, Card, Modal, PageTitle } from '../../components/ui'
import ConfirmModal, { type Confirmation } from '../../components/ConfirmModal'
import { useToast } from '../../components/feedback/Toaster'
import type { Category } from '../../store/types'

/**
 * Les photos des catégories du catalogue.
 *
 * <h2>Pourquoi une photo</h2>
 *
 * Les catégories ne portaient qu'un pictogramme. Cela suffit dans une liste
 * déroulante de filtre, où l'on cherche un mot qu'on connaît déjà. Cela ne
 * suffit pas sur une carte : « Niveleuse », « Compacteur » et « Foreuse » sont
 * trois mots que la moitié des visiteurs ne distingue pas, et trois machines
 * que tout le monde reconnaît en photo. Un chef de chantier trouve la sienne
 * avant de l'avoir lue.
 *
 * <h2>Pourquoi l'administration seule</h2>
 *
 * Une catégorie est une rubrique du catalogue, pas le bien d'un fournisseur :
 * celui qui la changerait changerait la vitrine de tous les autres.
 *
 * <h2>Le fichier</h2>
 *
 * La photo passe par le même téléversement que celles des engins — elle est
 * donc filigranée comme elles, ce qui est le but : une image du site qu'on
 * retrouve ailleurs doit dire d'où elle vient. La catégorie n'en garde que
 * l'adresse.
 */
export default function AdminCategories() {
  const { categories, reload } = useStore()
  const [busy, setBusy] = useState<string | null>(null)
  const [editing, setEditing] = useState<{ id?: string; name: string } | null>(null)
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null)
  const toast = useToast()

  const poser = async (c: Category, fichier: File | null) => {
    if (!fichier) return
    setBusy(c.id)
    try {
      const { url } = await uploadEquipmentPhoto(fichier)
      await apiPost(`/admin/categories/${c.id}/image`, { image: url })
      await reload()
      toast.success('Photo posée', c.name)
    } catch (e) {
      toast.fromError(e)
    } finally {
      setBusy(null)
    }
  }

  const retirer = async (c: Category) => {
    setBusy(c.id)
    try {
      await apiPost(`/admin/categories/${c.id}/image`, { image: '' })
      await reload()
      toast.info('Photo retirée', `${c.name} retombe sur son pictogramme.`)
    } catch (e) {
      toast.fromError(e)
    } finally {
      setBusy(null)
    }
  }

  const enregistrer = async () => {
    if (!editing) return
    setBusy('fiche')
    try {
      const corps = { name: editing.name }
      if (editing.id) await apiPut(`/admin/categories/${editing.id}`, corps)
      else await apiPost('/admin/categories', corps)
      await reload()
      toast.success(editing.id ? 'Catégorie renommée' : 'Catégorie créée', editing.name)
      setEditing(null)
    } catch (e) {
      toast.fromError(e)
    } finally {
      setBusy(null)
    }
  }

  const supprimer = (c: Category) =>
    setConfirmation({
      title: `Supprimer ${c.name}`,
      message: 'La rubrique disparaît du catalogue. Si des engins ou des annonces l’utilisent, elle sera conservée.',
      confirmLabel: 'Supprimer',
      action: async () => {
        try {
          await apiDelete(`/admin/categories/${c.id}`)
          await reload()
          toast.success('Catégorie supprimée', c.name)
        } catch (e) {
          toast.fromError(e, 'Suppression refusée')
          throw e
        }
      },
    })

  return (
    <div className="space-y-6">
      <PageTitle
        title="Catégories du catalogue"
        subtitle="Une photo par catégorie : on reconnaît une machine avant de lire son nom."
        actions={
          <Button onClick={() => setEditing({ name: '' })}>
            <Plus size={16} />
            Nouvelle catégorie
          </Button>
        }
      />

      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
        {categories.map((c) => (
          <Card key={c.id} className="overflow-hidden">
            <div className="relative h-32 bg-papier-100">
              {c.image ? (
                <img src={c.image} alt="" className="h-full w-full object-cover" />
              ) : (
                /* Sans photo, on montre le vide plutôt qu'une image d'emprunt :
                   une catégorie illustrée par la machine d'une autre tromperait
                   plus sûrement qu'un cadre gris. */
                <span className="flex h-full items-center justify-center text-papier-400">
                  <ImageIcon size={28} aria-hidden />
                </span>
              )}
            </div>

            <div className="p-4">
              <div className="font-semibold text-acier-900">{c.name}</div>
              <div className="mt-3 flex flex-wrap items-center gap-2">
                <label
                  className={`inline-flex cursor-pointer items-center gap-1.5 rounded-lg border border-papier-200 px-3 py-2 text-sm font-semibold text-acier-900 transition hover:border-btp-400 ${
                    busy === c.id ? 'pointer-events-none opacity-50' : ''
                  }`}
                >
                  <Upload size={14} aria-hidden />
                  {c.image ? 'Remplacer' : 'Ajouter une photo'}
                  <input
                    type="file"
                    accept="image/jpeg,image/png"
                    className="sr-only"
                    onChange={(e) => {
                      void poser(c, e.target.files?.[0] ?? null)
                      e.target.value = ''
                    }}
                  />
                </label>
                {c.image && (
                  <button
                    type="button"
                    disabled={busy === c.id}
                    onClick={() => void retirer(c)}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-papier-200 px-3 py-2 text-sm font-semibold text-acier-900 transition hover:border-red-300 hover:text-red-700 disabled:opacity-50"
                  >
                    <ImageOff size={14} aria-hidden />
                    Retirer la photo
                  </button>
                )}
              </div>
              <div className="mt-3 flex gap-2 border-t border-slate-100 pt-3">
                <Button size="sm" tone="secondary" onClick={() => setEditing({ id: c.id, name: c.name })}>
                  <Pencil size={13} /> Renommer
                </Button>
                <Button size="sm" tone="ghost" onClick={() => supprimer(c)}>
                  <Trash2 size={13} /> Supprimer
                </Button>
              </div>
            </div>
          </Card>
        ))}
      </div>

      <Modal open={editing !== null} onClose={() => setEditing(null)} title={editing?.id ? 'Renommer la catégorie' : 'Nouvelle catégorie'}>
        {editing && (
          <form
            onSubmit={(e) => {
              e.preventDefault()
              void enregistrer()
            }}
          >
            <label className="block text-sm font-medium text-slate-700">
              Nom
              <input
                autoFocus
                required
                minLength={2}
                maxLength={80}
                value={editing.name}
                onChange={(e) => setEditing({ ...editing, name: e.target.value })}
                className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2.5 text-sm font-normal"
              />
            </label>
            <div className="mt-5 flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
              <Button type="button" tone="secondary" onClick={() => setEditing(null)}>Annuler</Button>
              <Button type="submit" disabled={busy === 'fiche'}>{busy === 'fiche' ? 'Enregistrement…' : 'Enregistrer'}</Button>
            </div>
          </form>
        )}
      </Modal>
      <ConfirmModal confirmation={confirmation} onClose={() => setConfirmation(null)} />
    </div>
  )
}
