import { useState, type FormEvent } from 'react'
import { Button, Modal } from '../ui'
import { CheckboxField, SelectField, TextAreaField, TextField, VilleField } from '../requests/fields'
import { DocumentUploader, PhotoUploader } from '../supplier/FileUploaders'
import { ErrorNote } from '../auth/AuthKit'
import { apiPost, apiPut, errorMessage } from '../../store/api'
import { useStore } from '../../store/StoreContext'
import NiveauSelect from '../Admin/NiveauSelect'
import type { Equipment, Level } from '../../store/types'
import { estPorteChar, prixApresCategorie, uniteDuPrix } from '../../lib/porteChar'

/**
 * La fiche d'un engin, à corriger ou à créer.
 *
 * Le même formulaire pour le fournisseur qui répond à une demande de
 * corrections et pour l'administration. À la création, celle-ci choisit en
 * plus l'offre (louer, vendre, les deux), le niveau et le propriétaire :
 * l'engin est en ligne dès l'enregistrement.
 */
export default function EquipmentFormModal({
  equipment,
  open,
  onClose,
  onSaved,
}: {
  /** Absent : création, réservée à l'administration. */
  equipment?: Equipment
  open: boolean
  onClose: () => void
  onSaved: (message: string) => void
}) {
  return (
    <Modal open={open} onClose={onClose} title={equipment ? `Modifier ${equipment.name}` : 'Nouvel engin'} size="large">
      {open && <Formulaire key={equipment?.id ?? 'nouveau'} equipment={equipment} onClose={onClose} onSaved={onSaved} />}
    </Modal>
  )
}

