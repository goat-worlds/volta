import type { jsPDF as JsPdf } from 'jspdf'
import { analyserContrat, morceauxEnLigne } from './contratBlocs'
import { CONTRAT_PREAMBULE, CONTRAT_TEXTE, CONTRAT_TITRE, CONTRAT_VERSION } from './contrat'

/**
 * Le contrat en PDF, pour le fournisseur, le propriétaire ou l'entreprise
 * cliente qui veut le garder, l'imprimer ou le transmettre à son conseil.
 *
 * <h2>Pourquoi un PDF construit et non une capture de l'écran</h2>
 *
 * Une capture donnerait une image : un texte qu'on ne peut ni chercher, ni
 * copier, ni lire correctement une fois imprimé. Ici chaque article est du
 * vrai texte, mis en page à partir de la même analyse que l'écran
 * (contratBlocs.ts) : le fichier ne peut pas contenir autre chose que ce qui
 * a été lu.
 *
 * <h2>Le cocontractant et la signature</h2>
 *
 * Le contrat renvoie à « la fiche contractuelle » du fournisseur : elle est
 * imprimée en première page, avec ce que le compte a déclaré — société,
 * RCCM, DFE, représentant, contacts. Quand le compte a signé, la dernière
 * page dit qui, quand et quelle version : le document téléchargé après
 * signature est la preuve de ce qui a été accepté, pas un texte vierge.
 */

export interface CocontractantContrat {
  /** « Fournisseur » ou « Entreprise cliente ». */
  qualite: string
  nom?: string | null
  entreprise?: string | null
  rccm?: string | null
  dfe?: string | null
  email?: string | null
  telephone?: string | null
  ville?: string | null
  emailGerant?: string | null
  signeLe?: string | null
  valideLe?: string | null
}

/**
 * Le logo complet (V, nom et devise), dans une copie faite pour le PDF :
 * recadrée, sur fond blanc, en JPEG de 700 px. L'original, un PNG transparent
 * de 1774 px, gonflait le fichier à près de 7 Mo.
 */
const LOGO = '/images/logo-volta-pdf.jpg'
/** Proportions du fichier (700 × 395). */
const LOGO_RATIO = 395 / 700

export const CONTRAT_FICHIER_PDF = `VOLTA-contrat-cadre-fournisseur-v${CONTRAT_VERSION}.pdf`

const MARGE = 20
const LARGEUR_PAGE = 210
const HAUTEUR_PAGE = 297
const BAS = HAUTEUR_PAGE - 22
const LARGEUR_TEXTE = LARGEUR_PAGE - 2 * MARGE
/** mm par point typographique. */
const PT = 0.3528

const ENCRE = [28, 33, 40] as const
const GRIS = [95, 100, 110] as const
const ORANGE = [232, 119, 34] as const

/*
 * Les polices de base du PDF ne connaissent que l'alphabet latin courant.
 * Les espaces insécables fines des typographes français n'y sont pas :
 * laissées telles quelles, elles s'imprimeraient en caractère inconnu.
 */
function propre(texte: string): string {
  return texte.replace(/[   ]/g, ' ').replace(/‑/g, '-')
}

function date(iso?: string | null): string {
  return iso ? new Date(iso).toLocaleDateString('fr-FR', { day: '2-digit', month: 'long', year: 'numeric' }) : ''
}

