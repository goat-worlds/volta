package ci.volta.backend.service;

import ci.volta.backend.domain.RentalWorkflow;
import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.Notification;
import ci.volta.backend.model.RentalRequest;
import ci.volta.backend.repository.EquipmentRepository;
import ci.volta.backend.repository.NotificationRepository;
import ci.volta.backend.repository.RentalRequestRepository;
import ci.volta.backend.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * Traitement des réservations par VOLTA (voir RentalWorkflow).
 *
 * Deux acteurs, deux périmètres :
 *   - le fournisseur propriétaire de l'engin accepte ou refuse ;
 *   - l'administration qualifie, confirme la mise en relation, démarre, clôture
 *     ou annule.
 *
 * Chaque transition est vérifiée côté serveur et journalisée.
 */
@Service
@Transactional
public class ReservationService {

    private final RentalRequestRepository rentals;
    private final EquipmentRepository equipments;
    private final NotificationRepository notifications;
    private final WebhookService webhooks;
    private final AuditService audit;
    private final CurrentUser currentUser;
    /** E-mails de suivi au client et à l'équipe, contrat PDF à la confirmation. */
    @org.springframework.beans.factory.annotation.Autowired
    private ci.volta.backend.messaging.TransactionEmails emails;
    @org.springframework.beans.factory.annotation.Autowired
    private ci.volta.backend.contract.ContractService bookingContracts;
    @org.springframework.beans.factory.annotation.Autowired
    private ci.volta.backend.repository.UserRepository users;
    @org.springframework.beans.factory.annotation.Autowired
    private PublicRequestService demandes;

    private ci.volta.backend.model.UserAccount clientOf(RentalRequest r) {
        return r.clientId == null || users == null ? null : users.findById(r.clientId).orElse(null);
    }

    public ReservationService(RentalRequestRepository rentals, EquipmentRepository equipments,
                              NotificationRepository notifications, WebhookService webhooks,
                              AuditService audit, CurrentUser currentUser) {
        this.rentals = rentals;
        this.equipments = equipments;
        this.notifications = notifications;
        this.webhooks = webhooks;
        this.audit = audit;
        this.currentUser = currentUser;
    }

    private static String today() {
        return LocalDate.now().toString();
    }

    private RentalRequest load(String id) {
        return rentals.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable : " + id));
    }

    /** Null pour une flotte, un chantier, une formation… : aucun engin précis n'y est choisi. */
    private Equipment equipmentOf(RentalRequest r) {
        if (r.equipmentId == null || r.equipmentId.isBlank()) return null;
        return equipments.findById(r.equipmentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Equipment not found: " + r.equipmentId));
    }

    private void notify(String role, String message) {
        notifications.save(new Notification("n-" + UUID.randomUUID().toString().substring(0, 8),
                role, message, today(), false));
    }

    /** Adressée au seul fournisseur ou client de la réservation, jamais à tout le rôle. */
    private void notifyUser(String userId, String role, String message) {
        if (userId == null || userId.isBlank()) {
            return;
        }
        notifications.save(Notification.forUser("n-" + UUID.randomUUID().toString().substring(0, 8),
                userId, role, message, today()));
    }

    /** La même nouvelle par e-mail, quand aucun e-mail dédié ne la porte déjà. */
    private void ecrire(String userId, String message, String path) {
        if (emails == null || userId == null || userId.isBlank()) return;
        emails.notice(users.findById(userId).orElse(null), message, path);
    }

    private void ecrireEquipe(String message, String path) {
        if (emails != null) emails.team(message, path);
    }

    private RentalRequest move(RentalRequest r, String target, String action, String details) {
        RentalWorkflow.checkTransition(r.status, target);
        r.status = target;
        r.updatedAt = today();
        r = rentals.save(r);
        Equipment eq = equipmentOf(r);
        String objet = eq == null ? "Sans engin désigné" : eq.name;
        audit.record(action, "RENTAL_REQUEST", r.id, r.reference,
                objet + (details == null || details.isBlank() ? "" : " — " + details));
        webhooks.dispatch("RENTAL_" + target, Map.of(
                "requestId", r.id,
                "reference", r.reference == null ? "" : r.reference,
                "equipmentId", eq == null ? "" : eq.id,
                "equipmentName", objet));
        return r;
    }

    /** Le fournisseur propriétaire se prononce. */
    public RentalRequest respond(String requestId, boolean accepted) {
        RentalRequest r = load(requestId);
        currentUser.requireOwnership(r.supplierId, "cette réservation");
        if (!RentalWorkflow.AWAITING_SUPPLIER.contains(r.status == null ? RentalWorkflow.PENDING : r.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cette réservation n'attend plus la réponse du fournisseur (statut : " + r.status + ")");
        }
        RentalRequest saved = move(r, accepted ? RentalWorkflow.ACCEPTED : RentalWorkflow.DECLINED,
                accepted ? "RENTAL_ACCEPTED_BY_SUPPLIER" : "RENTAL_DECLINED_BY_SUPPLIER", null);
        notify("ADMIN", (accepted ? "Fournisseur d'accord pour " : "Fournisseur indisponible pour ")
                + saved.reference + " — " + (accepted ? "à confirmer" : "réservation refusée"));
        if (accepted) ecrireEquipe("Fournisseur d'accord pour " + saved.reference + " : réservation à confirmer", "/admin/demandes");
        if (!accepted && emails != null) emails.rentalDeclined(saved, equipmentOf(saved), clientOf(saved));
        return saved;
    }

    /** L'administration qualifie la demande (disponibilité, conditions). */
    public RentalRequest qualify(String requestId, String note) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        RentalRequest r = load(requestId);
        r.adminNote = note == null ? r.adminNote : note.trim();
        RentalRequest saved = move(r, RentalWorkflow.QUALIFIED, "RENTAL_QUALIFIED", note);
        notifyUser(saved.supplierId, "SUPPLIER", "Réservation " + saved.reference + " qualifiée par VOLTA — votre réponse est attendue");
        ecrire(saved.supplierId, "Réservation " + saved.reference + " qualifiée par VOLTA — votre réponse est attendue", "/supplier/demandes");
        return saved;
    }

    /** Mise en relation confirmée par VOLTA après l'accord du fournisseur. */
    public RentalRequest confirm(String requestId, String note) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        RentalRequest r = load(requestId);
        if (note != null && !note.isBlank()) r.adminNote = note.trim();
        RentalRequest saved = move(r, RentalWorkflow.CONFIRMED, "RENTAL_CONFIRMED", note);
        notifyUser(saved.supplierId, "SUPPLIER", "Réservation " + saved.reference + " confirmée — mise en relation avec le client");
        ecrire(saved.supplierId, "Réservation " + saved.reference + " confirmée — mise en relation avec le client", "/supplier/demandes");
        notifyUser(saved.clientId, "CLIENT", "Votre réservation " + saved.reference + " est confirmée");
        if (bookingContracts != null) bookingContracts.rentalConfirmed(saved.id, null, null);
        return saved;
    }

