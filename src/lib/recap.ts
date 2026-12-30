import { libelleClient } from './etapes'
import { etatCommande, type MyRequestView } from '../services/requests'
import type { PurchaseRequest } from '../store/types'

/** Un devis ou une commande du client, qu'il vienne d'une demande ou de Volta Market. */
export interface LigneRecap {
  id: string
  reference: string
  objet: string
  date: string
  montant: number | null
  etat: string
  classe: string
  commande: boolean
  /** Le dossier attend une réponse du client. */
  aRepondre: boolean
  /** Le bon de commande attend sa signature. */
  aSigner: boolean
  fini: boolean
  terminee: boolean
  annulee: boolean
  lien: string
  demande?: MyRequestView
}

const ATTENTE = { etat: 'En attente du prix', classe: 'bg-amber-50 text-amber-800' }
const A_ACCEPTER = { etat: 'Prix à accepter', classe: 'bg-btp-50 text-btp-700' }
const CLOTURE = { etat: 'Clôturé', classe: 'bg-slate-100 text-slate-700' }

function deDemande(r: MyRequestView): LigneRecap {
  const commande = Boolean(r.orderedAt)
  const etatC = etatCommande(r)
  const aRepondre =
    !commande && (r.status === 'QUOTE_SENT' || r.status === 'VALIDATED' || r.status === 'MATCHED')
  return {
    id: r.id,
    reference: r.reference,
    objet: r.subject,
    date: r.orderedAt ?? r.createdAt,
    montant: r.pricing?.total ?? r.offerAmount ?? null,
    ...(commande
      ? { etat: etatC.libelle, classe: etatC.classe }
      : r.status === 'QUOTE_SENT'
        ? A_ACCEPTER
        : aRepondre
          ? { etat: 'Accepté, à commander', classe: 'bg-btp-50 text-btp-700' }
          : r.status === 'MISSION' || r.status === 'DONE'
            ? { etat: etatC.libelle, classe: etatC.classe }
            : r.status === 'CLOSED'
              ? { ...CLOTURE, etat: r.statusBeforeClosing ? libelleClient(r) : CLOTURE.etat }
              : ATTENTE),
    // Une prestation démarrée est une commande, même d'avant le bon de commande.
    commande: commande || r.status === 'MISSION' || r.status === 'DONE',
    aRepondre,
    aSigner: commande && !r.clientSignedAt && r.status !== 'CLOSED' && r.status !== 'DONE',
    fini: r.status === 'DONE' || r.status === 'CLOSED',
    terminee: r.status === 'DONE',
    annulee: r.status === 'CLOSED',
    lien: '/client/demandes',
    demande: r,
  }
}

function deAchat(p: PurchaseRequest): LigneRecap {
  const commande = p.status === 'VALIDATED' || p.status === 'SOLD' || p.status === 'DELIVERED'
  const aRepondre = (p.status === 'OFFER' || p.status === 'NEGOTIATION') && p.offerAmount != null
  return {
    id: p.id,
    reference: p.reference,
    objet: p.listingTitle || 'Achat Volta Market',
    date: p.createdAt,
    montant: p.offerAmount,
    ...(p.status === 'DELIVERED'
      ? { etat: 'Livrée', classe: 'bg-slate-100 text-slate-700' }
      : commande
        ? { etat: 'Confirmée', classe: 'bg-emerald-50 text-emerald-700' }
        : aRepondre
          ? A_ACCEPTER
          : p.status === 'CLOSED'
            ? CLOTURE
            : ATTENTE),
    commande,
    aRepondre,
    aSigner: false,
    fini: p.status === 'DELIVERED' || p.status === 'CLOSED',
    terminee: p.status === 'DELIVERED',
    annulee: p.status === 'CLOSED',
    lien: '/client/achats',
  }
}

/** Tous les dossiers du client, ceux qui attendent sa réponse d'abord, puis les plus récents. */
export function lignesRecap(demandes: MyRequestView[], achats: PurchaseRequest[]): LigneRecap[] {
  // Une candidature se suit dans « Mes demandes » : ce n'est ni un devis ni une commande.
  const chiffrees = demandes.filter((d) => d.intent !== 'JOIN_TECHNICAL_TEAM')
  return [...chiffrees.map(deDemande), ...achats.map(deAchat)].sort(
    (a, b) => Number(b.aRepondre) - Number(a.aRepondre) || b.date.localeCompare(a.date),
  )
}
