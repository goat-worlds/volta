import { useMemo, useState, type ReactNode } from 'react'
import { BarChart3, Download } from 'lucide-react'
import { useStore } from '../../store/StoreContext'
import { useLiveResource } from '../../store/useLiveResource'
import { Button, Card, EmptyState, PageTitle, fmtPrice } from '../../components/ui'
import { Barres, CarteGraphique, Colonnes } from '../../components/charts/Graphiques'
import { Ecart, useVariations } from '../../components/charts/variations'
import StatutsEnDirect from '../../components/Admin/StatutsEnDirect'
import type { AdminRequestView } from '../../services/requests'
import type { PurchaseRequest, Role } from '../../store/types'
import { ETAPES, aujourdhui, csv, lignesStat, reculer, repartition, serie, type LigneStat } from '../../lib/statistiques'

const PERIODES = [
  { jours: 7, label: '7 jours' },
  { jours: 30, label: '30 jours' },
  { jours: 90, label: '90 jours' },
  { jours: 365, label: '12 mois' },
  { jours: 0, label: 'Tout' },
]

const PROFILS: Record<Role, string> = {
  CLIENT: 'Clients', SUPPLIER: 'Fournisseurs', TECHNICAL: 'Techniciens', ADMIN: 'Administrateurs',
}

const enDemandes = (n: number) => `${n.toLocaleString('fr-FR')} demande${n > 1 ? 's' : ''}`

function bilan(lignes: LigneStat[]) {
  const commandes = lignes.filter((l) => l.commande)
  return {
    demandes: lignes.length,
    commandes: commandes.length,
    montant: commandes.reduce((s, l) => s + l.montant, 0),
    taux: lignes.length ? Math.round((commandes.length / lignes.length) * 100) : null,
  }
}

