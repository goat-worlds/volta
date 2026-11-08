import { useMemo } from 'react'
import { analyserContrat, morceauxEnLigne } from '../../lib/contratBlocs'

/**
 * Le texte du contrat, rendu depuis sa source.
 *
 * <h2>Pourquoi un rendu minimal plutôt qu'une bibliothèque</h2>
 *
 * Le contrat n'emploie que cinq formes : des titres de deux ou trois niveaux,
 * des paragraphes, des listes à puces, des listes numérotées et du gras. Une
 * bibliothèque de rendu Markdown apporterait les tableaux, le code, les images
 * et les liens — c'est-à-dire la possibilité d'insérer dans un document
 * contractuel des éléments que personne n'a prévus, et une dépendance de plus
 * à suivre pour afficher six balises.
 *
 * Le découpage vit dans lib/contratBlocs.ts, partagé avec le PDF.
 */

/** Le gras du document, seul balisage en ligne employé. */
function enLigne(texte: string) {
  return morceauxEnLigne(texte).map((morceau, i) =>
    morceau.gras ? (
      <strong key={i} className="font-semibold text-acier-900">
        {morceau.texte}
      </strong>
    ) : (
      <span key={i}>{morceau.texte}</span>
    ),
  )
}

export default function ContractText({ source }: { source: string }) {
  const blocs = useMemo(() => analyserContrat(source), [source])

  return (
    <div className="text-sm leading-relaxed text-papier-700">
      {blocs.map((bloc, i) => {
        if (bloc.type === 'titre') {
          if (bloc.niveau === 1) {
            return (
              <h2
                key={i}
                className="volta-display mt-8 border-b border-papier-200 pb-2 text-2xl text-acier-900 first:mt-0"
              >
                {bloc.texte}
              </h2>
            )
          }
          if (bloc.niveau === 2) {
            return (
              <h3 key={i} className="mt-7 text-base font-bold text-acier-900 first:mt-0">
                {bloc.texte}
              </h3>
            )
          }
          return (
            <h4 key={i} className="mt-5 text-sm font-bold text-acier-800">
              {bloc.texte}
            </h4>
          )
        }
        if (bloc.type === 'puces') {
          return (
            <ul key={i} className="mt-2 list-disc space-y-1 pl-5">
              {bloc.items.map((item, j) => (
                <li key={j}>{enLigne(item)}</li>
              ))}
            </ul>
          )
        }
        if (bloc.type === 'numeros') {
          return (
            <ol key={i} className="mt-2 list-decimal space-y-1 pl-5">
              {bloc.items.map((item, j) => (
                <li key={j}>{enLigne(item)}</li>
              ))}
            </ol>
          )
        }
        return (
          <p key={i} className="mt-3">
            {enLigne(bloc.texte)}
          </p>
        )
      })}
    </div>
  )
}
