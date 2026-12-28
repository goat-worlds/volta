import { useEffect, useId, useRef, useState, type KeyboardEvent } from 'react'
import { Check, ChevronDown, Plus } from 'lucide-react'
import { chercherVilles, villeConnue } from '../lib/villes'

/**
 * Choix d'une ville de Côte d'Ivoire, avec ajout libre.
 *
 * On ouvre la liste, on tape pour la réduire, et si la ville n'y est pas on
 * l'ajoute telle qu'on l'a écrite. Le texte tapé est transmis à chaque frappe :
 * quelqu'un qui passe au champ suivant sans cliquer « Ajouter » ne perd rien.
 */
export default function VilleInput({
  id,
  name,
  value,
  onChange,
  className = '',
  required,
  invalid,
  placeholder = 'Choisir ou saisir une ville',
}: {
  id: string
  name?: string
  value: string
  onChange: (value: string) => void
  className?: string
  required?: boolean
  invalid?: boolean
  placeholder?: string
}) {
  const listeId = useId()
  const listeRef = useRef<HTMLUListElement>(null)
  const [ouvert, setOuvert] = useState(false)
  // Tant qu'on n'a rien tapé, une valeur déjà choisie ne réduit pas la liste :
  // rouvrir le champ doit permettre de changer de ville.
  const [filtre, setFiltre] = useState('')
  const [actif, setActif] = useState(-1)

  const saisie = filtre.trim()
  const villes = chercherVilles(filtre)
  const ajout = saisie && !villeConnue(saisie) ? saisie : null
  const total = villes.length + (ajout ? 1 : 0)

  useEffect(() => {
    if (!ouvert || actif < 0) return
    listeRef.current?.querySelector(`[data-rang="${actif}"]`)?.scrollIntoView({ block: 'nearest' })
  }, [actif, ouvert])

  const ouvrir = () => {
    setFiltre('')
    setActif(-1)
    setOuvert(true)
  }

  const choisir = (ville: string) => {
    onChange(ville)
    setOuvert(false)
    setActif(-1)
  }

  const quitter = () => {
    setOuvert(false)
    // « bouake » devient « Bouaké » ; une ville inconnue reste telle quelle.
    const propre = villeConnue(value) ?? value.trim()
    if (propre !== value) onChange(propre)
  }

  const clavier = (e: KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault()
      if (!ouvert) return ouvrir()
      if (total === 0) return
      setActif((a) => (e.key === 'ArrowDown' ? (a + 1) % total : a <= 0 ? total - 1 : a - 1))
    } else if (e.key === 'Enter' && ouvert && actif >= 0) {
      e.preventDefault()
      choisir(villes[actif] ?? saisie)
    } else if (e.key === 'Escape' && ouvert) {
      e.stopPropagation()
      setOuvert(false)
    }
  }

  const ligne = (rang: number) =>
    `flex cursor-pointer items-center gap-2 px-3.5 py-2.5 text-sm ${
      rang === actif ? 'bg-btp-50 text-acier-900' : 'text-slate-700 hover:bg-slate-50'
    }`

  return (
    <div className="relative">
      <input
        id={id}
        name={name}
        type="text"
        role="combobox"
        autoComplete="off"
        aria-autocomplete="list"
        aria-expanded={ouvert}
        aria-controls={listeId}
        aria-activedescendant={ouvert && actif >= 0 ? `${listeId}-${actif}` : undefined}
        aria-invalid={Boolean(invalid)}
        required={required}
        value={value}
        placeholder={placeholder}
        onFocus={ouvrir}
        onClick={() => !ouvert && ouvrir()}
        onBlur={quitter}
        onKeyDown={clavier}
        onChange={(e) => {
          onChange(e.target.value)
          setFiltre(e.target.value)
          setActif(-1)
          setOuvert(true)
        }}
        className={`${className} pr-9`}
      />
      <ChevronDown
        size={16}
        aria-hidden
        className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 text-slate-400"
      />
      {ouvert && (
        <ul
          ref={listeRef}
          id={listeId}
          role="listbox"
          aria-label="Villes de Côte d’Ivoire"
          // Garder le focus dans le champ : sans cela le clic ferme la liste
          // avant d'avoir choisi.
          onMouseDown={(e) => e.preventDefault()}
          className="absolute inset-x-0 top-full z-30 mt-1 max-h-60 overflow-y-auto rounded-lg border border-slate-200 bg-white py-1 shadow-lg"
        >
          {villes.map((ville, rang) => (
            <li
              key={ville}
              id={`${listeId}-${rang}`}
              data-rang={rang}
              role="option"
              aria-selected={ville === value}
              onClick={() => choisir(ville)}
              className={ligne(rang)}
            >
              <span className="flex-1">{ville}</span>
              {ville === value && <Check size={15} className="text-btp-600" aria-hidden />}
            </li>
          ))}
          {ajout ? (
            <li
              id={`${listeId}-${villes.length}`}
              data-rang={villes.length}
              role="option"
              aria-selected={false}
              onClick={() => choisir(ajout)}
              className={`${ligne(villes.length)} font-semibold`}
            >
              <Plus size={15} className="shrink-0 text-btp-600" aria-hidden />
              Ajouter « {ajout} »
            </li>
          ) : (
            !saisie && (
              <li
                role="presentation"
                className="sticky -bottom-1 border-t border-slate-100 bg-white px-3.5 py-2 text-xs text-slate-500"
              >
                Votre ville n’est pas dans la liste ? Écrivez son nom pour l’ajouter.
              </li>
            )
          )}
        </ul>
      )}
    </div>
  )
}
