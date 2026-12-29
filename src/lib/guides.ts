import {
  BadgeCheck, Building2, ClipboardCheck, FileSignature, Heart, Inbox, KeyRound, ScrollText, Search,
  ShoppingCart, Tag, TrendingUp, Truck, Users, AlertOctagon, Boxes, FileText, Bell, type LucideIcon,
} from 'lucide-react'
import type { Role } from '../store/types'

/**
 * Le mode d'emploi de chaque espace.
 *
 * Une carte explique une fonction : à quoi elle sert, comment elle se déroule,
 * où la trouver. Elle ne porte aucun bouton : l'action existe déjà à sa place,
 * et la répéter ici ferait deux chemins pour le même geste.
 */
export interface Guide {
  icon: LucideIcon
  title: string
  text: string
  steps: string[]
  /** Où se trouve la fonction, tel que le menu l'écrit. */
  where: string
  entrepriseSeulement?: boolean
}

const COMPTE: Guide = {
  icon: KeyRound,
  title: 'Mon compte',
  text: 'Vos coordonnées et votre mot de passe.',
  steps: ['Ouvrez votre profil', 'Saisissez le mot de passe actuel, puis le nouveau', 'Vos autres appareils sont déconnectés'],
  where: 'Votre initiale, en haut à droite',
}