    /**
     * Démarrer et clore appartiennent à qui exécute.
     *
     * Les deux gestes étaient réservés à l'administration. Le loueur présent sur
     * le chantier devait donc téléphoner pour qu'on note à sa place que la
     * machine était partie, puis rappeler pour dire qu'elle était rendue — deux
     * appels pour deux faits qu'il était seul à constater.
     *
     * Le fournisseur peut désormais le faire, sur ses propres réservations
     * seulement : `requireOwnership` s'en assure, et laisse passer
     * l'administration, qui exécute quand elle a pris la demande à son compte.
     */
    public RentalRequest start(String requestId) {
        RentalRequest r = load(requestId);
        currentUser.requireOwnership(r.supplierId, "cette réservation");
        RentalRequest saved = move(r, RentalWorkflow.IN_PROGRESS, "RENTAL_STARTED", null);
        if (currentUser.isAdmin()) demandes.suivreReservation(saved.id, false);
        if (emails != null) emails.rentalStarted(saved, equipmentOf(saved), clientOf(saved));
        return saved;
    }

    public RentalRequest complete(String requestId, String note) {
        RentalRequest r = load(requestId);
        currentUser.requireOwnership(r.supplierId, "cette réservation");
        if (note != null && !note.isBlank()) r.adminNote = note.trim();
        RentalRequest saved = move(r, RentalWorkflow.COMPLETED, "RENTAL_COMPLETED", note);
        // VOLTA seule clôt la demande sans pièce : le fournisseur passe par le dossier.
        if (currentUser.isAdmin()) demandes.suivreReservation(saved.id, true);
        if (emails != null) emails.rentalCompleted(saved, equipmentOf(saved), clientOf(saved));
        return saved;
    }

    public RentalRequest cancel(String requestId, String reason) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        if (reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le motif d'annulation est requis");
        }
        RentalRequest r = load(requestId);
        r.adminNote = reason.trim();
        RentalRequest saved = move(r, RentalWorkflow.CANCELLED, "RENTAL_CANCELLED", reason);
        demandes.fermerAvecReservation(saved.id, reason.trim());
        notifyUser(saved.supplierId, "SUPPLIER", "Réservation " + saved.reference + " annulée par VOLTA");
        ecrire(saved.supplierId, "Réservation " + saved.reference + " annulée par VOLTA", "/supplier/demandes");
        notifyUser(saved.clientId, "CLIENT", "Votre réservation " + saved.reference + " a été annulée");
        if (emails != null) emails.rentalCancelled(saved, equipmentOf(saved), clientOf(saved), reason.trim());
        return saved;
    }
}
