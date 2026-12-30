import { useState } from 'react'
import { useLiveResource } from '../../store/useLiveResource'
import { Card } from '../ui'
import { Barres, CarteGraphique } from '../charts/Graphiques'
import { REQUEST_FLOW, REQUEST_STATUS_LABELS } from '../../types/domain'
import {
  ANOMALY_STATUS, LISTING_STATUS, OPPORTUNITY_STAGE, PURCHASE_STAGE, RENTAL_STATUS, STATUS_LABELS, type StatusStyle,
} from '../../lib/statuses'
import type { AuditEvent } from '../../store/types'

type Libelles = Record<string, string>
const libelles = (d: Record<string, StatusStyle>): Libelles =>
  Object.fromEntries(Object.entries(d).map(([k, v]) => [k, v.label]))

interface Entite {
  nom: string
  /** L'adresse de la liste complète, dont chaque élément porte son statut. */
  chemin: string
  champ?: 'stage'
  statuts: Libelles
  /** Types d'objet du journal d'audit, et préfixe de leurs actions. */
  types: string[]
  prefixe: string
  /** Changements dont le nom d'action n'est pas « préfixe + statut ». */
  actions?: Libelles
}

const ENTITES: Entite[] = [
  {
    nom: 'Demandes',
    chemin: '/admin/requests',
    statuts: Object.fromEntries(REQUEST_FLOW.map((s) => [s, REQUEST_STATUS_LABELS[s]])),
    types: ['REQUEST'],
    prefixe: 'REQUEST_',
    actions: {
      REQUEST_HANDLED: 'Prise en charge',
      REQUEST_TRANSMITTED: 'Transmise au fournisseur',
      REQUEST_ORDER_TRANSMITTED: 'Commande transmise au fournisseur',
      REQUEST_SUPPLIER_ACCEPTED: 'Acceptée par le fournisseur',
      REQUEST_SUPPLIER_REFUSED: 'Refusée par le fournisseur',
      REQUEST_ORDERED: 'Commande passée',
      REQUEST_ORDER_ACCEPTED: 'Commande acceptée par VOLTA',
    },
  },
  {
    nom: 'Locations', chemin: '/rental-requests', statuts: libelles(RENTAL_STATUS),
    types: ['RENTAL', 'RENTAL_REQUEST'], prefixe: 'RENTAL_',
    actions: { RENTAL_OPENED: 'Ouverte', RENTAL_REQUESTED: 'Nouvelle', RENTAL_STARTED: 'En cours' },
  },
  {
    nom: 'Volta Market', chemin: '/market/requests', statuts: libelles(PURCHASE_STAGE),
    types: ['PURCHASE'], prefixe: 'PURCHASE_', actions: { PURCHASE_REQUESTED: 'Demande reçue' },
  },
  {
    nom: 'Annonces', chemin: '/market/listings/mine', statuts: libelles(LISTING_STATUS),
    types: ['LISTING'], prefixe: 'LISTING_',
    actions: { LISTING_CREATED: 'Brouillon', LISTING_WITHDRAWN_DELIVERY_FAILURES: 'Retirée' },
  },
  {
    nom: 'Engins', chemin: '/equipment', statuts: STATUS_LABELS, types: ['EQUIPMENT'], prefixe: 'EQUIPMENT_',
    actions: {
      EQUIPMENT_CREATED: 'Brouillon', EQUIPMENT_QUALIFIED: 'Référencé', CORRECTIONS_REQUESTED: 'Corrections demandées',
    },
  },
  {
    nom: 'Vérifications', chemin: '/inspections',
    statuts: { ASSIGNED: 'Confiée au technicien', IN_PROGRESS: 'En cours', DONE: 'Terminée', CANCELLED: 'Annulée' },
    types: ['INSPECTION'], prefixe: 'INSPECTION_',
    actions: {
      INSPECTION_REASSIGNED: 'Confiée à un autre technicien', INSPECTION_STARTED: 'En cours', REPORT_SUBMITTED: 'Rapport transmis',
    },
  },
  {
    nom: 'Anomalies', chemin: '/anomalies', statuts: libelles(ANOMALY_STATUS),
    types: ['ANOMALY'], prefixe: 'ANOMALY_', actions: { ANOMALY_OPENED: 'Ouverte' },
  },
  {
    nom: 'Opportunités', chemin: '/opportunities', champ: 'stage', statuts: libelles(OPPORTUNITY_STAGE),
    types: ['OPPORTUNITY'], prefixe: 'OPPORTUNITY_', actions: { OPPORTUNITY_CREATED: 'Nouvelle' },
  },
]