export const GUIDES: Record<Role, Guide[]> = {
  CLIENT: [
    {
      icon: Search,
      title: 'Louer un engin',
      text: 'Des machines vérifiées sur place avant publication.',
      steps: ['Choisissez un engin et vos dates', 'VOLTA confirme la disponibilité et le prix', 'Vous signez le bon de commande'],
      where: 'Menu Louer',
    },
    {
      icon: ShoppingCart,
      title: 'Acheter une machine',
      text: 'Neuf ou occasion, sur Volta Market.',
      steps: ['Ouvrez une annonce et demandez une offre', 'VOLTA vérifie et négocie avec le vendeur', 'L’avancement s’affiche dans Mes achats'],
      where: 'Menus Acheter et Mes achats',
    },
    {
      icon: Inbox,
      title: 'Vos demandes',
      text: 'Location, technicien, maintenance, formation, base vie, flotte, pièces : tout arrive au même endroit.',
      steps: ['Décrivez votre besoin', 'Recevez un prix, acceptez-le ou proposez le vôtre', 'Téléchargez bon de commande et contrat'],
      where: 'Menu Mes demandes',
    },
    {
      icon: Heart,
      title: 'Favoris',
      text: 'Gardez de côté les engins à comparer.',
      steps: ['Touchez le cœur sur une fiche', 'Retrouvez la sélection quand vous en avez besoin'],
      where: 'Menu Favoris',
    },
    {
      icon: FileSignature,
      title: 'Contrat entreprise',
      text: 'Il ouvre les commandes de votre société.',
      steps: ['Lisez et signez le contrat', 'VOLTA vérifie vos pièces', 'Votre compte est activé'],
      where: 'Menu Contrat',
      entrepriseSeulement: true,
    },
    COMPTE,
  ],
  SUPPLIER: [
    {
      icon: BadgeCheck,
      title: 'Votre dossier',
      text: 'Un dossier vérifié ouvre la vente et lève la limite d’engins.',
      steps: ['Signez le contrat', 'Déposez vos pièces', 'VOLTA les vérifie et vous prévient'],
      where: 'Menus Mon dossier et Contrat',
    },
    {
      icon: Truck,
      title: 'Mettre un engin en location',
      text: 'Votre machine est inspectée avant d’être proposée.',
      steps: ['Ajoutez l’engin, ses photos et son prix minimum', 'Soumettez-le : un technicien passe le voir', 'VOLTA attribue un niveau et publie'],
      where: 'Menu Mes engins',
    },
    {
      icon: Inbox,
      title: 'Répondre aux demandes',
      text: 'Un client attend votre disponibilité.',
      steps: ['Lisez les dates et le lieu', 'Acceptez ou refusez', 'VOLTA conclut avec le client'],
      where: 'Menu Demandes reçues',
    },
    {
      icon: Tag,
      title: 'Vendre une machine',
      text: 'Vos annonces sur Volta Market.',
      steps: ['Rédigez l’annonce, ou partez d’un engin du parc', 'Soumettez-la : VOLTA l’examine', 'Si elle est renvoyée, corrigez puis resoumettez'],
      where: 'Menu Vendre',
    },
    {
      icon: AlertOctagon,
      title: 'Traiter une anomalie',
      text: 'Ce que l’inspection demande de réparer.',
      steps: ['Lisez le constat', 'Décrivez la réparation faite', 'VOLTA la contrôle et clôt le point'],
      where: 'Menu Anomalies',
    },
    COMPTE,
  ],
  TECHNICAL: [
    {
      icon: ClipboardCheck,
      title: 'Vos missions',
      text: 'Les engins que VOLTA vous confie.',
      steps: ['Ouvrez une mission assignée', 'Démarrez l’inspection une fois sur place', 'La mission passe « en cours »'],
      where: 'Menu Vérifications',
    },
    {
      icon: Truck,
      title: 'Inspecter un engin',
      text: 'La liste de contrôle, point par point.',
      steps: ['Notez chaque point : conforme, à surveiller, non conforme', 'Ajoutez photos et papiers', 'Votre saisie est enregistrée au fur et à mesure'],
      where: 'Dans chaque mission',
    },
    {
      icon: FileText,
      title: 'Envoyer le rapport',
      text: 'Il permet à VOLTA de décider du niveau de l’engin.',
      steps: ['Rédigez la conclusion', 'Envoyez : VOLTA est prévenu', 'Vous pouvez le corriger tant que la décision n’est pas prise'],
      where: 'En bas de la mission',
    },
    {
      icon: AlertOctagon,
      title: 'Suivre les anomalies',
      text: 'Les défauts relevés et leur réparation.',
      steps: ['Un point non conforme crée une anomalie', 'Le fournisseur répare', 'Le suivi va jusqu’à la clôture'],
      where: 'Menu Anomalies',
    },
    {
      icon: Bell,
      title: 'Être prévenu',
      text: 'Nouvelle mission ou décision : un message arrive.',
      steps: ['Le chiffre sur la cloche compte les messages non lus', 'Ouvrez-la pour les lire'],
      where: 'La cloche, en haut à droite',
    },
    COMPTE,
  ],
  ADMIN: [
    {
      icon: Inbox,
      title: 'Demandes et commandes',
      text: 'Les huit parcours du site arrivent ici.',
      steps: ['Ouvrez la demande et vérifiez le besoin', 'Fixez le prix ou consultez le fournisseur', 'Validez : contrat et bon de commande partent'],
      where: 'Menu Demandes et commandes',
    },
    {
      icon: ClipboardCheck,
      title: 'Faire vérifier un engin',
      text: 'De la soumission au rapport.',
      steps: ['Confiez l’engin soumis à un technicien', 'Suivez l’inspection', 'Ouvrez la décision quand le rapport arrive'],
      where: 'Menu Vérification',
    },
    {
      icon: Truck,
      title: 'Gérer les engins',
      text: 'Créer, corriger, décider, publier, supprimer.',
      steps: ['Ouvrez un engin pour voir son rapport', 'Attribuez un niveau, demandez des corrections ou refusez', 'Publiez-le au catalogue'],
      where: 'Menu Engins',
    },
    {
      icon: Tag,
      title: 'Volta Market',
      text: 'Annonces de vente et offres d’achat.',
      steps: ['Publiez l’annonce ou renvoyez-la avec un motif', 'Faites avancer chaque demande d’offre', 'Marquez la vente conclue'],
      where: 'Menu Volta Market',
    },
    {
      icon: Building2,
      title: 'Entreprises et fournisseurs',
      text: 'Entreprises clientes et fournisseurs, contrôlés avant ouverture.',
      steps: ['Lisez la pièce du gérant, le RCCM et la DFE', 'Validez le dossier', 'L’entreprise peut commander, le fournisseur peut vendre'],
      where: 'Menu Entreprises et fournisseurs',
    },
    {
      icon: Users,
      title: 'Utilisateurs',
      text: 'Tous les comptes de la plateforme.',
      steps: ['Créez ou modifiez un compte', 'Suspendez-le : l’historique reste', 'Supprimez seulement un compte sans historique'],
      where: 'Menu Utilisateurs',
    },
    {
      icon: Boxes,
      title: 'Catégories',
      text: 'Les rubriques du catalogue.',
      steps: ['Ajoutez une rubrique et sa photo', 'Renommez-la quand il faut', 'Une rubrique utilisée ne se supprime pas'],
      where: 'Menu Catégories',
    },
    {
      icon: TrendingUp,
      title: 'Pipeline commercial',
      text: 'Vos prospects, du contact à la signature.',
      steps: ['Créez l’opportunité', 'Faites-la avancer étape par étape', 'Perdue ? Notez pourquoi'],
      where: 'Menu Pipeline commercial',
    },
    {
      icon: ScrollText,
      title: 'Journal d’audit',
      text: 'Qui a fait quoi, et quand.',
      steps: ['Chaque décision y est inscrite', 'Rien ne s’y modifie ni ne s’y efface'],
      where: 'Menu Journal d’audit',
    },
    COMPTE,
  ],
}
