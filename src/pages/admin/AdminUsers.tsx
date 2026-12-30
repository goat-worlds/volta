import VilleInput from '../../components/VilleInput'
import { useState } from 'react'
import { useLocation, useSearchParams } from 'react-router-dom'
import { Ban, Copy, Pencil, RotateCcw, Trash2, UserPlus } from 'lucide-react'
import { useStore, type UserInput } from '../../store/StoreContext'
import { Button, Card, Modal, PageTitle } from '../../components/ui'
import ConfirmModal, { type Confirmation } from '../../components/ConfirmModal'
import { motDePasseSimple } from '../../lib/motDePasse'
import { apiDelete, apiPost, errorMessage } from '../../store/api'
import { useToast } from '../../components/feedback/Toaster'
import type { Role, User } from '../../store/types'

/**
 * Comptes de la plateforme.
 *
 * La page ne faisait que lister : créer un fournisseur ou corriger un rôle
 * imposait de passer par la base. L'administration dispose maintenant des deux
 * opérations, contre les mêmes endpoints que le reste de l'application.
 */

const ROLE_STYLE: Record<Role, string> = {
  ADMIN: 'bg-slate-900 text-white',
  SUPPLIER: 'bg-amber-100 text-amber-800',
  TECHNICAL: 'bg-sky-100 text-sky-800',
  CLIENT: 'bg-slate-100 text-slate-700',
}

const ROLE_LABEL: Record<Role, string> = {
  ADMIN: 'Administration',
  SUPPLIER: 'Fournisseur',
  TECHNICAL: 'Équipe technique',
  CLIENT: 'Client',
}

const EMPTY: UserInput = { name: '', email: '', phone: '', role: 'CLIENT', company: '', city: '', password: '' }

const nouveauTechnicien = (): UserInput => ({ ...EMPTY, role: 'TECHNICAL', password: motDePasseSimple() })

/** Ce qu'une candidature acceptée transmet : la fiche à ouvrir, déjà remplie. */
export interface FicheCompte {
  id?: string
  form: Partial<UserInput>
}