function libelleAction(e: Entite, action: string): string | undefined {
  return e.actions?.[action] ?? (action.startsWith(e.prefixe) ? e.statuts[action.slice(e.prefixe.length)] : undefined)
}

function quand(iso: string): string {
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString('fr-FR', { dateStyle: 'short', timeStyle: 'short' })
}

/** Combien de dossiers dans chaque statut, entité par entité, tenu à jour sans recharger. */
export default function StatutsEnDirect() {
  const [choix, setChoix] = useState(0)
  return (
    <section>
      <h2 className="mt-10 text-lg font-bold text-acier-900">Statuts en direct</h2>
      <p className="mt-1 text-sm text-slate-500">
        Tous les dossiers, quelle que soit la période. Quand un statut change, l’écart (+1, −1) s’affiche pendant une minute.
      </p>
      <div className="my-4 flex flex-wrap gap-2">
        {ENTITES.map((e, i) => (
          <button
            key={e.nom}
            type="button"
            aria-pressed={i === choix}
            onClick={() => setChoix(i)}
            className={`rounded-full px-3.5 py-2 text-xs font-semibold transition ${
              i === choix ? 'bg-acier-900 text-white' : 'bg-white text-slate-600 ring-1 ring-slate-200 hover:bg-slate-50'
            }`}
          >
            {e.nom}
          </button>
        ))}
      </div>
      {/* La clé remonte le bloc : les chiffres d'une entité ne se comparent pas à ceux d'une autre. */}
      <Bloc key={choix} entite={ENTITES[choix]} />
    </section>
  )
}

function Bloc({ entite }: { entite: Entite }) {
  const { data, error } = useLiveResource<Record<string, unknown>[]>(entite.chemin)
  const { data: journal, error: erreurJournal } = useLiveResource<AuditEvent[]>('/audit')

  const parts = Object.entries(entite.statuts).map(([cle, nom]) => ({
    nom,
    valeur: (data ?? []).filter((x) => x[entite.champ ?? 'status'] === cle).length,
  }))
  const presents = new Set((data ?? []).map((x) => x.id))
  const changements = (journal ?? [])
    // Le journal garde tout ; ici, seuls les dossiers encore présents comptent.
    .filter((e) => entite.types.includes(e.entityType) && presents.has(e.entityId) && libelleAction(entite, e.action))
    .sort((a, b) => b.at.localeCompare(a.at))
    .slice(0, 8)

  return (
    <div className="grid gap-5 lg:grid-cols-2">
      {data ? (
        <CarteGraphique titre={`${entite.nom} par statut`} lignes={parts} unite="Nombre" vide="Aucun dossier pour l’instant.">
          <Barres parts={parts} />
        </CarteGraphique>
      ) : (
        <Card className="p-5 text-sm text-slate-500">{error ? 'Ces données n’ont pas pu être lues.' : 'Chargement…'}</Card>
      )}
      <Card className="min-w-0 p-5">
        <h3 className="font-bold text-acier-900">Derniers changements</h3>
        {changements.length === 0 ? (
          <p className="py-10 text-center text-sm text-slate-500">
            {journal ? 'Aucun changement récent.' : erreurJournal ? 'Le journal n’a pas pu être lu.' : 'Chargement…'}
          </p>
        ) : (
          <ul className="mt-3 divide-y divide-slate-100">
            {changements.map((e) => (
              <li key={e.id} className="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-0.5 py-2.5 text-sm">
                <span className="min-w-0">
                  <span className="font-semibold text-acier-900">{libelleAction(entite, e.action)}</span>{' '}
                  <span className="font-mono text-xs text-slate-500">{e.entityReference ?? ''}</span>
                </span>
                <span className="text-xs text-slate-500">
                  {quand(e.at)}{e.actorName ? ` · ${e.actorName}` : ''}
                </span>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </div>
  )
}