/** Statistiques de l'activité : une période, et tout ce qui est dessous la suit. */
export default function AdminStats() {
  const { equipment, categories, users } = useStore()
  const { data: demandes, error, loading } = useLiveResource<AdminRequestView[]>('/admin/requests')
  const { data: achats, error: erreurAchats, loading: chargeAchats } = useLiveResource<PurchaseRequest[]>('/market/requests')
  const [jours, setJours] = useState(30)
  const [service, setService] = useState('')

  const toutes = useMemo(() => lignesStat(demandes ?? [], achats ?? []), [demandes, achats])
  const services = useMemo(
    () => [...new Set(toutes.map((l) => l.service))].sort((a, b) => a.localeCompare(b, 'fr')),
    [toutes],
  )

  const fin = aujourdhui()
  const debut = jours ? reculer(fin, jours - 1) : (toutes[toutes.length - 1]?.jour ?? fin)
  const duService = toutes.filter((l) => !service || l.service === service)
  const lignes = duService.filter((l) => l.jour >= debut && l.jour <= fin)
  const maintenant = bilan(lignes)
  const avant = jours
    ? bilan(duService.filter((l) => l.jour < debut && l.jour >= reculer(debut, jours)))
    : null

  const parJour = serie(lignes, debut, fin, () => 1)
  const montants = serie(lignes, debut, fin, (l) => l.montant)
  const enTableau = (points: typeof parJour) => points.map((p) => ({ nom: p.long, valeur: p.valeur }))
  const parService = repartition(lignes.map((l) => l.service))
  const parEtape = ETAPES.map((nom) => ({ nom, valeur: lignes.filter((l) => l.etape === nom).length }))
  const parVille = repartition(lignes.map((l) => l.ville))
  const parEngin = repartition(lignes.map((l) => l.engin).filter(Boolean))
  const parc = repartition(equipment.map((e) => categories.find((c) => c.id === e.categoryId)?.name ?? 'Sans catégorie'))
  const profils = (Object.keys(PROFILS) as Role[]).map((r) => ({
    nom: PROFILS[r], valeur: users.filter((u) => u.role === r).length,
  }))

  // Tant que tout n'est pas chargé, le contexte diffère : l'arrivée des données n'est pas un changement.
  const contexte = `${jours}|${service}|${Boolean(demandes && achats)}`
  const ecarts = useVariations(
    [
      { nom: 'demandes', valeur: maintenant.demandes },
      { nom: 'commandes', valeur: maintenant.commandes },
      { nom: 'montant', valeur: maintenant.montant },
    ],
    contexte,
  )

  const exporter = () => {
    const url = URL.createObjectURL(new Blob([csv(lignes)], { type: 'text/csv;charset=utf-8' }))
    const a = document.createElement('a')
    a.href = url
    a.download = `volta-statistiques-${debut}-au-${fin}.csv`
    a.click()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  }

  const ecart = (n: number | undefined, valeur: number, format: (n: number) => string) => {
    if (n === undefined) return 'depuis le début'
    const d = valeur - n
    const signe = d > 0 ? '+' : d < 0 ? '−' : ''
    return d === 0 ? 'comme la période précédente' : `${signe}${format(Math.abs(d))} sur la période précédente`
  }
  const entier = (n: number) => n.toLocaleString('fr-FR')

  if ((error && !demandes) || (erreurAchats && !achats)) {
    return (
      <EmptyState icon={BarChart3} title="Statistiques indisponibles" subtitle="Le serveur n’a pas renvoyé tous les dossiers. Réessayez dans un instant." />
    )
  }

  return (
    <div>
      <PageTitle
        title="Statistiques"
        subtitle="Calculées sur les demandes du site et les commandes Volta Market."
        actions={
          <Button onClick={exporter} disabled={lignes.length === 0}>
            <Download size={16} aria-hidden /> Exporter (Excel)
          </Button>
        }
      />

      <div className="mb-5 flex flex-wrap items-center gap-2">
        {PERIODES.map((p) => (
          <button
            key={p.jours}
            type="button"
            aria-pressed={jours === p.jours}
            onClick={() => setJours(p.jours)}
            className={`rounded-full px-3.5 py-2 text-xs font-semibold transition ${
              jours === p.jours ? 'bg-acier-900 text-white' : 'bg-white text-slate-600 ring-1 ring-slate-200 hover:bg-slate-50'
            }`}
          >
            {p.label}
          </button>
        ))}
        <select
          aria-label="Service"
          value={service}
          onChange={(e) => setService(e.target.value)}
          className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm text-slate-700"
        >
          <option value="">Tous les services</option>
          {services.map((s) => <option key={s}>{s}</option>)}
        </select>
      </div>

      <div className={loading || chargeAchats ? 'opacity-50' : ''}>
        <div className="grid grid-cols-2 gap-3 md:gap-4 lg:grid-cols-4">
          <Tuile label="Demandes reçues" valeur={entier(maintenant.demandes)} ecart={<Ecart valeur={ecarts.demandes} />} note={ecart(avant?.demandes, maintenant.demandes, entier)} />
          <Tuile label="Commandes" valeur={entier(maintenant.commandes)} ecart={<Ecart valeur={ecarts.commandes} />} note={ecart(avant?.commandes, maintenant.commandes, entier)} />
          <Tuile label="Montant commandé" valeur={fmtPrice(maintenant.montant)} ecart={<Ecart valeur={ecarts.montant} format={fmtPrice} />} note={ecart(avant?.montant, maintenant.montant, fmtPrice)} />
          <Tuile
            label="Demandes devenues commandes"
            valeur={maintenant.taux === null ? '—' : `${maintenant.taux} %`}
            note={`${entier(maintenant.commandes)} sur ${entier(maintenant.demandes)}`}
          />
        </div>

        <div className="mt-6 grid gap-5 lg:grid-cols-2">
          <CarteGraphique titre="Demandes reçues" lignes={enTableau(parJour)} unite="Demandes">
            <Colonnes points={parJour} unite={enDemandes} />
          </CarteGraphique>
          <CarteGraphique
            titre="Montant commandé, en FCFA"
            note="À la date de la demande. Commandes annulées exclues."
            lignes={enTableau(montants)}
            unite="FCFA"
            vide="Aucune commande chiffrée sur cette période."
          >
            <Colonnes points={montants} unite={fmtPrice} />
          </CarteGraphique>
          <CarteGraphique titre="Demandes par service" lignes={parService} unite="Demandes">
            <Barres parts={parService} contexte={contexte} />
          </CarteGraphique>
          <CarteGraphique titre="Où en sont ces demandes" lignes={parEtape} unite="Demandes">
            <Barres parts={parEtape} contexte={contexte} />
          </CarteGraphique>
          <CarteGraphique titre="Demandes par ville" lignes={parVille} unite="Demandes">
            <Barres parts={parVille} contexte={contexte} />
          </CarteGraphique>
          <CarteGraphique titre="Engins les plus demandés" lignes={parEngin} unite="Demandes" vide="Aucun engin précis demandé sur cette période.">
            <Barres parts={parEngin} contexte={contexte} />
          </CarteGraphique>
        </div>
      </div>

      <StatutsEnDirect />

      <h2 className="mb-4 mt-10 text-lg font-bold text-acier-900">La plateforme aujourd’hui</h2>
      <div className="grid gap-5 lg:grid-cols-2">
        <CarteGraphique titre="Engins par catégorie" lignes={parc} unite="Engins" vide="Aucun engin enregistré.">
          <Barres parts={parc} contexte={String(loading)} />
        </CarteGraphique>
        <CarteGraphique titre="Comptes par profil" lignes={profils} unite="Comptes" vide="Aucun compte.">
          <Barres parts={profils} contexte={String(loading)} />
        </CarteGraphique>
      </div>
    </div>
  )
}

function Tuile({ label, valeur, note, ecart }: { label: string; valeur: string; note: string; ecart?: ReactNode }) {
  return (
    <Card className="p-4">
      <p className="text-sm text-slate-600">{label}</p>
      <div className="mt-1 flex flex-wrap items-center gap-2">
        <p className="min-w-0 break-words text-xl font-bold text-acier-900 sm:text-2xl">{valeur}</p>
        {ecart}
      </div>
      <p className="mt-1 text-xs text-slate-500">{note}</p>
    </Card>
  )
}
