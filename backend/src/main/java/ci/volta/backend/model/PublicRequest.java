package ci.volta.backend.model;

import ci.volta.backend.model.converters.JsonConverters;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Demande d'un parcours public : location, achat libre, technicien, offre
 * d'engin, catalogue, GOLD, accompagnement, candidature à l'équipe technique.
 *
 * Huit intentions, une seule table : elles ne diffèrent que par les réponses
 * du formulaire, portées par {@code payload}. Aucune n'exige de compte au
 * dépôt — le déposant reçoit une référence et un secret de suivi, jamais un
 * accès à son propre dossier.
 */
@Entity
@Table(name = "public_requests")
public class PublicRequest {

    @Id
    public String id;

    /** Référence lisible : « VOL-REQ-2026-000001 ». */
    public String reference;

    /**
     * Secret de suivi remis avec la référence. La référence est séquentielle
     * et se devine ; le suivi public exige les deux. Jamais sérialisé : il
     * n'est communiqué qu'une fois, dans l'accusé de dépôt.
     */
    @JsonIgnore
    @Column(length = 32)
    public String trackingToken;

    /** Nature déduite de l'intention (RENTAL, PURCHASE, TECHNICIAN, EQUIPMENT_OFFER, SUPPORT, GOLD). */
    public String kind;

    /** Intention d'origine (RENT_EQUIPMENT, BUY_EQUIPMENT, JOIN_TECHNICAL_TEAM…). */
    public String intent;

    @Column(columnDefinition = "TEXT")
    public String subject;

    public String contactName;
    public String contactCompany = "";
    public String contactPhone;
    public String contactEmail;
    public String contactCity = "";

    public String location = "";
    public String status;
    public String priority;

    /** Administrateur qui en a la charge, s'il est désigné. */
    public String ownerId;

    /**
     * Le fournisseur à qui l'administration a transmis la demande.
     *
     * Nul tant qu'elle n'est transmise à personne — et elle ne l'est jamais
     * d'elle-même : c'est VOLTA qui décide de passer la main ou de traiter.
     * Un fournisseur ne voit une demande que s'il est écrit ici, ce qui est la
     * seule chose qui l'autorise à en proposer le prix.
     */
    public String supplierId;

    /**
     * Le prix proposé au client, en francs CFA.
     *
     * Posé par le fournisseur à qui la demande a été transmise, ou par
     * l'administration quand elle l'a prise en charge. Le champ est unique
     * parce que la proposition l'est : le client reçoit un prix, pas une liste.
     */
    public Long offerAmount;

    /**
     * Le calcul du prix proposé, une ligne par poste. Écrit une fois avec le
     * prix ; le client, l'expression du besoin et le contrat lisent ce même texte.
     */
    @jakarta.persistence.Column(length = 2000)
    public String offerDetail;

    /**
     * Le compte qui a déposé la demande, s'il y en avait un.
     *
     * La demande ne portait que des coordonnées : nom, téléphone, courriel.
     * C'était suffisant pour rappeler le déposant, pas pour lui rendre son
     * dossier — un client connecté remplissait un parcours, recevait sa
     * référence, et ne retrouvait plus rien dans son espace. Seule
     * l'administration voyait ce qu'il avait écrit.
     *
     * Nul pour un visiteur sans compte : le dépôt reste ouvert à tous, et ce
     * sont les coordonnées qui le rattachent alors à son auteur.
     */
    public String clientId;

    /**
     * Compte créé pour le déposant à la validation de sa candidature (voir
     * PublicRequestService.provisionAccount). Nul tant qu'aucun compte n'a été
     * créé ; garde l'idempotence si la demande repasse par « VALIDATED ».
     */
    public String createdUserId;

    /**
     * Réponses propres au parcours emprunté : un besoin de location et une
     * candidature GOLD ne remplissent pas les mêmes champs, et les aplatir en
     * colonnes obligerait à rendre optionnel presque tout le modèle.
     */
    @Convert(converter = JsonConverters.StringMapConverter.class)
    @Column(columnDefinition = "TEXT")
    public Map<String, String> payload = new LinkedHashMap<>();

    /** Historique horodaté des décisions de traitement, en texte libre. */
    @Column(columnDefinition = "TEXT")
    public String notes = "";

    /**
     * Date de rencontre fixée par VOLTA, et ce qu'il faut en savoir.
     *
     * C'est la seule information que l'administration ajoute au dossier d'un
     * candidat, et la seule qu'il attend. Elle est publiée telle quelle dans
     * le suivi par référence : sans cela, VOLTA devrait rappeler chacun pour
     * donner une date que le candidat ne pourrait pas relire.
     */
    public String meetingAt;
    @Column(columnDefinition = "TEXT")
    public String meetingNote;

