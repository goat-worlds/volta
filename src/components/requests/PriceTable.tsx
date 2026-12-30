import { fmtPrice } from '../ui'
import type { PriceBreakdown } from '../../services/requests'

/**
 * Le prix d'une commande au catalogue, tel qu'il a été figé à la commande.
 *
 * Le même tableau chez le client et chez VOLTA : les deux lisent les mêmes
 * chiffres, copiés dans la commande, jamais recalculés depuis le catalogue.
 */
export default function PriceTable({ pricing }: { pricing: PriceBreakdown }) {
  const jours = `${pricing.durationDays} jour${pricing.durationDays > 1 ? 's' : ''}`
  const heure = pricing.unit === 'HOUR' && pricing.durationHours != null
  const km = pricing.unit === 'KM'
  const lignes: [string, string][] = [
    [km ? 'Prix par km' : heure ? 'Prix proposé par défaut / heure' : 'Prix proposé par défaut / jour', fmtPrice(pricing.unitPrice)],
    km ? ['Distance', `${pricing.distanceKm} km`] : ['Durée', heure ? `${pricing.durationHours} h (${jours})` : jours],
    ...(pricing.quantity > 1 ? [['Quantité', `${pricing.quantity} engins`] as [string, string]] : []),
    ['Sous-total', fmtPrice(pricing.subtotal)],
    ...(km && !pricing.extraFees
      ? []
      : [[km ? 'Complément, minimum hors Abidjan' : 'Frais supplémentaires', fmtPrice(pricing.extraFees)] as [string, string]]),
  ]
  return (
    <div className="overflow-hidden rounded-lg border border-slate-200">
      <table className="w-full text-sm">
        <thead className="bg-slate-50 text-left text-xs uppercase tracking-wide text-slate-500">
          <tr>
            <th className="px-3 py-2 font-semibold">Détails</th>
            <th className="px-3 py-2 text-right font-semibold">Valeur</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {lignes.map(([label, valeur]) => (
            <tr key={label}>
              <td className="px-3 py-2 text-slate-600">{label}</td>
              <td className="px-3 py-2 text-right font-medium text-acier-900">{valeur}</td>
            </tr>
          ))}
          <tr className="bg-btp-50">
            <td className="px-3 py-2 font-semibold text-acier-900">Total commande</td>
            <td className="px-3 py-2 text-right text-base font-bold text-btp-700">{fmtPrice(pricing.total)}</td>
          </tr>
        </tbody>
      </table>
      <p className="border-t border-slate-100 px-3 py-1.5 text-xs text-slate-500">Prix calculé automatiquement</p>
    </div>
  )
}