export default function AdminUsers() {
  const { users, currentUser, createUser, updateUser, reload } = useStore()
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null)
  const [search, setSearch] = useState('')
  const [role, setRole] = useState<Role | ''>('')

  // `null` ferme la fenêtre ; un objet sans id est une création.
  // La page Vérifications y mène pour ouvrir un compte technicien (?nouveau=TECHNICAL).
  const [params, setParams] = useSearchParams()
  // Passée par l'état de navigation : un e-mail n'a rien à faire dans une adresse.
  const fiche = (useLocation().state as { fiche?: FicheCompte } | null)?.fiche
  const [editing, setEditing] = useState<{ id?: string; form: UserInput } | null>(() => {
    if (fiche?.id) return { id: fiche.id, form: { ...EMPTY, ...fiche.form, password: undefined } }
    if (fiche) return { form: { ...nouveauTechnicien(), ...fiche.form } }
    return params.get('nouveau') === 'TECHNICAL' ? { form: nouveauTechnicien() } : null
  }
  )
  const fermer = () => {
    setEditing(null)
    if (params.has('nouveau') || fiche) setParams({}, { replace: true })
  }
  const [busy, setBusy] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)
  const toast = useToast()

  const showToast = (m: string) => toast.success(m)

  const openCreate = () => {
    setEditing({ form: { ...EMPTY } })
    setFormError(null)
  }

  const openTechnicien = () => {
    setEditing({ form: nouveauTechnicien() })
    setFormError(null)
  }

  const openEdit = (u: User) => {
    // Le mot de passe reste vide en modification : on ne le relit jamais, et un
    // champ prérempli laisserait croire qu'on peut le consulter.
    setEditing({
      id: u.id,
      form: { name: u.name, email: u.email, phone: u.phone, role: u.role, company: u.company, city: u.city },
    })
    setFormError(null)
  }

  const save = async () => {
    if (!editing) return
    setBusy(true)
    setFormError(null)
    try {
      if (editing.id) {
        await updateUser(editing.id, editing.form)
        showToast('Compte mis à jour.')
      } else {
        await createUser(editing.form)
        showToast(editing.form.role === 'TECHNICAL' ? 'Compte créé. Le technicien est prévenu par e-mail.' : 'Compte créé.')
      }
      fermer()
    } catch (err) {
      setFormError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  /** L'action, puis la liste à jour ; un refus dit sa raison. */
  const agir = async (action: () => Promise<unknown>, ok: string) => {
    try {
      await action()
      await reload()
      toast.success(ok)
    } catch (err) {
      toast.fromError(err, 'Action refusée')
      throw err
    }
  }

  const suspendre = (u: User) =>
    setConfirmation({
      title: `Suspendre ${u.name}`,
      message:
        u.role === 'TECHNICAL' || u.role === 'ADMIN'
          ? 'Ce compte ne pourra plus se connecter. Son historique est conservé et vous pourrez le réactiver.'
          : 'Ce compte ne pourra plus s’engager sur VOLTA. Son historique est conservé et vous pourrez le réactiver.',
      confirmLabel: 'Suspendre',
      reason: { label: 'Motif (transmis au titulaire du compte)' },
      action: (motif) => agir(() => apiPost(`/admin/companies/${u.id}/revoke`, { motif }), 'Compte suspendu'),
    })

  const supprimer = (u: User) =>
    setConfirmation({
      title: `Supprimer ${u.name}`,
      message: 'Le compte est effacé définitivement. Un compte qui a déjà un historique ne se supprime pas : suspendez-le.',
      confirmLabel: 'Supprimer',
      action: () => agir(() => apiDelete(`/users/${u.id}`), 'Compte supprimé'),
    })

  const terme = search.trim().toLowerCase()
  const visibles = users.filter(
    (u) =>
      (!role || u.role === role) &&
      (!terme || [u.name, u.company, u.email, u.phone].some((v) => v?.toLowerCase().includes(terme))),
  )

  const set = (patch: Partial<UserInput>) =>
    setEditing((e) => (e ? { ...e, form: { ...e.form, ...patch } } : e))

  const field = 'w-full rounded-lg border border-slate-300 p-2 text-sm focus:border-amber-500 focus:outline-none'
  const label = 'mb-1 block text-xs font-medium text-slate-500'

  const counts = (['SUPPLIER', 'TECHNICAL', 'CLIENT', 'ADMIN'] as Role[])
    .map((r) => ({ role: r, n: users.filter((u) => u.role === r).length }))
    .filter((c) => c.n > 0)

  return (
    <div>
      <PageTitle
        title="Utilisateurs"
        subtitle={
          counts.length
            ? counts.map((c) => `${c.n} ${ROLE_LABEL[c.role].toLowerCase()}`).join(' · ')
            : 'Comptes de la plateforme VOLTA.'
        }
        actions={
          <div className="flex flex-wrap gap-2">
            <button
              onClick={openTechnicien}
              className="inline-flex items-center gap-2 rounded-lg border border-slate-300 bg-white px-4 py-2 text-sm font-semibold text-acier-900 transition hover:border-btp-400"
            >
              <UserPlus size={15} />
              Nouveau technicien
            </button>
            <button
              onClick={openCreate}
              className="inline-flex items-center gap-2 rounded-lg bg-amber-400 px-4 py-2 text-sm font-semibold text-slate-900 transition hover:bg-amber-500"
            >
              <UserPlus size={15} />
              Nouveau compte
            </button>
          </div>
        }
      />

      <div className="mb-4 grid gap-3 sm:grid-cols-[1fr_14rem]">
        <input
          type="search"
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          placeholder="Nom, société, e-mail ou téléphone"
          aria-label="Rechercher un compte"
          className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2.5 text-sm"
        />
        <select value={role} onChange={(e) => setRole(e.target.value as Role | '')} aria-label="Filtrer par rôle" className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2.5 text-sm">
          <option value="">Tous les rôles</option>
          {(Object.keys(ROLE_LABEL) as Role[]).map((r) => (
            <option key={r} value={r}>{ROLE_LABEL[r]}</option>
          ))}
        </select>
      </div>

      <Card className="overflow-x-auto">
        <table className="volta-table w-full text-sm">
          <thead className="border-b border-slate-200 bg-slate-50 text-left text-xs uppercase text-slate-500">
            <tr>
              <th className="px-4 py-3">Nom</th>
              <th className="px-4 py-3">Société</th>
              <th className="px-4 py-3">Rôle</th>
              <th className="px-4 py-3">Email</th>
              <th className="px-4 py-3">Téléphone</th>
              <th className="px-4 py-3">Ville</th>
              <th className="px-4 py-3"></th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {visibles.map((u) => (
              <tr key={u.id} className="hover:bg-slate-50">
                <td data-label="Nom" className="px-4 py-3 font-medium text-slate-900">{u.name}</td>
                <td data-label="Société" className="px-4 py-3 text-slate-600">{u.company || '—'}</td>
                <td data-label="Rôle" className="px-4 py-3">
                  <span className={`rounded-full px-2.5 py-0.5 text-xs font-semibold ${ROLE_STYLE[u.role] ?? 'bg-slate-100 text-slate-600'}`}>
                    {ROLE_LABEL[u.role] ?? u.role}
                  </span>
                  {u.suspendedAt && (
                    <span className="ml-1.5 rounded-full bg-red-100 px-2.5 py-0.5 text-xs font-semibold text-red-700">Suspendu</span>
                  )}
                </td>
                <td data-label="Email" className="px-4 py-3 text-slate-600">{u.email || '—'}</td>
                <td data-label="Téléphone" className="px-4 py-3 text-slate-600">{u.phone || '—'}</td>
                <td data-label="Ville" className="px-4 py-3 text-slate-600">{u.city || '—'}</td>
                <td data-label="" className="px-4 py-3 text-right">
                  <div className="flex flex-wrap justify-end gap-1.5">
                    <Button size="sm" tone="secondary" onClick={() => openEdit(u)}>
                      <Pencil size={13} /> Modifier
                    </Button>
                    {u.id !== currentUser?.id && (
                      <>
                        {u.suspendedAt ? (
                          <Button size="sm" tone="secondary" onClick={() => void agir(() => apiPost(`/admin/companies/${u.id}/restore`), 'Compte réactivé').catch(() => {})}>
                            <RotateCcw size={13} /> Réactiver
                          </Button>
                        ) : (
                          <Button size="sm" tone="secondary" onClick={() => suspendre(u)}>
                            <Ban size={13} /> Suspendre
                          </Button>
                        )}
                        <Button size="sm" tone="ghost" onClick={() => supprimer(u)}>
                          <Trash2 size={13} /> Supprimer
                        </Button>
                      </>
                    )}
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>

      <Modal
        open={editing !== null}
        onClose={fermer}
        title={editing?.id ? 'Modifier le compte' : 'Nouveau compte'}
      >
        {editing && (
          <div className="grid gap-4">
            <div className="grid gap-4 sm:grid-cols-2">
              <div>
                <label className={label} htmlFor="compte-0">Nom complet</label>
                <input id="compte-0" className={field} value={editing.form.name ?? ''} onChange={(e) => set({ name: e.target.value })} />
              </div>
              <div>
                <label className={label} htmlFor="compte-1">Rôle</label>
                <select
                  id="compte-1"
                  className={field}
                  disabled={editing.id === currentUser?.id}
                  value={editing.form.role ?? 'CLIENT'}
                  onChange={(e) => set({ role: e.target.value as Role })}
                >
                  {(Object.keys(ROLE_LABEL) as Role[]).map((r) => (
                    <option key={r} value={r}>
                      {ROLE_LABEL[r]}
                    </option>
                  ))}
                </select>
              </div>
            </div>

            <div>
              <label className={label} htmlFor="compte-2">Société / structure</label>
              <input id="compte-2" className={field} value={editing.form.company ?? ''} onChange={(e) => set({ company: e.target.value })} />
            </div>

            <div className="grid gap-4 sm:grid-cols-2">
              <div>
                <label className={label} htmlFor="compte-3">Email</label>
                <input id="compte-3" type="email" className={field} value={editing.form.email ?? ''} onChange={(e) => set({ email: e.target.value })} />
              </div>
              <div>
                <label className={label} htmlFor="compte-4">Téléphone</label>
                <input id="compte-4" type="tel" className={field} value={editing.form.phone ?? ''} onChange={(e) => set({ phone: e.target.value })} />
              </div>
            </div>

            <div className="grid gap-4 sm:grid-cols-2">
              <div>
                <label className={label} htmlFor="compte-ville">Ville</label>
                <VilleInput id="compte-ville" className={field} value={editing.form.city ?? ''} onChange={(city) => set({ city })} />
              </div>
              {!editing.id && (
                <div>
                  <label className={label} htmlFor="compte-5">Mot de passe initial</label>
                  <div className="flex gap-2">
                    <input
                      id="compte-5"
                      autoComplete="off"
                      type="text"
                      minLength={8}
                      className={`${field} font-mono`}
                      placeholder="8 caractères minimum"
                      value={editing.form.password ?? ''}
                      onChange={(e) => set({ password: e.target.value })}
                    />
                    <button
                      type="button"
                      aria-label="Copier l’e-mail et le mot de passe"
                      onClick={() =>
                        void navigator.clipboard
                          ?.writeText(`${editing.form.email ?? ''} / ${editing.form.password ?? ''}`)
                          .then(() => showToast('Identifiants copiés.'))
                      }
                      className="shrink-0 rounded-lg border border-slate-300 px-3 text-slate-600 hover:bg-slate-50"
                    >
                      <Copy size={15} />
                    </button>
                  </div>
                  <p className="mt-1 text-xs text-slate-500">
                    À remettre à la personne : il n’est plus affiché ensuite. Elle le change dans son compte.
                  </p>
                </div>
              )}
            </div>

            {editing.id && fiche?.id === editing.id && (
              <p className="rounded-lg bg-sky-50 px-3 py-2 text-sm text-sky-900">
                Ce compte existe déjà : enregistrez pour le confirmer en « Équipe technique ». La personne garde son mot de
                passe ; si elle l’a oublié, « Mot de passe oublié » sur la page de connexion.
              </p>
            )}

            {formError && <p className="text-sm text-red-600">{formError}</p>}

            <div className="flex justify-end gap-2">
              <button
                onClick={fermer}
                className="rounded-lg border border-slate-300 px-4 py-2 text-sm font-semibold text-slate-700 hover:bg-slate-50"
              >
                Annuler
              </button>
              <button
                disabled={busy}
                onClick={() => void save()}
                className="rounded-lg bg-amber-400 px-5 py-2 text-sm font-semibold text-slate-900 transition hover:bg-amber-500 disabled:opacity-60"
              >
                {busy ? 'Enregistrement…' : editing.id ? 'Enregistrer' : 'Créer le compte'}
              </button>
            </div>
          </div>
        )}
      </Modal>
      <ConfirmModal confirmation={confirmation} onClose={() => setConfirmation(null)} />
    </div>
  )
}