/** Construit le document ; séparé du téléchargement pour pouvoir le vérifier. */
export function construireContratPdf(JsPDF: typeof JsPdf, cocontractant?: CocontractantContrat | null, logo?: string | null): JsPdf {
  const doc = new JsPDF({ unit: 'mm', format: 'a4', compress: true })
  doc.setProperties({ title: `VOLTA — ${CONTRAT_TITRE} v${CONTRAT_VERSION}`, author: 'VOLTA', subject: CONTRAT_TITRE })
  let y = MARGE

  const nouvellePage = () => {
    doc.addPage()
    y = MARGE
  }
  const place = (hauteur: number) => {
    if (y + hauteur > BAS) nouvellePage()
  }

  /*
   * Un paragraphe dont certains mots sont en gras : mis en page mot à mot,
   * chaque mot mesuré dans sa propre graisse, puisque splitTextToSize ne
   * connaît qu'une seule police à la fois.
   */
  const paragraphe = (texte: string, taille: number, x: number, largeur: number, grasParDefaut = false) => {
    const interligne = taille * PT * 1.45
    /*
     * `colle` : le mot suit le précédent sans espace — la virgule après un
     * terme en gras (« **VOLTA**, plateforme ») ne doit pas s'en détacher.
     */
    const mots: { mot: string; gras: boolean; colle: boolean }[] = []
    let finiParEspace = true
    for (const m of morceauxEnLigne(propre(texte))) {
      const colleAuDebut = !finiParEspace && !/^\s/.test(m.texte)
      m.texte.split(/\s+/).forEach((mot, i) => {
        if (mot) mots.push({ mot, gras: m.gras || grasParDefaut, colle: i === 0 && colleAuDebut })
      })
      finiParEspace = /\s$/.test(m.texte)
    }
    doc.setFontSize(taille)
    const espace = doc.getStringUnitWidth(' ') * taille * PT
    let ligne: { mot: string; gras: boolean; colle: boolean; l: number }[] = []
    let occupe = 0
    const ecrire = () => {
      place(interligne)
      /*
       * Les mots de même graisse partent en un seul texte, espaces compris :
       * placés un à un, ils se recollaient à la copie (« VOLTAvous ») et la
       * recherche dans le PDF ne trouvait plus les expressions.
       */
      let cx = x
      for (let i = 0; i < ligne.length; ) {
        const gras = ligne[i].gras
        let j = i
        let largeurRun = 0
        let morceau = ''
        while (j < ligne.length && ligne[j].gras === gras) {
          const m = ligne[j]
          const ecart = j > i && !m.colle
          morceau += (ecart ? ' ' : '') + m.mot
          largeurRun += (ecart ? espace : 0) + m.l
          j++
        }
        const espaceApres = j < ligne.length && !ligne[j].colle
        doc.setFont('helvetica', gras ? 'bold' : 'normal')
        doc.text(morceau + (espaceApres ? ' ' : ''), cx, y + taille * PT)
        cx += largeurRun + (espaceApres ? espace : 0)
        i = j
      }
      y += interligne
      ligne = []
      occupe = 0
    }
    for (const m of mots) {
      doc.setFont('helvetica', m.gras ? 'bold' : 'normal')
      const l = doc.getTextWidth(m.mot)
      const ecart = ligne.length && !m.colle ? espace : 0
      if (ligne.length && occupe + ecart + l > largeur) ecrire()
      occupe += (ligne.length && !m.colle ? espace : 0) + l
      ligne.push({ ...m, l })
    }
    if (ligne.length) ecrire()
  }

  // En-tête de la première page : le logo, ou le nom écrit si l'image manque.
  if (logo) {
    const l = 38
    doc.addImage(logo, 'JPEG', MARGE, y - 4, l, l * LOGO_RATIO)
    y += l * LOGO_RATIO - 4
  } else {
    y += 7
    doc.setTextColor(...ENCRE)
    doc.setFont('helvetica', 'bold')
    doc.setFontSize(20)
    doc.text('VOLTA', MARGE, y)
  }
  doc.setFont('helvetica', 'normal')
  doc.setFontSize(9)
  doc.setTextColor(...GRIS)
  doc.text(`Version ${CONTRAT_VERSION}`, LARGEUR_PAGE - MARGE, y, { align: 'right' })
  doc.setFillColor(...ORANGE)
  doc.rect(MARGE, y + 2.5, LARGEUR_TEXTE, 0.8, 'F')
  y += 9
  doc.setTextColor(...GRIS)
  paragraphe(CONTRAT_PREAMBULE, 9.5, MARGE, LARGEUR_TEXTE)
  y += 4

  // La fiche contractuelle du cocontractant, à laquelle le texte renvoie.
  if (cocontractant) {
    const lignes = [
      ['Raison sociale', cocontractant.entreprise],
      ['Qualité', cocontractant.qualite],
      ['Représentant', cocontractant.nom],
      ['RCCM', cocontractant.rccm],
      ['DFE', cocontractant.dfe],
      ['E-mail', cocontractant.email],
      ['Téléphone', cocontractant.telephone],
      ['E-mail du gérant', cocontractant.emailGerant],
      ['Ville', cocontractant.ville],
    ].filter((l): l is [string, string] => Boolean(l[1] && String(l[1]).trim()))
    const hauteur = 12 + lignes.length * 5.6
    place(hauteur + 4)
    doc.setFillColor(248, 245, 241)
    doc.setDrawColor(...ORANGE)
    doc.setLineWidth(0.4)
    doc.rect(MARGE, y, LARGEUR_TEXTE, hauteur, 'FD')
    doc.setTextColor(...ENCRE)
    doc.setFont('helvetica', 'bold')
    doc.setFontSize(10.5)
    doc.text('Fiche contractuelle du cocontractant', MARGE + 5, y + 7)
    let fy = y + 13
    doc.setFontSize(9.5)
    for (const [cle, valeur] of lignes) {
      doc.setFont('helvetica', 'normal')
      doc.setTextColor(...GRIS)
      doc.text(cle, MARGE + 5, fy)
      doc.setFont('helvetica', 'bold')
      doc.setTextColor(...ENCRE)
      doc.text(propre(String(valeur)), MARGE + 48, fy, { maxWidth: LARGEUR_TEXTE - 53 })
      fy += 5.6
    }
    y += hauteur + 4
  }

  for (const bloc of analyserContrat(CONTRAT_TEXTE)) {
    doc.setTextColor(...ENCRE)
    if (bloc.type === 'titre') {
      const taille = bloc.niveau === 1 ? 15 : bloc.niveau === 2 ? 11.5 : 10.5
      // Un titre ne reste jamais seul en bas de page, séparé de son texte.
      place(taille * PT * 1.45 + 12)
      y += bloc.niveau === 1 ? 6 : bloc.niveau === 2 ? 4.5 : 3
      paragraphe(bloc.texte, taille, MARGE, LARGEUR_TEXTE, true)
      if (bloc.niveau === 1) {
        doc.setDrawColor(210, 214, 220)
        doc.setLineWidth(0.3)
        doc.line(MARGE, y + 0.5, LARGEUR_PAGE - MARGE, y + 0.5)
        y += 2
      }
      y += 1
    } else if (bloc.type === 'paragraphe') {
      doc.setTextColor(...GRIS)
      y += 1.5
      paragraphe(bloc.texte, 10, MARGE, LARGEUR_TEXTE)
    } else {
      doc.setTextColor(...GRIS)
      y += 1
      bloc.items.forEach((item, i) => {
        const repere = bloc.type === 'puces' ? '•' : `${i + 1}.`
        place(10 * PT * 1.45)
        doc.setFont('helvetica', 'normal')
        doc.setFontSize(10)
        doc.text(repere, MARGE + 2, y + 10 * PT)
        paragraphe(item, 10, MARGE + 8, LARGEUR_TEXTE - 8)
        y += 0.8
      })
    }
  }

  // La signature, quand il y en a une.
  if (cocontractant?.signeLe) {
    place(40)
    y += 8
    doc.setDrawColor(...ORANGE)
    doc.setLineWidth(0.5)
    doc.rect(MARGE, y, LARGEUR_TEXTE, 30)
    doc.setTextColor(...ENCRE)
    let sy = y + 7
    doc.setFont('helvetica', 'bold')
    doc.setFontSize(11)
    doc.text('Signature électronique', MARGE + 5, sy)
    doc.setFont('helvetica', 'normal')
    doc.setFontSize(10)
    sy += 7
    const qui = [cocontractant.nom, cocontractant.entreprise].filter(Boolean).map((s) => propre(s!)).join(', pour ')
    doc.text(`Signé le ${date(cocontractant.signeLe)}${qui ? ` par ${qui}` : ''}.`, MARGE + 5, sy, { maxWidth: LARGEUR_TEXTE - 10 })
    sy += 6
    doc.text(`Version du contrat acceptée : ${CONTRAT_VERSION}.`, MARGE + 5, sy)
    if (cocontractant.valideLe) {
      sy += 6
      doc.text(`Dossier validé par VOLTA le ${date(cocontractant.valideLe)}.`, MARGE + 5, sy)
    }
    y += 30
  }

  // Pied de page : de quoi remettre les feuilles dans l'ordre une fois imprimées.
  const pages = doc.getNumberOfPages()
  for (let p = 1; p <= pages; p++) {
    doc.setPage(p)
    doc.setFont('helvetica', 'normal')
    doc.setFontSize(8)
    doc.setTextColor(...GRIS)
    doc.text(`VOLTA — ${CONTRAT_TITRE}, version ${CONTRAT_VERSION}`, MARGE, HAUTEUR_PAGE - 12)
    doc.text(`Page ${p} / ${pages}`, LARGEUR_PAGE - MARGE, HAUTEUR_PAGE - 12, { align: 'right' })
  }
  return doc
}

/** Le logo en data URL ; null s'il ne charge pas, le PDF écrit alors le nom. */
async function chargerLogo(): Promise<string | null> {
  try {
    const r = await fetch(LOGO)
    if (!r.ok) return null
    const blob = await r.blob()
    return await new Promise((resolve) => {
      const lecteur = new FileReader()
      lecteur.onload = () => resolve(typeof lecteur.result === 'string' ? lecteur.result : null)
      lecteur.onerror = () => resolve(null)
      lecteur.readAsDataURL(blob)
    })
  } catch {
    return null
  }
}

/** Télécharge le PDF. La bibliothèque n'est chargée qu'au clic. */
export async function telechargerContratPdf(cocontractant?: CocontractantContrat | null): Promise<void> {
  const [{ jsPDF }, logo] = await Promise.all([import('jspdf'), chargerLogo()])
  construireContratPdf(jsPDF, cocontractant, logo).save(CONTRAT_FICHIER_PDF)
}