function Formulaire({
  equipment: e,
  onClose,
  onSaved,
}: {
  equipment?: Equipment
  onClose: () => void
  onSaved: (message: string) => void
}) {
  const { categories, users, reload } = useStore()
  const [f, setF] = useState({
    supplierId: e?.supplierId ?? '',
    name: e?.name ?? '',
    categoryId: e?.categoryId ?? '',
    brand: e?.brand ?? '',
    model: e?.model ?? '',
    year: e?.year ? String(e.year) : '',
    hours: e ? String(e.hours) : '',
    location: e?.location ?? '',
    pricePerDay: e?.pricePerDay ? String(e.pricePerDay) : '',
    priceFloor: '',
    declaredCondition: e?.declaredCondition ?? '',
    available: e?.available ?? true,
    withOperator: e?.withOperator ?? false,
    description: e?.description ?? '',
    power: e?.power ?? '',
    operatingWeight: e?.operatingWeight ?? '',
    bucketCapacity: e?.bucketCapacity ?? '',
    dimensions: e?.dimensions ?? '',
    otherSpecs: e?.otherSpecs ?? '',
    photos: e?.photos ?? [],
    documents: e?.documents ?? [],
  })
  // Création par l'administration seulement.
  const [offre, setOffre] = useState<'LOUER' | 'VENDRE' | 'LES_DEUX'>('LOUER')
  const [niveau, setNiveau] = useState<Level | ''>('')
  const [prixVente, setPrixVente] = useState('')
  const [etat, setEtat] = useState('OCCASION')
  const [negociable, setNegociable] = useState(true)
  const aLouer = Boolean(e) || offre !== 'VENDRE'
  const aVendre = !e && offre !== 'LOUER'
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const set = <K extends keyof typeof f>(k: K, v: (typeof f)[K]) => setF((x) => ({ ...x, [k]: v }))
  const fournisseurs = users.filter((u) => u.role === 'SUPPLIER')

  const save = async (ev: FormEvent) => {
    ev.preventDefault()
    const prix = Number(f.pricePerDay)
    const plancher = Number(f.priceFloor)
    if (!e && !niveau) {
      setError('Choisissez le niveau : Basique, Silver ou Gold.')
      return
    }
    if (aVendre && !(Number(prixVente) > 0)) {
      setError('Le prix de vente doit être supérieur à zéro.')
      return
    }
    if (aLouer && f.priceFloor && plancher > prix) {
      setError('Le prix minimum ne peut pas dépasser le prix affiché.')
      return
    }
    setBusy(true)
    setError(null)
    try {
      const { priceFloor, year, hours, pricePerDay, ...reste } = f
      const corps = { ...reste, year: year ? Number(year) : null, hours: Number(hours), pricePerDay: Number(pricePerDay) }
      const poser = (id: string) => (priceFloor ? apiPost(`/equipment/${id}/price-floor`, { amount: plancher }) : null)
      if (e) {
        // Le serveur refuse un plancher au-dessus du prix : on pose d'abord
        // celui des deux qui descend.
        const planchePremier = plancher <= e.pricePerDay
        if (planchePremier) await poser(e.id)
        await apiPut(`/equipment/${e.id}`, corps)
        if (!planchePremier) await poser(e.id)
      } else {
        const { supplierId, ...fiche } = corps
        await apiPost('/admin/engins', {
          fiche,
          proprietaireId: supplierId,
          niveau,
          aLouer,
          prixMinimum: aLouer && priceFloor ? plancher : null,
          aVendre,
          prixVente: aVendre ? Number(prixVente) : null,
          etat,
          negociable,
        })
      }
      await reload()
      onSaved(e ? 'Fiche mise à jour.' : aLouer && aVendre ? 'Engin en ligne au catalogue et sur Volta Market.' : aVendre ? 'Engin en vente sur Volta Market.' : 'Engin en ligne au catalogue.')
      onClose()
    } catch (err) {
      setError(errorMessage(err, 'La fiche n’a pas pu être enregistrée.'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form onSubmit={(ev) => void save(ev)} className="space-y-4">
      {!e && (
        <>
          <div role="group" aria-label="Offre" className="grid grid-cols-3 gap-2">
            {([['LOUER', 'À louer'], ['VENDRE', 'À vendre'], ['LES_DEUX', 'Les deux']] as const).map(([v, l]) => (
              <button
                key={v}
                type="button"
                aria-pressed={offre === v}
                onClick={() => setOffre(v)}
                className={`rounded-lg border-2 px-3 py-2.5 text-sm font-bold transition ${
                  offre === v ? 'border-btp-500 bg-btp-50 text-btp-700' : 'border-slate-200 text-acier-900 hover:border-slate-300'
                }`}
              >
                {l}
              </button>
            ))}
          </div>
          <NiveauSelect value={niveau} onChange={setNiveau} />
          <SelectField
            name="ef-proprietaire"
            label="Propriétaire"
            placeholder="VOLTA"
            help="Laissez VOLTA pour un engin à vous, ou choisissez le fournisseur."
            value={f.supplierId}
            onChange={(v) => set('supplierId', v)}
            options={fournisseurs.map((u) => ({ value: u.id, label: u.company || u.name }))}
          />
        </>
      )}
      <TextField name="ef-nom" label="Nom de l’engin" required value={f.name} onChange={(v) => set('name', v)} />
      <div className="grid gap-4 sm:grid-cols-2">
        <SelectField name="ef-categorie" label="Catégorie" required value={f.categoryId} onChange={(v) => setF((x) => prixApresCategorie(x, v))} options={categories.map((c) => ({ value: c.id, label: c.name }))} />
        <TextField name="ef-marque" label="Marque" required value={f.brand} onChange={(v) => set('brand', v)} />
        <TextField name="ef-modele" label="Modèle" required value={f.model} onChange={(v) => set('model', v)} />
        <TextField name="ef-annee" label="Année" type="number" value={f.year} onChange={(v) => set('year', v)} />
        <TextField name="ef-heures" label="Heures compteur" type="number" required value={f.hours} onChange={(v) => set('hours', v)} />
        <VilleField name="ef-lieu" label="Localisation" required value={f.location} onChange={(v) => set('location', v)} />
        {aVendre && (
          <>
            <TextField name="ef-vente" label="Prix de vente (FCFA)" type="number" required value={prixVente} onChange={setPrixVente} />
            <SelectField name="ef-etat-vente" label="Neuf ou occasion" required value={etat} onChange={setEtat} options={[{ value: 'OCCASION', label: 'Occasion' }, { value: 'NEUF', label: 'Neuf' }]} />
          </>
        )}
        {aLouer && (
          <>
        <TextField name="ef-prix" label={`Prix affiché / ${uniteDuPrix(f.categoryId)} (FCFA)`} type="number" required value={f.pricePerDay} onChange={(v) => set('pricePerDay', v)} help={estPorteChar(f.categoryId) ? 'Le client paie ce prix × ses kilomètres, avec un minimum de 250 000 FCFA hors d’Abidjan.' : undefined} />
        <TextField
          name="ef-plancher"
          label={`Prix minimum / ${uniteDuPrix(f.categoryId)} (FCFA)`}
          type="number"
          required={!e}
          help={e ? 'Vide : l’ancien reste. Jamais montré au client.' : 'Jamais montré au client.'}
          value={f.priceFloor}
          onChange={(v) => set('priceFloor', v)}
        />
          </>
        )}
        <SelectField
          name="ef-etat"
          label="État déclaré"
          placeholder="Non précisé"
          value={f.declaredCondition}
          onChange={(v) => set('declaredCondition', v)}
          options={['Très bon état', 'Bon état', 'État moyen'].map((v) => ({ value: v, label: v }))}
        />
        <TextField name="ef-puissance" label="Puissance" value={f.power} onChange={(v) => set('power', v)} />
        <TextField name="ef-poids" label="Poids opérationnel" value={f.operatingWeight} onChange={(v) => set('operatingWeight', v)} />
        <TextField name="ef-godet" label="Capacité du godet" value={f.bucketCapacity} onChange={(v) => set('bucketCapacity', v)} />
        <TextField name="ef-dimensions" label="Dimensions" value={f.dimensions} onChange={(v) => set('dimensions', v)} />
      </div>
      <TextAreaField name="ef-options" label="Équipements et options" rows={2} value={f.otherSpecs} onChange={(v) => set('otherSpecs', v)} help="Une option par ligne." />
      <TextAreaField name="ef-description" label="Description" rows={3} value={f.description} onChange={(v) => set('description', v)} />
      <div className="grid gap-3 sm:grid-cols-2">
        <CheckboxField name="ef-dispo" label="Disponible" value={f.available ? 'oui' : ''} onChange={(v) => set('available', v === 'oui')} />
        <CheckboxField name="ef-operateur" label="Avec opérateur" value={f.withOperator ? 'oui' : ''} onChange={(v) => set('withOperator', v === 'oui')} />
      </div>
      {aVendre && (
        <CheckboxField name="ef-negociable" label="Prix de vente négociable" value={negociable ? 'oui' : ''} onChange={(v) => setNegociable(v === 'oui')} />
      )}
      <PhotoUploader value={f.photos} onChange={(v) => set('photos', v)} />
      <DocumentUploader value={f.documents} onChange={(v) => set('documents', v)} />
      <ErrorNote>{error}</ErrorNote>
      <div className="flex flex-col-reverse gap-2 border-t border-slate-100 pt-4 sm:flex-row sm:justify-end">
        <Button type="button" tone="secondary" onClick={onClose}>Annuler</Button>
        <Button type="submit" disabled={busy}>{busy ? 'Enregistrement…' : e ? 'Enregistrer' : 'Mettre en ligne'}</Button>
      </div>
    </form>
  )
}