    /**
     * Ce que devient le candidat après les rencontres.
     *
     * Le recrutement ne produit pas un seul type de profil : à l'issue des
     * entretiens, le responsable académie oriente vers un stage, vers l'équipe
     * technique, ou vers le réseau de consultants externes. Sans ce tri, tout
     * candidat validé devenait technicien, y compris ceux qui n'en sont pas.
     *
     * TECHNICIAN, STAGE_CONSULTANT ou EXTERNAL_CONSULTANT. Seul TECHNICIAN
     * ouvre un compte d'équipe technique à la validation.
     */
    public String orientation;

    /**
     * Pourquoi le dossier s'est refermé.
     *
     * {@code CLOSED} servait à trois choses : VOLTA écarte la demande à
     * l'arrivée, le client refuse la proposition qu'on lui a faite, et
     * l'administration referme un dossier devenu sans objet. Trois décisions
     * différentes, prises par deux personnes différentes, qu'aucune donnée ne
     * séparait — une demande refusée par le client et une demande qu'on n'a
     * jamais voulu traiter se comptaient ensemble.
     *
     * Le statut visible reste « Annulée » dans les trois cas : le client n'a
     * pas à lire nos catégories internes. C'est ici qu'elles vivent.
     *
     * Nul tant que le dossier est ouvert.
     */
    public String outcome;

    /**
     * La réservation née de l'acceptation.
     *
     * Elle sert d'abord de garde : deux acceptations lancées en même temps
     * trouveraient toutes deux le dossier en « proposition envoyée » et
     * créeraient chacune leur réservation. Le champ est écrit dans la même
     * transaction que le changement d'état, et sa présence suffit à refuser la
     * seconde.
     *
     * Nul pour une demande non acceptée, et pour celles acceptées avant
     * l'existence de ce champ.
     */
    public String rentalRequestId;

    /**
     * Quand le client a passé commande, après avoir accepté la proposition.
     * Nul tant qu'il ne l'a pas fait : accepter ne suffit pas, la commande est
     * un second geste, celui qui déclenche l'expression du besoin.
     */
    public String orderedAt;

    /*
     * Le prix d'une commande passée depuis la fiche d'un engin du catalogue.
     *
     * Copié au moment de la commande et jamais recalculé : si le fournisseur
     * change son tarif demain, la commande d'hier garde le prix sur lequel le
     * client s'est engagé. L'expression du besoin, le contrat et les e-mails lisent
     * ces colonnes, jamais le catalogue.
     *
     * Toutes nulles pour une demande chiffrée à la main (parcours libre) et
     * pour les demandes antérieures à ce mécanisme.
     */

    /** Prix unitaire de l'engin au catalogue à l'instant de la commande, en FCFA. */
    public Long unitPriceSnapshot;
    /** Unité du prix unitaire : « HOUR », « KM » pour un porte-char (ou « DAY » pour les premières commandes). */
    public String priceUnit;
    /** Nombre de jours de la période, bornes incluses. */
    public Integer durationDays;
    /** Nombre d'heures facturées (prix à l'heure). */
    public Integer durationHours;
    /** Kilomètres facturés (porte-char, prix au km). */
    public Integer distanceKm;
    /** Nombre d'engins commandés. */
    public Integer orderQuantity;
    /** Prix unitaire × heures (ou jours) × quantité. */
    public Long subtotalAmount;
    /** Frais ajoutés au sous-total (transport…) ; 0 par défaut. */
    public Long extraFees;
    /** Ce que le client paie : sous-total + frais. Égal à {@code offerAmount}. */
    public Long totalAmount;

    /** Mode de gestion de l'engin au moment de la commande (VOLTA_MANAGED / SUPPLIER_MANAGED). */
    public String managementMode;
    /**
     * Réponse du fournisseur à qui VOLTA a transmis la commande : ACCEPTED,
     * REFUSED, ou nul tant qu'il n'a pas répondu.
     */
    public String supplierDecision;
    public String supplierDecidedAt;

    /**
     * Signature de l'expression du besoin par le client : il l'a consulté et a coché
     * « J'accepte ». La case cochée vaut signature ; on garde qui, quand et
     * depuis quelle adresse. VOLTA signe par défaut.
     */
    public String clientSignedAt;
    public String clientSignedName;
    public String clientSignedIp;

    public String createdAt;
    public String updatedAt;

    /**
     * L'étape atteinte quand VOLTA a clôturé le dossier.
     *
     * CLOSED dit que c'est fini, pas ce qui a été décidé : un candidat accepté
     * puis clôturé ne lisait plus que « Annulée ». Nul si le dossier est
     * ouvert, ou si le client l'a refermé lui-même.
     */
    public String statusBeforeClosing;
}
