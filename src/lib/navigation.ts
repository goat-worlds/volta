import {
  AlertOctagon,
  BadgeCheck,
  Bell,
  Boxes,
  Building2,
  CalendarCheck,
  FileSignature,
  ClipboardCheck,
  Heart,
  Inbox,
  LayoutDashboard,
  Plus,
  Receipt,
  ScrollText,
  Search,
  ShoppingCart,
  Tag,
  Truck,
  Users,
  Wrench,
  type LucideIcon,
} from 'lucide-react'
import type { Role } from '../store/types'

/**
 * La navigation de VOLTA, en un seul endroit.
 *
 * Chaque espace tenait sa propre liste de liens, plate, et rien n'empêchait
 * d'y mettre une rubrique que le rôle n'avait pas le droit d'ouvrir — l'API
 * refusait, l'écran restait vide. Les quatre listes divergeaient aussi dans
 * leurs mots : « Demandes » signifiait devis chez l'un, location chez l'autre.
 *
 * Ici, une arborescence unique — Market, Ressources, Missions, Techniciens,
 * Entreprises, Commercial, Administration — et pour chaque entrée les rôles
 * qui la voient. La barre latérale filtre ; le menu d'un technicien ne contient
 * ni Administration ni Commercial parce que ces entrées ne le nomment pas.
 */
export interface NavItem {
  to: string
  label: string
  icon: LucideIcon
  roles: Role[]
  /** Vrai pour la racine de l'espace, qui sinon resterait active partout. */
  end?: boolean
  /**
   * Réservé aux clients entreprises.
   *
   * Le rôle ne suffit plus à décrire un client : un particulier et une
   * entreprise portent tous deux CLIENT, et seule la seconde a un contrat à
   * lire. Montrer « Contrat » à un particulier lui donnerait une page qui lui
   * répond qu'elle ne le concerne pas.
   */
  entrepriseSeulement?: boolean
}

export interface NavSection {
  id: string
  /** Absent pour la section d'ouverture, qui n'a pas besoin d'intitulé. */
  label?: string
  items: NavItem[]
}

const ALL: Role[] = ['ADMIN', 'SUPPLIER', 'TECHNICAL', 'CLIENT']

