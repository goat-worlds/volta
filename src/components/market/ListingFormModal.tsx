import { useState, type FormEvent } from 'react'
import { Button, Modal } from '../ui'
import { CheckboxField, SelectField, TextAreaField, TextField, VilleField } from '../requests/fields'
import { DocumentUploader, PhotoUploader } from '../supplier/FileUploaders'
import { useToast } from '../feedback/Toaster'
import { createListing, updateListing } from '../../services/market'
import NiveauSelect from '../Admin/NiveauSelect'
import { useStore } from '../../store/StoreContext'
import type { ListingInput, SaleListing } from '../../store/types'

/** L'annonce de vente, à rédiger ou à corriger : vendeur et administration. */

const EMPTY: ListingInput = {
  title: '',
  categoryId: '',
  brand: '',
  model: '',
  year: null,
  hours: null,
  location: '',
  condition: 'OCCASION',
  askingPrice: 0,
  negotiable: true,
  description: '',
  photos: [],
  documents: [],
  equipmentId: null,
  level: null,
}

function depuis(l: SaleListing): ListingInput {
  const vide = Object.keys(EMPTY) as (keyof ListingInput)[]
  return Object.fromEntries(vide.map((k) => [k, l[k] ?? EMPTY[k]])) as unknown as ListingInput
}

export default function ListingFormModal({
  listing,
  open,
  onClose,
  onSaved,
}: {
  /** Absent : nouvelle annonce. */
  listing?: SaleListing
  open: boolean
  onClose: () => void
  onSaved: (l: SaleListing) => void
}) {
  return (
    <Modal open={open} onClose={onClose} title={listing ? `Modifier ${listing.reference}` : 'Nouvelle annonce'} size="large">
      {open && <Formulaire key={listing?.id ?? 'nouvelle'} listing={listing} onClose={onClose} onSaved={onSaved} />}
    </Modal>
  )
}

function Formulaire({ listing, onClose, onSaved }: { listing?: SaleListing; onClose: () => void; onSaved: (l: SaleListing) => void }) {
  const { equipment, categories, currentUser } = useStore()
  const toast = useToast()
  const [form, setForm] = useState<ListingInput>(() => (listing ? depuis(listing) : EMPTY))
  const [saving, setSaving] = useState(false)
  const myEquipment = listing ? [] : equipment.filter((e) => e.supplierId === currentUser?.id)
  const set = <K extends keyof ListingInput>(key: K, value: ListingInput[K]) =>
    setForm((f) => ({ ...f, [key]: value }))

  /** Préremplit depuis un engin du parc : le vendeur ne ressaisit pas sa fiche. */
  const pickEquipment = (id: string) => {
    const eq = myEquipment.find((e) => e.id === id)
    if (!eq) {
      set('equipmentId', null)
      return
    }
    setForm((f) => ({
      ...f,
      equipmentId: eq.id,
      title: eq.name,
      categoryId: eq.categoryId,
      brand: eq.brand,
      model: eq.model,
      year: eq.year,
      hours: eq.hours,
      location: eq.location,
      description: eq.description,
      photos: eq.photos,
      documents: eq.documents,
      level: eq.level,
      condition: 'OCCASION',
    }))
  }

  const save = async (e: FormEvent) => {
    e.preventDefault()
    setSaving(true)
    try {
      onSaved(listing ? await updateListing(listing.id, form) : await createListing(form))
      toast.success(
        listing ? 'Annonce corrigée' : 'Annonce enregistrée',
        listing ? undefined : 'Elle est en brouillon : soumettez-la quand elle est prête.',
      )
      onClose()
    } catch (err) {
      toast.fromError(err, 'Annonce non enregistrée')
    } finally {
      setSaving(false)
    }
  }

  return (
    <form onSubmit={(e) => void save(e)} className="space-y-4">
      {myEquipment.length > 0 && (
        <SelectField
          name="equipmentId"
          label="Partir d’un engin de mon parc"
          help="Ses caractéristiques et photos préremplissent l’annonce."
          placeholder="Saisie libre"
          value={form.equipmentId ?? ''}
          onChange={pickEquipment}
          options={myEquipment.map((e) => ({ value: e.id, label: e.name }))}
        />
      )}
      <TextField name="title" label="Intitulé" required value={form.title} onChange={(v) => set('title', v)} placeholder="Pelle hydraulique Komatsu PC210" />
      <div className="grid gap-4 sm:grid-cols-2">
        <SelectField name="categoryId" label="Catégorie" required value={form.categoryId} onChange={(v) => set('categoryId', v)} options={categories.map((c) => ({ value: c.id, label: c.name }))} />
        <SelectField name="condition" label="État" required value={form.condition} onChange={(v) => set('condition', v as ListingInput['condition'])} options={[{ value: 'OCCASION', label: 'Occasion' }, { value: 'NEUF', label: 'Neuf' }]} />
        <TextField name="brand" label="Marque" value={form.brand} onChange={(v) => set('brand', v)} />
        <TextField name="model" label="Modèle" value={form.model} onChange={(v) => set('model', v)} />
        <TextField name="year" label="Année" type="number" value={form.year?.toString() ?? ''} onChange={(v) => set('year', v ? Number(v) : null)} />
        <TextField name="hours" label="Heures" type="number" value={form.hours?.toString() ?? ''} onChange={(v) => set('hours', v ? Number(v) : null)} />
      </div>
      {currentUser?.role === 'ADMIN' && (
        <NiveauSelect value={form.level ?? ''} onChange={(v) => set('level', v)} />
      )}
      <VilleField name="location" label="Localisation" required value={form.location} onChange={(v) => set('location', v)} />
      <TextField name="askingPrice" label="Prix demandé (FCFA)" type="number" required value={form.askingPrice ? String(form.askingPrice) : ''} onChange={(v) => set('askingPrice', Number(v) || 0)} />
      <CheckboxField name="negotiable" label="Prix négociable" value={form.negotiable ? 'oui' : ''} onChange={(v) => set('negotiable', v === 'oui')} />
      <TextAreaField name="description" label="Description" value={form.description} onChange={(v) => set('description', v)} help="État, entretien, équipements, ce qui est inclus." />
      <PhotoUploader value={form.photos} onChange={(v) => set('photos', v)} />
      <DocumentUploader value={form.documents} onChange={(v) => set('documents', v)} />
      <div className="flex flex-col-reverse gap-2 border-t border-slate-100 pt-4 sm:flex-row sm:justify-end">
        <Button type="button" tone="secondary" onClick={onClose}>Annuler</Button>
        <Button type="submit" disabled={saving}>
          {saving ? 'Enregistrement…' : listing ? 'Enregistrer' : 'Enregistrer le brouillon'}
        </Button>
      </div>
    </form>
  )
}
