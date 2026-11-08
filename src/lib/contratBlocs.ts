/**
 * Découpage du contrat en blocs, partagé par l'affichage et le PDF.
 *
 * Le contrat n'emploie que cinq formes : des titres de deux ou trois niveaux,
 * des paragraphes, des listes à puces, des listes numérotées et du gras. Ce
 * qui n'est pas reconnu est rendu tel quel, en paragraphe : un document
 * juridique ne doit jamais perdre une ligne parce qu'une syntaxe n'a pas été
 * comprise.
 *
 * L'écran et le fichier téléchargé partent de cette même analyse : ils ne
 * peuvent pas montrer deux contrats différents.
 */

export type Bloc =
  | { type: 'titre'; niveau: 1 | 2 | 3; texte: string }
  | { type: 'paragraphe'; texte: string }
  | { type: 'puces'; items: string[] }
  | { type: 'numeros'; items: string[] }

/** Découpe le texte en blocs, dans l'ordre. */
export function analyserContrat(source: string): Bloc[] {
  const blocs: Bloc[] = []
  let puces: string[] = []
  let numeros: string[] = []

  const viderListes = () => {
    if (puces.length) {
      blocs.push({ type: 'puces', items: puces })
      puces = []
    }
    if (numeros.length) {
      blocs.push({ type: 'numeros', items: numeros })
      numeros = []
    }
  }

  for (const ligne of source.split('\n')) {
    const l = ligne.trim()
    if (!l) {
      viderListes()
      continue
    }
    if (l.startsWith('### ')) {
      viderListes()
      blocs.push({ type: 'titre', niveau: 3, texte: l.slice(4) })
    } else if (l.startsWith('## ')) {
      viderListes()
      blocs.push({ type: 'titre', niveau: 2, texte: l.slice(3) })
    } else if (l.startsWith('# ')) {
      viderListes()
      blocs.push({ type: 'titre', niveau: 1, texte: l.slice(2) })
    } else if (l.startsWith('- ')) {
      if (numeros.length) viderListes()
      puces.push(l.slice(2))
    } else if (/^\d+\.\s/.test(l)) {
      if (puces.length) viderListes()
      numeros.push(l.replace(/^\d+\.\s/, ''))
    } else {
      viderListes()
      blocs.push({ type: 'paragraphe', texte: l })
    }
  }
  viderListes()
  return blocs
}

/** Le texte découpé en morceaux gras ou non, seul balisage en ligne employé. */
export function morceauxEnLigne(texte: string): { texte: string; gras: boolean }[] {
  return texte
    .split(/(\*\*[^*]+\*\*)/g)
    .filter((m) => m !== '')
    .map((m) =>
      m.startsWith('**') && m.endsWith('**') ? { texte: m.slice(2, -2), gras: true } : { texte: m, gras: false },
    )
}