const TREE: NavSection[] = [
  {
    id: 'home',
    items: [
      { to: '/client', label: 'Tableau de bord', icon: LayoutDashboard, roles: ['CLIENT'], end: true },
      { to: '/supplier', label: 'Tableau de bord', icon: LayoutDashboard, roles: ['SUPPLIER'], end: true },
      { to: '/technical', label: 'Tableau de bord', icon: LayoutDashboard, roles: ['TECHNICAL'], end: true },
      { to: '/admin', label: 'Tableau de bord', icon: LayoutDashboard, roles: ['ADMIN'], end: true },
    ],
  },
  {
    id: 'market',
    label: 'Market',
    items: [
      { to: '/client/catalogue', label: 'Louer', icon: Search, roles: ['CLIENT'] },
      { to: '/client/market', label: 'Acheter — Volta Market', icon: ShoppingCart, roles: ['CLIENT'] },
      { to: '/client/locations', label: 'Réserver', icon: CalendarCheck, roles: ['CLIENT'] },
      { to: '/client/achats', label: 'Mes achats', icon: ShoppingCart, roles: ['CLIENT'] },
      { to: '/client/demandes', label: 'Mes commandes et demandes', icon: Inbox, roles: ['CLIENT'] },
      { to: '/client/devis', label: 'Devis reçus', icon: Receipt, roles: ['CLIENT'] },
      { to: '/client/favoris', label: 'Favoris', icon: Heart, roles: ['CLIENT'] },
      {
        to: '/client/contrat',
        label: 'Contrat',
        icon: FileSignature,
        roles: ['CLIENT'],
        entrepriseSeulement: true,
      },

      { to: '/supplier/locations', label: 'Réservations', icon: CalendarCheck, roles: ['SUPPLIER'] },
      { to: '/supplier/demandes', label: 'Demandes de devis', icon: Inbox, roles: ['SUPPLIER'] },
      { to: '/supplier/devis', label: 'Mes devis', icon: Receipt, roles: ['SUPPLIER'] },
      { to: '/supplier/vendre', label: 'Vendre — Volta Market', icon: Tag, roles: ['SUPPLIER'] },
      { to: '/supplier/dossier', label: 'Mon dossier', icon: BadgeCheck, roles: ['SUPPLIER'] },
      { to: '/supplier/contrat', label: 'Contrat', icon: FileSignature, roles: ['SUPPLIER'] },

      { to: '/admin/requests', label: 'Réservations', icon: CalendarCheck, roles: ['ADMIN'] },
      { to: '/admin/devis', label: 'Devis', icon: Receipt, roles: ['ADMIN'] },
      { to: '/admin/market', label: 'Volta Market', icon: Tag, roles: ['ADMIN'] },
    ],
  },
  {
    id: 'resources',
    label: 'Ressources',
    items: [
      { to: '/supplier/equipment/new', label: 'Ajouter un engin à louer', icon: Plus, roles: ['SUPPLIER'] },
      { to: '/supplier/equipment', label: 'Mes ressources', icon: Truck, roles: ['SUPPLIER'] },
      { to: '/supplier/anomalies', label: 'Anomalies', icon: AlertOctagon, roles: ['SUPPLIER'] },

      { to: '/technical/missions', label: 'Vérifications', icon: ClipboardCheck, roles: ['TECHNICAL'] },
      { to: '/technical/anomalies', label: 'Anomalies', icon: AlertOctagon, roles: ['TECHNICAL'] },

      { to: '/admin/equipment', label: 'Ressources', icon: Truck, roles: ['ADMIN'] },
      // Vérification porte déjà les rapports et la décision de qualification
      // engin par engin ; « Qualification » en était une seconde vue, et
      // « Anomalies » un suivi que l'administration ne traite pas elle-même.
      { to: '/admin/inspections', label: 'Vérification', icon: ClipboardCheck, roles: ['ADMIN'] },
    ],
  },
  {
    id: 'commercial',
    label: 'Commercial',
    items: [{ to: '/admin/commercial', label: 'Pipeline commercial', icon: Wrench, roles: ['ADMIN'] }],
  },
  {
    id: 'admin',
    label: 'Administration',
    items: [
      // Les réponses aux formulaires du site : location, achat, technicien,
      // candidature. C'est par là qu'arrive la majorité du travail de VOLTA.
      { to: '/admin/demandes', label: 'Demandes des formulaires', icon: Inbox, roles: ['ADMIN'] },
      // Les dossiers entreprises précèdent l'annuaire : l'annuaire liste,
      // celui-ci tranche, et un dossier non vu est un compte qui reste
      // fermé sans que personne ne sache pourquoi.
      { to: '/admin/entreprises', label: 'Clients entreprises', icon: Building2, roles: ['ADMIN'] },
      { to: '/admin/categories', label: 'Catégories', icon: Boxes, roles: ['ADMIN'] },
      { to: '/admin/users', label: 'Utilisateurs', icon: Users, roles: ['ADMIN'] },
      { to: '/admin/audit', label: 'Journal d’audit', icon: ScrollText, roles: ['ADMIN'] },
    ],
  },
  {
    id: 'inbox',
    items: [
      { to: '/client/notifications', label: 'Notifications', icon: Bell, roles: ['CLIENT'] },
      { to: '/supplier/notifications', label: 'Notifications', icon: Bell, roles: ['SUPPLIER'] },
      { to: '/technical/notifications', label: 'Notifications', icon: Bell, roles: ['TECHNICAL'] },
      { to: '/admin/notifications', label: 'Notifications', icon: Bell, roles: ['ADMIN'] },
    ],
  },
]

/** Point d'entrée de chaque rôle, après connexion ou redirection. */
export const HOME_BY_ROLE: Record<Role, string> = {
  ADMIN: '/admin',
  SUPPLIER: '/supplier',
  TECHNICAL: '/technical',
  CLIENT: '/client',
}

export const SPACE_LABEL: Record<Role, string> = {
  CLIENT: 'Espace Client',
  SUPPLIER: 'Espace Fournisseur',
  TECHNICAL: 'Équipe Technique',
  ADMIN: 'Administration',
}

export const ROLE_LABEL: Record<Role, string> = {
  CLIENT: 'Client',
  SUPPLIER: 'Fournisseur',
  TECHNICAL: 'Équipe technique',
  ADMIN: 'Administration',
}

/**
 * Les sections visibles par un rôle, vidées de ce qu'il ne peut pas ouvrir.
 * Une section qui ne lui laisse rien disparaît avec son intitulé.
 */
export function navigationFor(role: Role, estEntreprise = false): NavSection[] {
  return TREE.map((section) => ({
    ...section,
    items: section.items.filter(
      (item) => item.roles.includes(role) && (!item.entrepriseSeulement || estEntreprise),
    ),
  })).filter((section) => section.items.length > 0)
}

/** Tous les liens d'un rôle, à plat : pour retrouver le titre de la page active. */
export function linksFor(role: Role, estEntreprise = false): NavItem[] {
  return navigationFor(role, estEntreprise).flatMap((s) => s.items)
}

export { ALL as ALL_ROLES }
