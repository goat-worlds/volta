import { Capacitor } from '@capacitor/core'

/**
 * Ce qui change entre le site et l'application installée depuis un store.
 *
 * Le site parle à son propre serveur (« /api ») ; l'application embarque ses
 * écrans et doit nommer le serveur en entier (VITE_API_URL, voir .env.mobile).
 */
export const API_BASE: string = import.meta.env.VITE_API_URL ?? '/api'

export const isNative = Capacitor.isNativePlatform()

/** Origine du serveur dans l'application ; vide sur le site. */
export const SERVER_ORIGIN = /^https?:/.test(API_BASE) ? new URL(API_BASE).origin : ''

/**
 * Les fichiers sont désignés par « /uploads/… » dans toutes les réponses. Sur
 * le site ce chemin suffit ; dans l'application il viserait le téléphone. La
 * conversion se fait ici, à l'entrée et à la sortie, pour que ni les écrans ni
 * la base n'aient à connaître l'application.
 */
export const absolutize = (json: string) =>
  SERVER_ORIGIN ? json.replaceAll('"/uploads/', `"${SERVER_ORIGIN}/uploads/`) : json

export const relativize = (json: string) =>
  SERVER_ORIGIN ? json.replaceAll(`"${SERVER_ORIGIN}/uploads/`, '"/uploads/') : json
