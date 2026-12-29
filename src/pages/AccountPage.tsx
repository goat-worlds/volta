import { useState, type FormEvent } from 'react'
import { ShieldCheck, UserRound } from 'lucide-react'
import { Button, Card, PageTitle } from '../components/ui'
import { ErrorNote, PasswordField, textField } from '../components/auth/AuthKit'
import VilleInput from '../components/VilleInput'
import { useToast } from '../components/feedback/Toaster'
import { authMessage, changePassword } from '../services/account'
import { ROLE_LABEL } from '../lib/navigation'
import { useStore } from '../store/StoreContext'
import type { User } from '../store/types'

/**
 * Mon compte, le même écran pour les quatre profils.
 *
 * On l'atteint par son initiale, en haut à droite. L'adresse e-mail se lit mais
 * ne se change pas ici : c'est elle qui reçoit les codes de sécurité.
 */
export default function AccountPage() {
  const { currentUser } = useStore()
  if (!currentUser) return null
  return (
    <div className="max-w-4xl">
      <PageTitle title="Mon compte" subtitle={`${ROLE_LABEL[currentUser.role]} · ${currentUser.email}`} />
      <div className="grid items-start gap-6 lg:grid-cols-2">
        <Coordonnees key={currentUser.id} user={currentUser} />
        <MotDePasse user={currentUser} />
      </div>
    </div>
  )
}

const label = 'mb-1.5 block text-sm font-medium text-papier-700'

function Coordonnees({ user }: { user: User }) {
  const { updateUser, refreshMe } = useStore()
  const toast = useToast()
  const [form, setForm] = useState({
    name: user.name,
    company: user.company ?? '',
    phone: user.phone ?? '',
    city: user.city ?? '',
  })
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const save = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await updateUser(user.id, form)
      await refreshMe()
      toast.success('Coordonnées enregistrées')
    } catch (err) {
      setError(authMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card className="p-5 sm:p-6">
      <h2 className="mb-4 flex items-center gap-2 font-bold text-acier-900">
        <UserRound size={18} aria-hidden /> Mes coordonnées
      </h2>
      <form onSubmit={(e) => void save(e)} className="space-y-4">
        <div>
          <label className={label} htmlFor="cpt-nom">Nom complet</label>
          <input id="cpt-nom" required autoComplete="name" className={textField} value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} />
        </div>
        <div>
          <label className={label} htmlFor="cpt-societe">Société / structure</label>
          <input id="cpt-societe" autoComplete="organization" className={textField} value={form.company} onChange={(e) => setForm({ ...form, company: e.target.value })} />
        </div>
        <div>
          <label className={label} htmlFor="cpt-tel">Téléphone</label>
          <input id="cpt-tel" type="tel" autoComplete="tel" className={textField} value={form.phone} onChange={(e) => setForm({ ...form, phone: e.target.value })} />
        </div>
        <div>
          <label className={label} htmlFor="cpt-ville">Ville</label>
          <VilleInput id="cpt-ville" className={textField} value={form.city} onChange={(city) => setForm((f) => ({ ...f, city }))} />
        </div>
        <ErrorNote>{error}</ErrorNote>
        <Button type="submit" disabled={busy} className="w-full sm:w-auto">
          {busy ? 'Enregistrement…' : 'Enregistrer mes coordonnées'}
        </Button>
      </form>
    </Card>
  )
}

function MotDePasse({ user }: { user: User }) {
  const { openSession } = useStore()
  const toast = useToast()
  const [current, setCurrent] = useState('')
  const [next, setNext] = useState('')
  const [again, setAgain] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const save = async (e: FormEvent) => {
    e.preventDefault()
    if (next !== again) {
      setError('Les deux nouveaux mots de passe sont différents.')
      return
    }
    setBusy(true)
    setError(null)
    try {
      await openSession(await changePassword(current, next))
      setCurrent('')
      setNext('')
      setAgain('')
      toast.success('Mot de passe modifié', 'Vos autres appareils ont été déconnectés.')
    } catch (err) {
      setError(authMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card className="p-5 sm:p-6">
      <h2 className="mb-4 flex items-center gap-2 font-bold text-acier-900">
        <ShieldCheck size={18} aria-hidden /> Mot de passe
      </h2>
      <form onSubmit={(e) => void save(e)} className="space-y-4">
        {/* Le gestionnaire de mots de passe a besoin de savoir quel compte change. */}
        <input type="text" name="username" autoComplete="username" value={user.email} readOnly hidden />
        <PasswordField id="mdp-actuel" label="Mot de passe actuel" value={current} onChange={setCurrent} />
        <PasswordField id="mdp-nouveau" label="Nouveau mot de passe" value={next} onChange={setNext} autoComplete="new-password" gauge avoid={[user.name, user.email]} />
        <PasswordField id="mdp-confirme" label="Confirmer le nouveau mot de passe" value={again} onChange={setAgain} autoComplete="new-password" />
        <ErrorNote>{error}</ErrorNote>
        <Button type="submit" disabled={busy} className="w-full sm:w-auto">
          {busy ? 'Modification…' : 'Changer mon mot de passe'}
        </Button>
      </form>
    </Card>
  )
}
