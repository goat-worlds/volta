import { useMemo, useState } from 'react'
import { useStore } from '../../store/StoreContext'
import type { AdminRequestView } from '../../services/requests'
import { compteEnJours, detailDe, joursDe, lignesDe, totalLigne, type Ligne } from '../../lib/chiffrage'
import { Button, fmtPrice } from '../ui'
import Stepper from '../Stepper'

/**
 * Proposer un prix, depuis ce que la demande dit déjà.
 *
 * Le même écran pour VOLTA et pour le fournisseur : les postes, les quantités,
 * la durée et le prix catalogue sont préremplis, le total se calcule. Il reste
 * à compléter les prix que le catalogue ne connaît pas.
 */
export default function ProposerPrix({
  request, busy, onEnvoyer, onAnnuler,
}: {
  request: AdminRequestView
  busy: boolean
  onEnvoyer: (montant: number, detail: string) => void
  onAnnuler?: () => void
}) {
  const { equipment, categories } = useStore()
  const [lignes, setLignes] = useState<Ligne[]>(() => lignesDe(request, equipment, categories))
  const [jours, setJours] = useState(() => String(joursDe(request.payload)))
  const [frais, setFrais] = useState('')

  const j = Math.max(1, Number(jours) || 1)
  const total = useMemo(
    () => lignes.reduce((s, l) => s + totalLigne(l, j), 0) + (Number(frais) || 0),
    [lignes, j, frais],
  )
  const manque = lignes.some((l) => !l.facultative && Number(l.quantite) > 0 && (!(Number(l.prix) > 0) || (l.unite === 'km' && !(Number(l.km) > 0))))
  const modifier = (i: number, maj: Partial<Ligne>) =>
    setLignes((ls) => ls.map((l, k) => (k === i ? { ...l, ...maj } : l)))
  const titre = 'mb-1 block text-xs font-medium text-slate-500'

  return (
    <div className="mt-3 space-y-3 rounded-lg border border-slate-200 p-3">
      {lignes.map((l, i) => (
        <div key={i} className="rounded-lg bg-slate-50 p-3">
          <div className="flex flex-wrap justify-between gap-2 text-sm">
            <span className="font-semibold text-acier-900">{l.label}</span>
            <span className="font-semibold text-acier-900">{fmtPrice(totalLigne(l, j))}</span>
          </div>
          <div className="mt-2 grid gap-3 sm:grid-cols-2">
            {l.unite !== 'forfait' && (
              <div>
                <span className={titre}>Quantité (0 = non fourni)</span>
                <Stepper label={`quantité, ${l.label}`} min={0} max={999} value={l.quantite} onChange={(quantite) => modifier(i, { quantite })} />
              </div>
            )}
            <div>
              <span className={titre}>
                {l.unite === 'forfait' ? 'Montant (FCFA)' : `Prix par ${l.unite} (FCFA)`}
                {l.facultative && ' — facultatif'}
              </span>
              <Stepper label={`prix, ${l.label}`} min={0} max={9_999_999_999} step={1000} value={l.prix} onChange={(prix) => modifier(i, { prix, source: undefined })} />
              {l.unite === 'km' && (
                <div className="mt-3">
                  <span className={titre}>Kilomètres du trajet</span>
                  <Stepper label={`kilomètres, ${l.label}`} max={5000} step={10} value={l.km ?? ''} onChange={(km) => modifier(i, { km })} />
                  <p className="mt-1 text-xs text-slate-500">Minimum 250 000 FCFA hors d’Abidjan.</p>
                </div>
              )}
              {l.source && <p className="mt-1 text-xs text-emerald-700">{l.source}</p>}
            </div>
          </div>
        </div>
      ))}

      <div className="grid gap-3 sm:grid-cols-2">
        {lignes.some(compteEnJours) && (
          <div>
            <span className={titre}>Durée (jours{lignes.some((l) => l.unite === 'heure') ? ', 8 h par jour' : ''})</span>
            <Stepper label="durée en jours" max={3650} value={jours} onChange={setJours} />
          </div>
        )}
        <div>
          <span className={titre}>
            Transport et autres frais{request.payload.needsTransport ? ' — transport demandé par le client' : ' (facultatif)'}
          </span>
          <Stepper label="transport et autres frais" min={0} max={9_999_999_999} step={1000} value={frais} onChange={setFrais} />
        </div>
      </div>

      <div className="flex items-center justify-between rounded-lg bg-btp-50 px-3 py-2">
        <span className="text-sm font-semibold text-acier-900">Total proposé au client</span>
        <span className="text-lg font-bold text-btp-700" data-testid="total-propose">{fmtPrice(total)}</span>
      </div>
      {manque && <p className="text-xs text-amber-800">Indiquez le prix (et les kilomètres) de chaque ligne, ou mettez sa quantité à 0.</p>}

      <div className="flex justify-end gap-2">
        {onAnnuler && (
          <Button size="sm" tone="secondary" onClick={onAnnuler} disabled={busy}>Annuler</Button>
        )}
        <Button size="sm" disabled={busy || manque || total <= 0} onClick={() => onEnvoyer(Math.round(total), detailDe(lignes, j, Number(frais) || 0))}>
          {busy ? 'Envoi…' : 'Envoyer la proposition'}
        </Button>
      </div>
    </div>
  )
}
