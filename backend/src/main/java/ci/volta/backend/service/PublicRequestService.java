package ci.volta.backend.service;

import ci.volta.backend.domain.TarifPorteChar;
import ci.volta.backend.domain.RequestWorkflow;
import ci.volta.backend.model.Notification;
import ci.volta.backend.domain.ProofRules;
import ci.volta.backend.domain.RentalWorkflow;
import ci.volta.backend.model.PublicRequest;
import ci.volta.backend.model.RentalRequest;
import ci.volta.backend.model.RequestProof;
import ci.volta.backend.model.RequestAttachment;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.NotificationRepository;
import ci.volta.backend.repository.PublicRequestRepository;
import ci.volta.backend.repository.RentalRequestRepository;
import ci.volta.backend.repository.RequestProofRepository;
import ci.volta.backend.repository.RequestAttachmentRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.security.CurrentUser;
import ci.volta.backend.security.TrackingTokens;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Demandes des parcours publics (CDC §5) : location, achat libre, technicien,
 * offre d'engin, catalogue, GOLD, accompagnement, candidature technique.
 *
 * Point d'entrée unique de tout formulaire déposé sans compte. Le déposant ne
 * revoit jamais son dossier que par sa référence et son secret de suivi ;
 * l'équipe VOLTA le voit, le qualifie et le fait avancer depuis la console
 * d'administration.
 */
@Service
@Transactional
public class PublicRequestService {

    /** Poids maximal d'une pièce jointe une fois décodée (le client borne déjà à 3 Mo). */
    private static final long MAX_ATTACHMENT_BYTES = 5L * 1024 * 1024;

    private static final Set<String> PRIORITIES = Set.of("URGENT", "HIGH", "NORMAL", "LOW");

    public record ContactInput(String name, String company, String phone, String email, String city) {
    }

    public record AttachmentInput(String field, String name, String type, long size, String contentBase64) {
    }

    public record CreateRequestInput(String kind, String intent, String subject, String location,
                                     ContactInput contact, String priority,
                                     Map<String, String> payload, List<AttachmentInput> attachments) {
    }

    /** Accusé de dépôt : ce que le déposant garde. Le secret de suivi n'apparaît qu'ici. */
    public record CreateRequestReceipt(String id, String reference, String trackingToken,
                                       String trackingCode, String status, String createdAt) {
    }

    /** Ce que le déposant retrouve avec sa référence et son secret : l'avancement, rien de plus. */
    public record PublicRequestTracking(String reference, String subject, String location,
                                        String status, String priority, String createdAt,
                                        String updatedAt,
                                        /** Le suivi d'une candidature s'écrit avec les mots du recrutement. */
                                        String intent,
                                        /** Rendez-vous fixé par VOLTA : c'est ce que le candidat vient lire. */
                                        String meetingAt, String meetingNote,
                                        /** Orientation décidée après les rencontres. */
                                        String orientation,
                                        /** Le prix figé d'une commande au catalogue ; nul sinon. */
                                        PriceBreakdown pricing,
                                        /** L'étape atteinte avant la clôture par VOLTA ; nul sinon. */
                                        String statusBeforeClosing, List<Reponse> reponses) {
    }

    public record AttachmentMeta(String id, String fieldName, String originalName,
                                 String contentType, long size) {
        static AttachmentMeta of(RequestAttachment a) {
            return new AttachmentMeta(a.id, a.fieldName, a.originalName, a.contentType, a.size);
        }
    }

    /**
     * Vue d'une demande pour l'administration.
     *
     * L'entité range les coordonnées à plat (contactName, contactPhone…) parce
     * que c'est ce qu'une table sait faire ; cette vue les regroupe sous
     * {@code contact} pour parler le même langage que le formulaire qui les a
     * saisies (types/domain.ts, ContactInput) — un seul endroit doit changer si
     * demain la forme d'une coordonnée change.
     */
    public record AdminView(String id, String reference, String kind, String intent, String subject,
                            ContactInput contact, String location, String status, String priority,
                            String ownerId, Map<String, String> payload, String notes,
                            String createdUserId, String createdAt, String updatedAt,
                            String meetingAt, String meetingNote, String orientation,
                            /** Le fournisseur à qui VOLTA a transmis, s'il y en a un. */
                            String supplierId,
                            /** Le prix proposé au client, s'il a été chiffré. */
                            Long offerAmount,
                            /** Quand le client a passé commande ; nul sinon. */
                            String orderedAt,
                            /** Le prix figé d'une commande au catalogue ; nul sinon. */
                            PriceBreakdown pricing,
                            /** VOLTA_MANAGED ou SUPPLIER_MANAGED, pour une commande au catalogue. */
                            String managementMode,
                            /** ACCEPTED / REFUSED par le fournisseur, nul tant qu'il n'a pas répondu. */
                            String supplierDecision,
                            /** Quand le client a signé son bon de commande ; nul sinon. */
                            String clientSignedAt,
                            /** Le calcul du prix proposé, une ligne par poste. */
                            String offerDetail) {
        static AdminView of(PublicRequest r) {
            return new AdminView(r.id, r.reference, r.kind, r.intent, r.subject,
                    new ContactInput(r.contactName, r.contactCompany, r.contactPhone, r.contactEmail, r.contactCity),
                    r.location, r.status, r.priority, r.ownerId, r.payload, r.notes,
                    r.createdUserId, r.createdAt, r.updatedAt, r.meetingAt, r.meetingNote, r.orientation,
                    r.supplierId, r.offerAmount, r.orderedAt, PriceBreakdown.of(r),
                    r.managementMode, r.supplierDecision, r.clientSignedAt, r.offerDetail);
        }
    }

    /** Orientations possibles à l'issue des rencontres. */
    public static final String ORIENTATION_TECHNICIAN = "TECHNICIAN";
    public static final String ORIENTATION_STAGE_CONSULTANT = "STAGE_CONSULTANT";
    public static final String ORIENTATION_EXTERNAL_CONSULTANT = "EXTERNAL_CONSULTANT";

    private static final Set<String> ORIENTATIONS = Set.of(
            ORIENTATION_TECHNICIAN, ORIENTATION_STAGE_CONSULTANT, ORIENTATION_EXTERNAL_CONSULTANT);

    /**
     * Une orientation absente vaut « technicien ».
     *
     * Les candidatures déposées avant ce tri n'en portent pas, et les priver du
     * compte qu'elles attendaient serait leur retirer un droit acquis.
     */
    private static boolean opensTechnicalAccount(String orientation) {
        return blank(orientation) || ORIENTATION_TECHNICIAN.equals(orientation);
    }

    /**
     * Le responsable académie oriente le candidat après les rencontres.
     *
     * C'est la décision qui clôt le recrutement : équipe technique, stage, ou
     * réseau de consultants externes. Elle conditionne l'ouverture du compte
     * technicien à la validation, et s'enregistre dans l'historique du dossier.
     */
    public AdminView setOrientation(String requestId, String orientation, String note) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        PublicRequest r = load(requestId);

        String target = orientation == null || orientation.isBlank()
                ? null
                : orientation.trim().toUpperCase();
        if (target != null && !ORIENTATIONS.contains(target)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Orientation inconnue : " + target);
        }

        r.orientation = target;
        if (!blank(note)) {
            r.notes = (blank(r.notes) ? "" : r.notes + "\n")
                    + "[" + today() + " · ORIENTATION] " + note.trim();
        }
        r.updatedAt = Instant.now().toString();
        r = requests.save(r);
        audit.record("REQUEST_ORIENTATION", "REQUEST", r.id, r.reference,
                target == null ? "orientation effacée" : target);
        return AdminView.of(r);
    }

    /**
     * VOLTA retient le dossier.
     *
     * Le parcours impose une étape à la fois, et c'est ce qui garantit qu'un
     * dossier ne saute pas une vérification. Mais lire une demande et décider
     * qu'elle est bonne est un seul geste : l'imposer en trois clics fait
     * traiter moins de dossiers, pas mieux. Cette méthode enchaîne les mêmes
     * transitions, une par une et dans le même ordre, jusqu'à l'étape où le
     * dossier est retenu — le contrôle de workflow reste celui de `advance`.
     *
     * Un dossier déjà plus avancé n'est pas ramené en arrière.
     */
    public AdvanceResult select(String requestId, String note) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        PublicRequest r = load(requestId);

        int target = RequestWorkflow.FLOW.indexOf(RequestWorkflow.SEARCHING);
        int current = RequestWorkflow.FLOW.indexOf(r.status);
        if (current >= target) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Ce dossier est déjà retenu ou plus avancé (" + r.status + ")");
        }

        AdvanceResult result = null;
        for (int step = current + 1; step <= target; step += 1) {
            // La note n'accompagne que le dernier pas : répétée à chaque
            // étape, elle remplirait l'historique de la même phrase.
            result = advance(requestId, RequestWorkflow.FLOW.get(step), step == target ? note : null);
        }
        return result;
    }

    /**
     * VOLTA fixe la rencontre.
     *
     * Une date vide efface le rendez-vous : une rencontre annulée doit pouvoir
     * disparaître du suivi, sinon le candidat se présente.
     */
    public AdminView scheduleMeeting(String requestId, String meetingAt, String meetingNote) {
        PublicRequest r = requests.findById(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Demande introuvable : " + requestId));
        String avant = r.meetingAt + "|" + r.meetingNote;
        boolean prevu = r.meetingAt != null;
        r.meetingAt = meetingAt == null || meetingAt.isBlank() ? null : meetingAt.trim();
        r.meetingNote = meetingNote == null || meetingNote.isBlank() ? null : meetingNote.trim();
        r.updatedAt = today();
        r = requests.save(r);
        if (!avant.equals(r.meetingAt + "|" + r.meetingNote)) {
            audit.record("REQUEST_MEETING", "REQUEST", r.id, r.reference,
                    r.meetingAt == null ? "annulé" : r.meetingAt);
            notifyUser(r.clientId, CurrentUser.ROLE_CLIENT, r.meetingAt == null
                    ? "Votre entretien est annulé (" + r.reference + ")"
                    : "Votre entretien est fixé : " + r.meetingAt + " (" + r.reference + ")");
        }

        if (r.meetingAt != null) {
            notify("ADMIN", "Rencontre fixée au " + r.meetingAt + " pour " + r.reference);
        }
        // Le candidat apprend la date, son changement ou son annulation.
        if (emails != null && !avant.equals(r.meetingAt + "|" + r.meetingNote) && (prevu || r.meetingAt != null)) {
            Map<String, String> lignes = new LinkedHashMap<>();
            if (r.meetingAt != null) lignes.put("Date", r.meetingAt);
            if (r.meetingAt != null && r.meetingNote != null) lignes.put("Lieu et consignes", r.meetingNote);
            emails.candidate(r, r.meetingAt == null ? "Votre entretien est annulé" : "Votre entretien est fixé",
                    r.meetingAt == null ? "Le rendez-vous prévu n'a plus lieu. VOLTA vous recontacte."
                            : "VOLTA vous reçoit pour votre candidature.", lignes);
        }
        return AdminView.of(r);
    }

    /** Fiche complète d'une demande, pour l'administration : la demande et ses pièces jointes. */
    public record RequestDetail(AdminView request, List<AttachmentMeta> attachments) {
    }

    public record DownloadedFile(byte[] bytes, String contentType, String originalName) {
    }

    /**
     * Identifiants d'un compte que la validation vient de créer.
     *
     * Le mot de passe n'est jamais conservé ailleurs que dans son empreinte :
     * cette fiche est la seule occasion où il apparaît en clair, pour que
     * l'administration le transmette au candidat par un canal distinct.
     */
    public record ProvisionedAccount(String email, String temporaryPassword, String role) {
    }

    /** Résultat d'un changement de statut : la demande, et le compte créé s'il y en a un. */
    public record AdvanceResult(AdminView request, ProvisionedAccount account) {
    }

    /** Seule cette intention ouvre un accès : les autres parcours demandent un service, pas un compte. */
    private static final String INTENT_JOIN_TECHNICAL_TEAM = "JOIN_TECHNICAL_TEAM";

    private final PublicRequestRepository requests;
    private final RequestAttachmentRepository attachments;
    private final NotificationRepository notifications;
    private final UserRepository users;
    private final ReferenceService references;
    private final AuditService audit;
    private final AuthService authService;
    private final CurrentUser currentUser;
    private final CompanyContractService contracts;
    private final RentalRequestRepository rentals;
    private final RequestProofRepository proofs;
    private final MailService mail;
    private final SecureRandom random = new SecureRandom();

    public PublicRequestService(PublicRequestRepository requests, RequestAttachmentRepository attachments,
                                NotificationRepository notifications, UserRepository users,
                                ReferenceService references, AuditService audit, AuthService authService,
                                CurrentUser currentUser, CompanyContractService contracts,
                                RentalRequestRepository rentals, RequestProofRepository proofs,
                                MailService mail) {
        this.mail = mail;
        this.requests = requests;
        this.attachments = attachments;
        this.notifications = notifications;
        this.users = users;
        this.references = references;
        this.audit = audit;
        this.authService = authService;
        this.currentUser = currentUser;
        this.contracts = contracts;
        this.rentals = rentals;
        this.proofs = proofs;
    }

    private static String today() {
        return LocalDate.now().toString();
    }

    private static String shortId(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private void notify(String role, String message) {
        notifications.save(new Notification(shortId("n"), role, message, today(), false));
    }

    /**
     * Adressée à une seule personne. « Demande à chiffrer » partait à tous
     * les fournisseurs, qui lisaient ainsi l'objet et la référence d'un
     * dossier confié à un confrère. Sans destinataire (dépôt anonyme), rien.
     */
    private void notifyUser(String userId, String role, String message) {
        if (blank(userId)) {
            return;
        }
        notifications.save(Notification.forUser(shortId("n"), userId, role, message, today()));
    }

    /** La même nouvelle par e-mail, quand aucun e-mail dédié ne la porte déjà. */
    private void ecrire(String userId, String message, String path) {
        if (emails == null || userId == null || userId.isBlank()) return;
        emails.notice(users.findById(userId).orElse(null), message, path);
    }

    private void ecrireEquipe(String message, String path) {
        if (emails != null) emails.team(message, path);
    }

    /** Une forme d'adresse, pas une vérification : de quoi refuser « jean » ou « a@b ». */
    static final java.util.regex.Pattern EMAIL =
            java.util.regex.Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    // ------------------------------------------------------------------
    // Dépôt (public, sans compte)
    // ------------------------------------------------------------------

    /** Demande déposée, en attente du code de vérification (VOLTA_OTP_ENABLED). Hors du flux de traitement. */
    public static final String PENDING_VERIFICATION = "PENDING_VERIFICATION";
    /** Demande jamais vérifiée, fermée automatiquement. */
    public static final String EXPIRED = "EXPIRED";

    @org.springframework.beans.factory.annotation.Autowired
    private ci.volta.backend.verification.RequestOtpService otp;
    @org.springframework.beans.factory.annotation.Autowired
    private ci.volta.backend.messaging.BrevoService brevo;
    @org.springframework.beans.factory.annotation.Value("${volta.site-url:https://www.voltaci.com}")
    private String siteUrl = "https://www.voltaci.com";
    /** E-mails de suivi (client et équipe) et contrats PDF des demandes validées. */
    @org.springframework.beans.factory.annotation.Autowired
    private ci.volta.backend.messaging.TransactionEmails emails;
    @org.springframework.beans.factory.annotation.Autowired
    private ci.volta.backend.contract.ContractService bookingContracts;
    /** Le catalogue, d'où vient le prix d'une commande passée depuis une fiche d'engin. */
    @org.springframework.beans.factory.annotation.Autowired
    private ci.volta.backend.repository.EquipmentRepository equipments;

    public CreateRequestReceipt createRequest(CreateRequestInput in) {
        if (in == null || blank(in.kind()) || blank(in.intent()) || blank(in.subject())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Demande incomplète.");
        }
        ContactInput contact = in.contact();
        if (contact == null || blank(contact.name()) || blank(contact.phone()) || blank(contact.email())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Nom, téléphone et email sont nécessaires pour vous répondre.");
        }
        if (!EMAIL.matcher(contact.email().trim()).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "L'adresse email ne semble pas valide.");
        }
        String priority = blank(in.priority()) ? "NORMAL" : in.priority().trim().toUpperCase();
        if (!PRIORITIES.contains(priority)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Priorité invalide : " + in.priority());
        }

        // Une entreprise dont le dossier n'est pas validé ne dépose rien : c'est
        // le moment où elle engagerait VOLTA auprès d'un fournisseur.
        contracts.requireOperational();

        // Une seule candidature en cours par personne : la seconde ferait
        // deux dossiers à examiner, et deux entretiens. Clôturée, on repostule.
        if (INTENT_JOIN_TECHNICAL_TEAM.equalsIgnoreCase(in.intent().trim())
                && requests.existsByIntentAndContactEmailIgnoreCaseAndStatusNotIn(INTENT_JOIN_TECHNICAL_TEAM,
                contact.email().trim(), List.of(RequestWorkflow.DONE, RequestWorkflow.CLOSED, EXPIRED, PENDING_VERIFICATION))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Une candidature est déjà en cours avec cette adresse. Suivez-la avec la référence reçue par e-mail.");
        }

        PublicRequest r = new PublicRequest();
        r.id = shortId("req");
        r.reference = references.next(ReferenceService.REQUEST);
        r.trackingToken = TrackingTokens.generate();
        r.kind = in.kind().trim().toUpperCase();
        r.intent = in.intent().trim().toUpperCase();
        r.subject = in.subject().trim();
        r.location = in.location() == null ? "" : in.location().trim();
        r.contactName = contact.name().trim();
        r.contactCompany = contact.company() == null ? "" : contact.company().trim();
        r.contactPhone = contact.phone().trim();
        r.contactEmail = contact.email().trim();
        r.contactCity = contact.city() == null ? "" : contact.city().trim();
        boolean verify = otp != null && otp.required();
        r.status = verify ? PENDING_VERIFICATION : RequestWorkflow.RECEIVED;
        // Le dépôt reste ouvert aux visiteurs : on note le compte s'il y en a
        // un, sans jamais l'exiger.
        r.clientId = currentUser.optional().map(u -> u.id).orElse(null);
        r.priority = priority;
        r.payload = in.payload() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(in.payload());
        String now = Instant.now().toString();
        r.createdAt = now;
        r.updatedAt = now;
        if (priceFromCatalogue(r)) {
            // Commander depuis une fiche, c'est commander : il n'y a pas de
            // proposition à attendre, le prix est celui du catalogue.
            r.orderedAt = now;
            trace(r, "Commande au prix catalogue : " + prixDetaille(r));
        }
        r = requests.save(r);

        storeAttachments(r.id, in.attachments());

        if (verify) {
            /* Personne n'est averti avant que le déposant ait saisi son code. */
            audit.record("REQUEST_AWAITING_VERIFICATION", "REQUEST", r.id, r.reference, r.subject);
        } else {
            announce(r);
        }

        return new CreateRequestReceipt(r.id, r.reference, r.trackingToken,
                TrackingTokens.trackingCode(r.reference, r.trackingToken), r.status, r.createdAt);
    }

    /** Unité du prix catalogue : l'heure. */
    public static final String PRICE_UNIT_HOUR = "HOUR";
    public static final String PRICE_UNIT_DAY = "DAY";
    /** La journée de chantier, quand le client n'indique pas ses heures. */
    static final int HOURS_PER_DAY = 8;
    /** Au-delà, ce n'est plus une location qu'on commande en un clic. */
    static final int MAX_ORDER_DAYS = 366;
    static final int MAX_ORDER_QUANTITY = 50;

    /**
     * Le détail du prix d'une commande au catalogue, tel qu'il a été figé.
     * Nul pour une demande chiffrée à la main.
     */
    public record PriceBreakdown(long unitPrice, String unit, int durationDays, Integer durationHours,
                                 Integer distanceKm, int quantity, long subtotal, long extraFees, long total) {
        static PriceBreakdown of(PublicRequest r) {
            if (r.unitPriceSnapshot == null || r.totalAmount == null) return null;
            return new PriceBreakdown(r.unitPriceSnapshot, r.priceUnit,
                    r.durationDays == null ? 1 : r.durationDays, r.durationHours, r.distanceKm,
                    r.orderQuantity == null ? 1 : r.orderQuantity,
                    r.subtotalAmount == null ? r.totalAmount : r.subtotalAmount,
                    r.extraFees == null ? 0 : r.extraFees, r.totalAmount);
        }
    }

    /**
     * Fige le prix d'une location commandée depuis la fiche d'un engin.
     *
     * Le prix vient du catalogue, côté serveur : un montant envoyé par le
     * navigateur ne serait qu'une suggestion du client. Il est copié dans la
     * demande — prix unitaire, durée, quantité, sous-total, frais, total — et
     * ne sera plus jamais relu dans le catalogue.
     *
     * @return {@code true} si la demande porte désormais un prix ferme ;
     *         {@code false} si elle reste à chiffrer (parcours libre, engin sans
     *         prix).
     */
    boolean priceFromCatalogue(PublicRequest r) {
        if (!"RENT_EQUIPMENT".equals(r.intent) || equipments == null) return false;
        String equipmentId = valeur(r, "equipmentId");
        if (blank(equipmentId)) return false;
        ci.volta.backend.model.Equipment e = equipments.findById(equipmentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cet engin n'existe pas ou plus au catalogue."));
        if (!"PUBLISHED".equals(e.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cet engin n'est plus disponible à la location.");
        }
        if (e.pricePerDay <= 0) return false;

        boolean auKm = TarifPorteChar.concerne(e.categoryId);
        LocalDate debut;
        LocalDate fin;
        try {
            debut = LocalDate.parse(valeur(r, "startDate"));
            // Un transport se réserve pour un jour : la fin n'est pas demandée.
            fin = auKm ? debut : LocalDate.parse(valeur(r, "endDate"));
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    auKm ? "Indiquez une date de transport valide." : "Indiquez une date de début et une date de fin valides.");
        }
        if (fin.isBefore(debut)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "La date de fin précède la date de début.");
        }
        long jours = java.time.temporal.ChronoUnit.DAYS.between(debut, fin) + 1;
        if (jours > MAX_ORDER_DAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Une commande en ligne couvre au plus " + MAX_ORDER_DAYS + " jours : contactez VOLTA.");
        }
        int quantite;
        try {
            quantite = blank(valeur(r, "quantity")) ? 1 : Integer.parseInt(valeur(r, "quantity"));
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Quantité invalide.");
        }
        if (quantite < 1 || quantite > MAX_ORDER_QUANTITY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "La quantité va de 1 à " + MAX_ORDER_QUANTITY + ".");
        }

        if (auKm) {
            prixAuKm(r, e, debut, quantite);
            return true;
        }

        // Le prix catalogue est à l'heure, sur une journée de chantier de huit
        // heures. Le client ne choisit pas ses heures : un nombre envoyé par
        // le navigateur est ignoré.
        long heures = jours * HOURS_PER_DAY;

        long sousTotal = Math.multiplyExact(Math.multiplyExact(e.pricePerDay, heures), (long) quantite);
        r.unitPriceSnapshot = e.pricePerDay;
        r.priceUnit = PRICE_UNIT_HOUR;
        r.durationDays = (int) jours;
        r.durationHours = (int) heures;
        r.orderQuantity = quantite;
        r.subtotalAmount = sousTotal;
        r.extraFees = 0L;
        r.totalAmount = sousTotal + r.extraFees;
        r.offerAmount = r.totalAmount;
        // Ce que lisent les e-mails et les PDF qui affichent le formulaire tel quel.
        r.payload.put("quantity", String.valueOf(quantite));
        r.payload.put("hours", String.valueOf(heures));
        r.payload.put("duration", heures + " h sur " + jours + (jours > 1 ? " jours" : " jour"));
        if (blank(valeur(r, "equipmentType"))) r.payload.put("equipmentType", e.name);
        r.managementMode = modeDeGestion(e);
        return true;
    }

    /** Porte-char : tarif au km × kilomètres, avec le minimum hors d'Abidjan. */
    private void prixAuKm(PublicRequest r, ci.volta.backend.model.Equipment e, LocalDate jour, int quantite) {
        String depart = valeur(r, "villeDepart");
        String arrivee = valeur(r, "villeArrivee");
        if (blank(depart) || blank(arrivee) || depart.length() > 100 || arrivee.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Indiquez le lieu de départ et le lieu d'arrivée du transport.");
        }
        int km;
        try {
            km = Integer.parseInt(valeur(r, "km").trim());
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indiquez le nombre de kilomètres du trajet.");
        }
        if (km < 1 || km > TarifPorteChar.KM_MAX) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le trajet va de 1 à " + TarifPorteChar.KM_MAX + " km.");
        }
        long sousTotal = Math.multiplyExact(Math.multiplyExact(e.pricePerDay, (long) km), (long) quantite);
        r.unitPriceSnapshot = e.pricePerDay;
        r.priceUnit = TarifPorteChar.UNITE_KM;
        r.durationDays = 1;
        r.distanceKm = km;
        r.orderQuantity = quantite;
        r.subtotalAmount = sousTotal;
        r.extraFees = TarifPorteChar.complement(sousTotal, quantite, depart, arrivee);
        r.totalAmount = sousTotal + r.extraFees;
        r.offerAmount = r.totalAmount;
        r.location = depart.trim() + " — " + arrivee.trim();
        r.payload.put("quantity", String.valueOf(quantite));
        r.payload.put("km", String.valueOf(km));
        r.payload.put("endDate", jour.toString());
        r.payload.remove("hours");
        r.payload.remove("duration");
        if (blank(valeur(r, "equipmentType"))) r.payload.put("equipmentType", e.name);
        r.managementMode = modeDeGestion(e);
    }

    /** « 30000 FCFA / h × 40 h × 1 = 1200000 FCFA » : le calcul, lisible dans l'historique. */
    static String prixDetaille(PublicRequest r) {
        if (TarifPorteChar.UNITE_KM.equals(r.priceUnit)) {
            return r.unitPriceSnapshot + " FCFA / km × " + r.distanceKm + " km × " + r.orderQuantity
                    + (r.extraFees > 0 ? " + " + r.extraFees + " FCFA (minimum hors Abidjan)" : "")
                    + " = " + r.totalAmount + " FCFA";
        }
        boolean heure = PRICE_UNIT_HOUR.equals(r.priceUnit);
        return r.unitPriceSnapshot + (heure ? " FCFA / h × " + r.durationHours + " h" : " FCFA / jour × " + r.durationDays + " j")
                + " × " + r.orderQuantity + " = " + r.totalAmount + " FCFA";
    }

    public static final String VOLTA_MANAGED = "VOLTA_MANAGED";
    public static final String SUPPLIER_MANAGED = "SUPPLIER_MANAGED";
    public static final String SUPPLIER_ACCEPTED = "ACCEPTED";
    public static final String SUPPLIER_REFUSED = "REFUSED";

    /** Le mode de l'engin, ou celui qu'on en déduit pour une fiche qui n'en a pas. */
    String modeDeGestion(ci.volta.backend.model.Equipment e) {
        if (VOLTA_MANAGED.equals(e.managementMode) || SUPPLIER_MANAGED.equals(e.managementMode)) {
            return e.managementMode;
        }
        boolean fournisseur = !blank(e.supplierId) && users.findById(e.supplierId)
                .map(u -> CurrentUser.ROLE_SUPPLIER.equalsIgnoreCase(u.role)).orElse(false);
        return fournisseur ? SUPPLIER_MANAGED : VOLTA_MANAGED;
    }

    /** L'administration fixe le mode de gestion d'un engin. */
    @Transactional
    public ci.volta.backend.model.Equipment setManagementMode(String equipmentId, String mode) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        if (!VOLTA_MANAGED.equals(mode) && !SUPPLIER_MANAGED.equals(mode)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mode de gestion inconnu : " + mode);
        }
        ci.volta.backend.model.Equipment e = equipments.findById(equipmentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Engin introuvable"));
        e.managementMode = mode;
        e = equipments.save(e);
        audit.record("EQUIPMENT_MANAGEMENT_MODE", "EQUIPMENT", e.id, e.reference, mode);
        return e;
    }

    /** Une commande au prix catalogue : il ne reste qu'à l'accepter ou la refuser. */
    static boolean prixFige(PublicRequest r) {
        return r.unitPriceSnapshot != null && r.totalAmount != null;
    }

    /** Code saisi et accepté : la demande entre dans le flux, exactement comme un dépôt sans vérification. */
    public void markVerified(PublicRequest r) {
        r.status = RequestWorkflow.RECEIVED;
        r.updatedAt = Instant.now().toString();
        requests.save(r);
        // L'accusé de réception au déposant part avec l'annonce (voir announce).
        announce(r);
    }

    /** Jamais vérifiée dans le délai : fermée sans prévenir ni l'équipe ni un fournisseur. */
    public void markExpired(PublicRequest r) {
        r.status = EXPIRED;
        r.updatedAt = Instant.now().toString();
        requests.save(r);
        audit.record("REQUEST_EXPIRED", "REQUEST", r.id, r.reference, "code jamais saisi");
    }

    private void announce(PublicRequest r) {
        notify(CurrentUser.ROLE_ADMIN, (prixFige(r) ? "Nouvelle commande : " : "Nouvelle demande : ")
                + r.subject + " (" + r.reference + ")"
                + (prixFige(r) ? " — " + r.totalAmount + " FCFA" : ""));
        // Accusé de réception au déposant (même sans code de vérification) et
        // copie à l'équipe VOLTA, avec ses coordonnées et le lien vers la console.
        if (emails != null) {
            emails.requestReceived(r);
        } else {
            mail.alertTeam("Nouvelle demande " + r.reference, "Référence : " + r.reference + "\nObjet : " + r.subject);
        }
        audit.record("REQUEST_RECEIVED", "REQUEST", r.id, r.reference, r.subject);
    }

    private void storeAttachments(String requestId, List<AttachmentInput> inputs) {
        if (inputs == null) {
            return;
        }
        for (AttachmentInput in : inputs) {
            if (in == null || blank(in.field()) || blank(in.name()) || blank(in.contentBase64())) {
                continue;
            }
            byte[] decoded;
            try {
                decoded = Base64.getDecoder().decode(in.contentBase64());
            } catch (IllegalArgumentException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Pièce jointe illisible : " + in.name());
            }
            if (decoded.length == 0) {
                continue;
            }
            if (decoded.length > MAX_ATTACHMENT_BYTES) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Pièce jointe trop volumineuse : " + in.name());
            }
            RequestAttachment a = new RequestAttachment();
            a.id = shortId("att");
            a.requestId = requestId;
            a.fieldName = in.field().trim();
            a.originalName = in.name().trim();
            a.contentType = in.type() == null ? "application/octet-stream" : in.type().trim();
            a.size = decoded.length;
            a.contentBase64 = in.contentBase64();
            attachments.save(a);
        }
    }

    // ------------------------------------------------------------------
    // Suivi public
    // ------------------------------------------------------------------

    /**
     * Suivi par référence et secret : un secret faux répond comme une
     * référence inconnue, pour ne pas confirmer qu'une demande existe à
     * quiconque la devine.
     */
    @Transactional(readOnly = true)
    public PublicRequestTracking track(String reference, String token) {
        if (reference == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Aucune demande à cette référence.");
        }
        PublicRequest r = requests.findByReference(reference.trim().toUpperCase())
                .filter(found -> TrackingTokens.matches(found.trackingToken, token))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Aucune demande à cette référence."));
        return new PublicRequestTracking(r.reference, r.subject, r.location, r.status, r.priority,
                r.createdAt, r.updatedAt, r.intent, r.meetingAt, r.meetingNote, r.orientation,
                PriceBreakdown.of(r), r.statusBeforeClosing,
                reponsesDe(List.of(r)).getOrDefault(r.id, List.of()));
    }

    // ------------------------------------------------------------------
    // Administration
    // ------------------------------------------------------------------

    /**
     * Ce que le client voit de sa propre demande.
     *
     * Pas l'{@link AdminView} : celle-ci porte les notes internes, l'orientation
     * décidée après les rencontres et l'administrateur qui a le dossier en
     * charge. Rien de tout cela n'appartient au déposant, et le lui servir
     * reviendrait à publier le carnet de l'équipe.
     *
     * Le secret de suivi est inclus : c'est lui qui ouvre la page /suivi, et le
     * client l'a déjà reçu à son dépôt — le lui redonner dans son espace lui
     * évite de retrouver l'accusé. Il n'est servi qu'à son propriétaire, qui
     * pourrait de toute façon le relire sur son accusé.
     */
    public record MyRequestView(String id, String reference, String kind, String intent, String subject,
                                String location, String status, String createdAt, String updatedAt,
                                /** Le prix proposé par VOLTA ou son fournisseur, s'il y en a un. */
                                Long offerAmount,
                                String trackingToken,
                                /** Quand le client a passé commande ; nul sinon. */
                                String orderedAt,
                                /** Le prix figé d'une commande au catalogue ; nul sinon. */
                                PriceBreakdown pricing,
                                /** Quand le client a signé son bon de commande ; nul sinon. */
                                String clientSignedAt,
                                /** Le calcul du prix proposé, une ligne par poste. */
                                String offerDetail,
                                /** L'étape atteinte avant la clôture par VOLTA ; nul sinon. */
                                String statusBeforeClosing,
                                String meetingAt, String meetingNote,
                                /** Ce que VOLTA a répondu, daté, du plus ancien au plus récent. */
                                List<Reponse> reponses) {
        static MyRequestView of(PublicRequest r) {
            return of(r, List.of());
        }

        static MyRequestView of(PublicRequest r, List<Reponse> reponses) {
            return new MyRequestView(r.id, r.reference, r.kind, r.intent, r.subject, r.location,
                    r.status, r.createdAt, r.updatedAt, r.offerAmount, r.trackingToken, r.orderedAt,
                    PriceBreakdown.of(r), r.clientSignedAt, r.offerDetail,
                    r.statusBeforeClosing, r.meetingAt, r.meetingNote, reponses);
        }
    }

    /** Une étape que le client peut lire : quand et laquelle, jamais la note interne ni l'auteur. */
    public record Reponse(String at, String action, String rendezVous) {
    }

    private static final List<String> REPONSES_LISIBLES = List.of(
            "REQUEST_RECEIVED", "REQUEST_SEARCHING", "REQUEST_MEETING", "REQUEST_QUOTE_SENT",
            "REQUEST_VALIDATED", "REQUEST_MISSION", "REQUEST_DONE", "REQUEST_CLOSED");

    private Map<String, List<Reponse>> reponsesDe(List<PublicRequest> dossiers) {
        Map<String, List<Reponse>> par = new java.util.HashMap<>();
        if (dossiers.isEmpty()) return par;
        journal.findByEntityTypeAndEntityIdInAndActionInOrderByAtAsc("REQUEST",
                        dossiers.stream().map(r -> r.id).toList(), REPONSES_LISIBLES)
                .forEach(e -> par.computeIfAbsent(e.entityId, k -> new java.util.ArrayList<>())
                        .add(new Reponse(e.at, e.action, "REQUEST_MEETING".equals(e.action) ? e.details : null)));
        return par;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private ci.volta.backend.repository.AuditEventRepository journal;

    /**
     * Les demandes du compte connecté.
     *
     * Une demande déposée depuis un parcours ou une fiche d'engin n'était
     * visible que de l'administration : le client recevait sa référence puis
     * ne retrouvait plus rien chez lui. Il lui restait la page de suivi
     * publique — à condition d'avoir gardé le code.
     */
    @Transactional(readOnly = true)
    public List<MyRequestView> listMine() {
        UserAccount me = currentUser.require();
        String email = blank(me.email) ? null : me.email.trim().toLowerCase();
        String phone = blank(me.phone) ? null : me.phone.trim();
        List<PublicRequest> miennes = requests.findMine(me.id, email, phone);
        Map<String, List<Reponse>> reponses = reponsesDe(miennes);
        return miennes.stream().map(r -> MyRequestView.of(r, reponses.getOrDefault(r.id, List.of()))).toList();
    }

    @Transactional(readOnly = true)
    public List<AdminView> listAll() {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        return requests.findAllByOrderByCreatedAtDesc().stream().map(AdminView::of).toList();
    }

    @Transactional(readOnly = true)
    public RequestDetail get(String id) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        PublicRequest r = load(id);
        List<AttachmentMeta> metas = attachments.findByRequestId(id).stream()
                .map(AttachmentMeta::of).toList();
        return new RequestDetail(AdminView.of(r), metas);
    }

    /**
     * Les trois décisions de VOLTA sur une demande, et leurs suites.
     *
     * <h2>Pourquoi elles remplacent la liste des statuts</h2>
     *
     * L'écran d'administration offrait un bouton par statut atteignable : on y
     * lisait « Qualification », « Recherche », « Devis en préparation »,
     * « Proposition envoyée »… Ce sont les rouages de la machine, pas des
     * décisions. L'équipe devait traduire sa décision — « je passe au
     * fournisseur » — en une étape interne, et deux personnes traduisaient
     * différemment.
     *
     * Il n'y a que trois décisions à l'arrivée d'une demande : la transmettre,
     * la prendre en charge, ou la clore. Chacune pose le statut qui lui
     * correspond dans la machine qui existait déjà — aucune étape n'est
     * ajoutée, aucune n'est retirée.
     */
    public AdminView transmit(String id, String supplierId, String note) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        PublicRequest r = load(id);
        if (blank(supplierId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Indiquez le fournisseur à qui transmettre la demande");
        }
        UserAccount supplier = users.findById(supplierId.trim())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Fournisseur introuvable : " + supplierId));
        if (!CurrentUser.ROLE_SUPPLIER.equalsIgnoreCase(supplier.role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Une demande ne se transmet qu'à un fournisseur");
        }
        if (supplier.suspendedAt != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce fournisseur est suspendu");
        }
        if (prixFige(r)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Une commande au prix catalogue ne va qu'au propriétaire de l'engin");
        }
        // « Transmettre à un autre » : le dossier change de main sans changer d'étape.
        if (!RequestWorkflow.SEARCHING.equals(r.status)) {
            RequestWorkflow.checkTransition(r.status, RequestWorkflow.SEARCHING);
        } else if (supplier.id.equals(r.supplierId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce fournisseur a déjà cette demande");
        }
        prevenirReprise(r);

        r.supplierId = supplier.id;
        r.supplierDecision = null;
        r.supplierDecidedAt = null;
        r.status = RequestWorkflow.SEARCHING;
        trace(r, "Transmise à " + supplier.name + (blank(note) ? "" : " — " + note.trim()));
        r = requests.save(r);

        notifyUser(supplier.id, CurrentUser.ROLE_SUPPLIER, "Demande à chiffrer : " + r.subject + " (" + r.reference + ")");
        audit.record("REQUEST_TRANSMITTED", "REQUEST", r.id, r.reference, "vers " + supplier.name);
        if (emails != null) {
            java.util.Map<String, String> besoin = new java.util.LinkedHashMap<>();
            besoin.put("Référence", r.reference);
            besoin.put("Objet", r.subject);
            besoin.put("Lieu", r.location);
            besoin.put("Durée", valeur(r, "duration"));
            emails.toUser("request.supplier", supplier, "Demande " + r.reference + " à chiffrer", "Demande à chiffrer",
                    "VOLTA vous confie une demande : proposez votre prix, ou refusez-la si vous ne pouvez pas l'honorer.",
                    besoin, "Répondre", "/supplier/demandes");
        }
        return AdminView.of(r);
    }

    /** Le fournisseur qui avait la demande apprend qu'il n'a plus rien à y faire. */
    private void prevenirReprise(PublicRequest r) {
        notifyUser(r.supplierId, CurrentUser.ROLE_SUPPLIER,
                "La demande " + r.reference + " a été reprise par VOLTA : aucune action de votre part");
        ecrire(r.supplierId, "La demande " + r.reference + " a été reprise par VOLTA : aucune action de votre part", "/supplier/demandes");
    }

    /** VOLTA chiffre elle-même : la demande ne part chez personne. */
    public AdminView handle(String id, String note) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        PublicRequest r = load(id);
        RequestWorkflow.checkTransition(r.status, RequestWorkflow.QUOTE_DRAFT);

        // Une demande reprise en main après avoir été transmise ne doit plus
        // montrer son ancien destinataire : il n'a plus rien à en faire.
        prevenirReprise(r);
        r.supplierId = null;
        r.status = RequestWorkflow.QUOTE_DRAFT;
        trace(r, "Prise en charge par VOLTA" + (blank(note) ? "" : " — " + note.trim()));
        r = requests.save(r);
        audit.record("REQUEST_HANDLED", "REQUEST", r.id, r.reference, "prise en charge");
        return AdminView.of(r);
    }

    /**
     * Le prix proposé au client.
     *
     * Deux mains peuvent l'écrire, jamais n'importe laquelle : l'administration
     * quand elle a pris le dossier en charge, et le seul fournisseur à qui il a
     * été transmis. Un fournisseur tiers qui connaîtrait l'identifiant ne
     * chiffre pas la demande d'un autre.
     */
    public AdminView propose(String id, Long amount, String note, String detail) {
        UserAccount me = currentUser.require();
        PublicRequest r = load(id);

        boolean admin = currentUser.isAdmin();
        boolean destinataire = currentUser.isSupplier()
                && r.supplierId != null && r.supplierId.equals(me.id);
        if (!admin && !destinataire) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Cette demande ne vous a pas été transmise");
        }
        contracts.requireNotSuspended();
        if (prixFige(r)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Le prix de cette commande est celui du catalogue : acceptez-la ou refusez-la");
        }
        if (amount == null || amount <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Une proposition se fait avec un montant");
        }
        if (detail != null && detail.trim().length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le détail du prix est trop long");
        }
        RequestWorkflow.checkTransition(r.status, RequestWorkflow.QUOTE_SENT);

        // VOLTA chiffre une demande qu'elle avait transmise : elle la reprend.
        // Le fournisseur ne la voit plus et n'a pas à la chiffrer de son côté.
        if (admin && r.supplierId != null) {
            prevenirReprise(r);
            r.supplierId = null;
        }
        r.offerAmount = amount;
        r.offerDetail = blank(detail) ? null : detail.trim();
        r.status = RequestWorkflow.QUOTE_SENT;
        trace(r, "Proposition de " + amount + " FCFA par " + (admin ? "VOLTA" : me.name)
                + (blank(note) ? "" : " — " + note.trim()));
        r = requests.save(r);

        notify(CurrentUser.ROLE_ADMIN, "Proposition envoyée sur " + r.reference);
        // Le client doit répondre : sans cette ligne, il ne l'apprenait
        // qu'en rouvrant son espace par hasard.
        notifyUser(r.clientId, CurrentUser.ROLE_CLIENT,
                "Une proposition vous attend sur votre demande " + r.reference);
        audit.record("REQUEST_QUOTE_SENT", "REQUEST", r.id, r.reference, String.valueOf(amount));
        if (emails != null) emails.requestQuoteSent(r);
        return AdminView.of(r);
    }

    /** La demande n'ira pas plus loin. Elle reste chez son auteur, clôturée. */
    @Transactional
    public AdminView close(String id, String motif, boolean refus) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        PublicRequest r = load(id);
        RequestWorkflow.checkTransition(r.status, RequestWorkflow.CLOSED);

        retenirDerniereEtape(r);
        r.status = RequestWorkflow.CLOSED;
        // Écarter une demande à l'arrivée et refermer un dossier devenu sans
        // objet sont deux décisions : la première juge le besoin, la seconde
        // constate qu'il n'a plus de suite. Les compter ensemble empêcherait
        // de voir qu'on refuse trop, ou qu'on laisse pourrir.
        r.outcome = refus ? OUTCOME_REFUSED_BY_VOLTA : OUTCOME_ADMIN_CLOSED;
        trace(r, (refus ? "Écartée par VOLTA" : "Clôturée")
                + (blank(motif) ? "" : " : " + motif.trim()));
        r = requests.save(r);
        audit.record("REQUEST_CLOSED", "REQUEST", r.id, r.reference, blank(motif) ? "" : motif.trim());
        notifyUser(r.clientId, CurrentUser.ROLE_CLIENT, "Votre demande " + r.reference + " a été clôturée par VOLTA");
        if (emails != null) emails.requestClosed(r, blank(motif) ? null : motif.trim(), refus);
        if (r.rentalRequestId == null) {
            notifyUser(r.supplierId, CurrentUser.ROLE_SUPPLIER, "La demande " + r.reference + " a été clôturée par VOLTA");
            ecrire(r.supplierId, "La demande " + r.reference + " a été clôturée par VOLTA", "/supplier/demandes");
        }
        annulerReservation(r);
        return AdminView.of(r);
    }

    /** Une demande refermée n'a plus de réservation : le fournisseur engagé en est prévenu. */
    private void annulerReservation(PublicRequest r) {
        RentalRequest resa = r.rentalRequestId == null ? null : rentals.findById(r.rentalRequestId).orElse(null);
        if (resa == null || RentalWorkflow.isTerminal(resa.status)) return;
        resa.status = RentalWorkflow.CANCELLED;
        resa.updatedAt = today();
        rentals.save(resa);
        audit.record("RENTAL_CANCELLED", "RENTAL_REQUEST", resa.id, resa.reference, "avec la demande " + r.reference);
        notifyUser(r.supplierId, CurrentUser.ROLE_SUPPLIER, "La prestation " + r.reference + " a été annulée par VOLTA");
        ecrire(r.supplierId, "La prestation " + r.reference + " a été annulée par VOLTA", "/supplier/demandes");
    }

    /**
     * L'inverse : la réservation vient d'être annulée, sa demande se referme.
     * Le client et le fournisseur ont déjà été prévenus de l'annulation.
     */
    @Transactional
    public void fermerAvecReservation(String rentalId, String motif) {
        requests.findFirstByRentalRequestId(rentalId).ifPresent(r -> {
            if (RequestWorkflow.DONE.equals(r.status) || RequestWorkflow.CLOSED.equals(r.status)) return;
            retenirDerniereEtape(r);
            r.status = RequestWorkflow.CLOSED;
            r.outcome = OUTCOME_ADMIN_CLOSED;
            trace(r, "Réservation annulée : " + motif);
            requests.save(r);
            audit.record("REQUEST_CLOSED", "REQUEST", r.id, r.reference, motif);
        });
    }

    /**
     * Pourquoi un dossier s'est refermé.
     *
     * Trois décisions différentes, prises par deux personnes différentes, que
     * {@code CLOSED} confondait : une demande refusée par le client et une
     * demande qu'on n'a jamais voulu traiter se comptaient ensemble. Le statut
     * visible reste « Annulée » dans les trois cas — le client n'a pas à lire
     * nos catégories internes.
     */
    public static final String OUTCOME_REFUSED_BY_VOLTA = "REFUSED_BY_VOLTA";
    public static final String OUTCOME_DECLINED_BY_CLIENT = "DECLINED_BY_CLIENT";
    public static final String OUTCOME_ADMIN_CLOSED = "ADMIN_CLOSED";

    /**
     * Le client accepte ou refuse la proposition.
     *
     * <h2>Accepter crée la réservation</h2>
     *
     * Jusqu'ici, accepter posait {@code VALIDATED} et rien d'autre : la
     * prestation se démarrait sur la demande elle-même. Le même acte, dans
     * l'autre moteur, créait une réservation avec sa propre référence. Selon
     * la porte d'entrée, un marché conclu apparaissait ou non dans
     * « Réservations », et les comptes de l'un ignoraient l'autre.
     *
     * Une acceptation crée donc toujours une réservation, portant la référence
     * de la demande d'origine, le prix accepté, les deux parties et son propre
     * état.
     *
     * <h2>Jamais deux</h2>
     *
     * Deux acceptations lancées en même temps — un double clic, une relance
     * réseau — trouveraient toutes deux le dossier en « proposition envoyée ».
     * Le lien vers la réservation est écrit dans la même transaction que le
     * changement d'état, et sa présence suffit à refuser la seconde.
     */
    @Transactional
    public MyRequestView respond(String id, boolean accepted, String motif) {
        UserAccount me = currentUser.require();
        PublicRequest r = load(id);
        if (!appartientA(r, me)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cette demande n'est pas la vôtre");
        }
        if (!RequestWorkflow.QUOTE_SENT.equals(r.status) || r.offerAmount == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Aucune proposition n'attend votre réponse sur cette demande");
        }
        if (r.rentalRequestId != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cette proposition a déjà été acceptée");
        }

        String target = accepted ? RequestWorkflow.VALIDATED : RequestWorkflow.CLOSED;
        RequestWorkflow.checkTransition(r.status, target);

        r.status = target;
        if (accepted) {
            RentalRequest reservation = ouvrirReservation(r);
            r.rentalRequestId = reservation.id;
            // Accepter le prix, c'est commander : un seul geste pour le client.
            r.orderedAt = Instant.now().toString();
            trace(r, "Proposition acceptée et commande passée par le client — réservation " + reservation.reference);
        } else {
            r.outcome = OUTCOME_DECLINED_BY_CLIENT;
            trace(r, "Proposition refusée par le client"
                    + (blank(motif) ? "" : " : " + motif.trim()));
        }
        r = requests.save(r);

        notify(CurrentUser.ROLE_ADMIN,
                (accepted ? "Commande reçue, proposition acceptée" : "Proposition refusée") + " — " + r.reference);
        // Celui qui a donné le prix apprend la réponse : c'est à lui de démarrer.
        notifyUser(r.supplierId, CurrentUser.ROLE_SUPPLIER, accepted
                ? "Votre prix est accepté sur " + r.reference + " : vous pouvez démarrer la prestation"
                : "Le client n'a pas retenu votre prix sur " + r.reference);
        if (!accepted) ecrire(r.supplierId, "Le client n'a pas retenu votre prix sur " + r.reference, "/supplier/demandes");
        if (accepted && emails != null && !blank(r.supplierId)) {
            java.util.Map<String, String> marche = new java.util.LinkedHashMap<>();
            marche.put("Référence", r.reference);
            marche.put("Objet", r.subject);
            marche.put("Lieu", r.location);
            marche.put("Votre prix", ci.volta.backend.messaging.Formats.money(r.offerAmount));
            emails.toUser("request.supplier.won", users.findById(r.supplierId).orElse(null),
                    "Votre prix est accepté — " + r.reference, "Votre prix est accepté",
                    "Le client a accepté votre proposition. Démarrez la prestation depuis votre espace.",
                    marche, "Ouvrir la demande", "/supplier/demandes");
        }
        audit.record("REQUEST_" + target, "REQUEST", r.id, r.reference, "réponse du client");
        if (accepted && bookingContracts != null) {
            // Un seul e-mail après le commit : contrat et bon de commande joints.
            bookingContracts.publicRequestValidated(r.id);
        } else if (!accepted && emails != null) {
            emails.requestDeclinedByClient(r, blank(motif) ? null : motif.trim());
        }
        return MyRequestView.of(r, reponsesDe(List.of(r)).getOrDefault(r.id, List.of()));
    }

    /**
     * VOLTA transmet une commande au prix catalogue au fournisseur de l'engin.
     *
     * Le destinataire n'est pas choisi : c'est le propriétaire de la machine
     * commandée. Le prix ne bouge pas ; le fournisseur dit seulement s'il peut
     * honorer la commande.
     */
    @Transactional
    public AdminView transmitOrder(String id, String note) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        PublicRequest r = load(id);
        if (!prixFige(r) || r.orderedAt == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cette demande n'est pas une commande au prix catalogue");
        }
        if (!RequestWorkflow.RECEIVED.equals(r.status) && !RequestWorkflow.QUALIFYING.equals(r.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette commande n'attend plus de décision");
        }
        ci.volta.backend.model.Equipment e = equipments == null ? null
                : equipments.findById(valeur(r, "equipmentId")).orElse(null);
        UserAccount supplier = e == null || blank(e.supplierId) ? null : users.findById(e.supplierId).orElse(null);
        if (supplier == null || !CurrentUser.ROLE_SUPPLIER.equalsIgnoreCase(supplier.role)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cet engin n'a pas de fournisseur partenaire : VOLTA doit gérer la commande");
        }
        if (supplier.suspendedAt != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Ce fournisseur est suspendu : VOLTA doit gérer la commande");
        }
        RequestWorkflow.checkTransition(r.status, RequestWorkflow.SEARCHING);
        r.supplierId = supplier.id;
        r.supplierDecision = null;
        r.supplierDecidedAt = null;
        r.status = RequestWorkflow.SEARCHING;
        trace(r, "Commande transmise au fournisseur " + supplier.name + (blank(note) ? "" : " — " + note.trim()));
        r = requests.save(r);

        notifyUser(supplier.id, CurrentUser.ROLE_SUPPLIER,
                "Commande à confirmer : " + r.subject + " (" + r.reference + ") — " + r.totalAmount + " FCFA");
        audit.record("REQUEST_ORDER_TRANSMITTED", "REQUEST", r.id, r.reference, "vers " + supplier.name);
        if (emails != null) emails.orderToSupplier(r, supplier);
        return AdminView.of(r);
    }

    /**
     * Le fournisseur confirme ou refuse la commande qu'on lui a transmise.
     *
     * Confirmer ne confirme rien au client : VOLTA valide ensuite. Refuser
     * rend la commande à VOLTA, qui peut la gérer elle-même ou la refuser.
     */
    @Transactional
    public AdminView supplierRespond(String id, boolean accepted, String motif) {
        UserAccount me = currentUser.requireRole(CurrentUser.ROLE_SUPPLIER);
        PublicRequest r = load(id);
        if (r.supplierId == null || !r.supplierId.equals(me.id)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cette commande ne vous a pas été transmise");
        }
        contracts.requireNotSuspended();
        if (!RequestWorkflow.SEARCHING.equals(r.status) || r.supplierDecision != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette demande n'attend pas votre réponse");
        }
        // Une demande libre s'accepte en donnant un prix ; elle peut se refuser ici.
        if (accepted && !prixFige(r)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Proposez votre prix pour accepter cette demande");
        }
        String now = Instant.now().toString();
        r.supplierDecidedAt = now;
        if (accepted) {
            r.supplierDecision = SUPPLIER_ACCEPTED;
            trace(r, "Commande confirmée par le fournisseur " + me.name);
        } else {
            r.supplierDecision = SUPPLIER_REFUSED;
            // Rendue à VOLTA : un cran en arrière, et le fournisseur ne la voit plus.
            r.status = RequestWorkflow.QUALIFYING;
            r.supplierId = null;
            trace(r, (prixFige(r) ? "Commande" : "Demande") + " refusée par le fournisseur " + me.name
                    + (blank(motif) ? "" : " : " + motif.trim()));
        }
        AdminView vue = AdminView.of(r);
        r = requests.save(r);

        notify(CurrentUser.ROLE_ADMIN, (accepted ? "Fournisseur OK — à valider : " : "Fournisseur a refusé : ")
                + r.reference);
        audit.record(accepted ? "REQUEST_SUPPLIER_ACCEPTED" : "REQUEST_SUPPLIER_REFUSED", "REQUEST",
                r.id, r.reference, me.name);
        if (emails != null) emails.supplierAnsweredOrder(r, me, accepted, blank(motif) ? null : motif.trim());
        return sansIdentiteDuClient(vue);
    }

    /**
     * VOLTA accepte une commande passée au prix catalogue.
     *
     * Le responsable ne chiffre rien : il dit oui ou non. Le prix reste celui
     * figé à la commande. Accepter ouvre la réservation, comme une proposition
     * acceptée par le client, et envoie au client la confirmation, son contrat
     * et son bon de commande, tous au même montant.
     */
    @Transactional
    public AdminView acceptOrder(String id, String note) {
        return acceptOrder(id, note, false);
    }

    /**
     * @param reprendre VOLTA reprend une commande transmise au fournisseur
     *                  avant qu'il ait répondu, et s'en charge elle-même.
     */
    @Transactional
    public AdminView acceptOrder(String id, String note, boolean reprendre) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        PublicRequest r = load(id);
        if (!prixFige(r) || r.orderedAt == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cette demande n'est pas une commande au prix catalogue");
        }
        if (r.rentalRequestId != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette commande a déjà été acceptée");
        }
        boolean chezLeFournisseur = RequestWorkflow.SEARCHING.equals(r.status);
        String repris = null;
        if (chezLeFournisseur && !SUPPLIER_ACCEPTED.equals(r.supplierDecision)) {
            if (!reprendre) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Le fournisseur n'a pas encore confirmé cette commande");
            }
            // VOLTA reprend la main : le fournisseur ne la voit plus et en est prévenu.
            repris = r.supplierId;
            r.supplierId = null;
            chezLeFournisseur = false;
        }
        if (repris == null && !chezLeFournisseur && !RequestWorkflow.RECEIVED.equals(r.status)
                && !RequestWorkflow.QUALIFYING.equals(r.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cette commande n'attend plus de décision");
        }
        RequestWorkflow.checkTransition(r.status, RequestWorkflow.VALIDATED);
        r.status = RequestWorkflow.VALIDATED;
        RentalRequest reservation = ouvrirReservation(r);
        r.rentalRequestId = reservation.id;
        trace(r, (chezLeFournisseur ? "Commande validée par VOLTA après confirmation du fournisseur, à "
                        : repris != null ? "Commande reprise au fournisseur et acceptée par VOLTA, à "
                        : "Commande acceptée par VOLTA, gérée par VOLTA, à ")
                + r.totalAmount + " FCFA — réservation "
                + reservation.reference + (blank(note) ? "" : " — " + note.trim()));
        r = requests.save(r);

        notifyUser(r.clientId, CurrentUser.ROLE_CLIENT,
                "Votre commande " + r.reference + " est acceptée par VOLTA");
        if (chezLeFournisseur) {
            notifyUser(r.supplierId, CurrentUser.ROLE_SUPPLIER,
                    "Commande " + r.reference + " validée par VOLTA : vous pouvez démarrer la prestation");
            ecrire(r.supplierId, "Commande " + r.reference + " validée par VOLTA : vous pouvez démarrer la prestation", "/supplier/demandes");
        }
        if (repris != null) {
            notifyUser(repris, CurrentUser.ROLE_SUPPLIER,
                    "La commande " + r.reference + " a été reprise par VOLTA : aucune action de votre part");
            ecrire(repris, "La commande " + r.reference + " a été reprise par VOLTA : aucune action de votre part", "/supplier/demandes");
        }
        audit.record("REQUEST_ORDER_ACCEPTED", "REQUEST", r.id, r.reference, String.valueOf(r.totalAmount));
        if (bookingContracts != null) {
            // Contrat et bon de commande partent dans le même e-mail.
            bookingContracts.publicRequestValidated(r.id);
        }
        return AdminView.of(r);
    }

    /**
     * Le client signe son bon de commande : il l'a consulté et coche
     * « J'accepte ». La case cochée vaut signature pour cette commande ;
     * VOLTA signe par défaut.
     */
    @Transactional
    public MyRequestView signOrder(String id, boolean accepte, String ip) {
        UserAccount me = currentUser.require();
        PublicRequest r = load(id);
        if (!appartientA(r, me)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cette commande n'est pas la vôtre");
        }
        if (r.orderedAt == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Aucune commande à signer sur cette demande");
        }
        if (RequestWorkflow.CLOSED.equals(r.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette commande est refusée ou annulée");
        }
        if (r.clientSignedAt != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce bon de commande est déjà signé");
        }
        if (!accepte) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cochez « J'accepte le bon de commande » pour le valider");
        }
        r.clientSignedAt = Instant.now().toString();
        r.clientSignedName = blank(me.name) ? r.contactName : me.name;
        r.clientSignedIp = ip;
        trace(r, "Bon de commande signé par le client (case « J'accepte » cochée) — " + r.clientSignedName);
        r = requests.save(r);
        notify(CurrentUser.ROLE_ADMIN, "Bon de commande signé par le client — " + r.reference);
        ecrireEquipe("Bon de commande signé par le client — " + r.reference, "/admin/demandes");
        audit.record("ORDER_FORM_SIGNED", "REQUEST", r.id, r.reference, r.clientSignedName + " " + (ip == null ? "" : ip));
        return MyRequestView.of(r, reponsesDe(List.of(r)).getOrDefault(r.id, List.of()));
    }

    /**
     * Le client passe commande, après avoir accepté la proposition.
     *
     * Accepter dit « ce prix me convient » ; commander dit « allez-y ». C'est
     * la commande que l'équipe reçoit, avec son bon de commande en PDF, et
     * c'est elle qui lance la prestation.
     */
    @Transactional
    public MyRequestView order(String id) {
        UserAccount me = currentUser.require();
        PublicRequest r = load(id);
        if (!appartientA(r, me)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cette demande n'est pas la vôtre");
        }
        if (INTENT_JOIN_TECHNICAL_TEAM.equals(r.intent)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Une candidature ne se commande pas");
        }
        if (r.orderedAt != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette commande a déjà été passée");
        }
        if (!RequestWorkflow.VALIDATED.equals(r.status) && !RequestWorkflow.MATCHED.equals(r.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "La commande se passe après avoir accepté la proposition");
        }
        r.orderedAt = Instant.now().toString();
        trace(r, "Commande passée par le client");
        r = requests.save(r);

        notify(CurrentUser.ROLE_ADMIN, "Commande reçue — " + r.reference);
        audit.record("REQUEST_ORDERED", "REQUEST", r.id, r.reference, "commande du client");
        if (bookingContracts != null) bookingContracts.publicRequestOrdered(r.id);
        return MyRequestView.of(r, reponsesDe(List.of(r)).getOrDefault(r.id, List.of()));
    }

    /** Le bon de commande, pour son client ou pour l'administration. */
    @Transactional(readOnly = true)
    public ci.volta.backend.contract.ContractService.Pdf orderForm(String id) {
        UserAccount me = currentUser.require();
        PublicRequest r = load(id);
        boolean admin = currentUser.isAdmin();
        if (!admin && !appartientA(r, me)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Commande introuvable");
        }
        if (r.orderedAt == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Aucune commande n'a été passée sur cette demande");
        }
        audit.record("ORDER_FORM_DOWNLOADED", "REQUEST", r.id, r.reference, admin ? "administration" : "client");
        return bookingContracts.orderForm(r);
    }

    /**
     * Ouvre la réservation née de l'acceptation.
     *
     * <h2>L'engin, quand il y en a un</h2>
     *
     * Une demande partie d'une fiche porte l'identifiant de la machine dans
     * ses réponses de formulaire ; une demande de flotte ou de base vie n'en
     * porte aucune. La réservation se crée dans les deux cas : refuser
     * d'enregistrer un marché conclu parce qu'aucune machine précise n'a été
     * choisie reviendrait à perdre les plus gros dossiers.
     *
     * <h2>Les dates</h2>
     *
     * Reprises du formulaire quand il les demande. À défaut, la date du jour :
     * une réservation sans date ne se classe nulle part dans les plannings, et
     * une date fausse se corrige, une date absente se cherche.
     *
     * <h2>L'identité</h2>
     *
     * Le nom du client est posé masqué, comme partout ailleurs : le
     * fournisseur lit « Client VOLTA ». Les coordonnées réelles restent sur la
     * demande, que l'administration consulte.
     */
    private RentalRequest ouvrirReservation(PublicRequest r) {
        RentalRequest reservation = new RentalRequest();
        reservation.id = shortId("loc");
        reservation.reference = references.next(ReferenceService.RESERVATION);
        reservation.equipmentId = valeur(r, "equipmentId");
        reservation.supplierId = r.supplierId;
        reservation.clientId = r.clientId;
        reservation.clientName = r.contactName;
        reservation.clientPhone = r.contactPhone;
        reservation.clientEmail = r.contactEmail;

        String debut = valeur(r, "startDate");
        String fin = valeur(r, "endDate");
        reservation.startDate = blank(debut) ? today() : debut;
        reservation.endDate = blank(fin) ? finSelonDuree(reservation.startDate, valeur(r, "duration")) : fin;
        reservation.location = blank(r.location) ? valeur(r, "siteLocation") : r.location;

        // Le prix accepté et la demande d'origine, pour que la réservation se
        // lise seule : sans eux, il faudrait rouvrir la demande pour savoir
        // sur quoi les parties se sont entendues.
        reservation.comment = "Demande " + r.reference + " — " + r.subject
                + (prixFige(r)
                    ? " — " + prixDetaille(r) + " (prix catalogue), accepté le "
                    : " — " + r.offerAmount + " FCFA accepté le ") + today();
        reservation.status = RentalWorkflow.CONFIRMED;
        reservation.createdAt = today();
        reservation.updatedAt = today();
        reservation = rentals.save(reservation);

        audit.record("RENTAL_OPENED", "RENTAL", reservation.id, reservation.reference,
                "depuis " + r.reference);
        return reservation;
    }

    private static final java.util.regex.Pattern DUREE =
            java.util.regex.Pattern.compile("(\\d{1,4})\\s*(jour|semaine|mois)", java.util.regex.Pattern.CASE_INSENSITIVE);

    /** « 5 mois » à partir du 1er janvier finit le 30 mai : même compte que le chiffrage (mois de 30 jours). */
    static String finSelonDuree(String debut, String duree) {
        java.util.regex.Matcher m = DUREE.matcher(duree == null ? "" : duree);
        if (!m.find()) return debut;
        int unite = switch (m.group(2).toLowerCase()) {
            case "jour" -> 1;
            case "semaine" -> 7;
            default -> 30;
        };
        try {
            return LocalDate.parse(debut).plusDays(Math.max(1L, Long.parseLong(m.group(1)) * unite) - 1).toString();
        } catch (java.time.DateTimeException e) {
            return debut;
        }
    }

    /** Une réponse du formulaire, ou vide : le payload n'a pas de schéma garanti. */
    private static String valeur(PublicRequest r, String cle) {
        String v = r.payload == null ? null : r.payload.get(cle);
        return v == null ? "" : v.trim();
    }

    /**
     * Les preuves versées à un dossier.
     *
     * <h2>Qui les voit</h2>
     *
     * L'administration, qui arbitre ; le fournisseur à qui la demande a été
     * transmise, qui les a versées ; et le client, qui a le droit de savoir ce
     * qu'on retient contre ou pour lui. Personne d'autre : une preuve est un
     * document d'affaires, pas une pièce publique.
     *
     * Le contenu ne part jamais avec la liste — il se télécharge à part, et le
     * même contrôle s'y applique.
     */
    public record ProofView(String id, String kind, String label, String originalName,
                            String contentType, long size, String uploadedAt, String note) {
        static ProofView of(RequestProof p) {
            return new ProofView(p.id, p.kind, ProofRules.label(p.kind), p.originalName,
                    p.contentType, p.size, p.uploadedAt, p.note);
        }
    }

    /**
     * L'état des preuves d'un dossier : ce qui est là, ce qui manque.
     *
     * Rendu à l'écran avant la clôture, pour que l'exécutant sache ce qu'on
     * attend de lui plutôt que de le découvrir en butant sur un refus.
     */
    public record ProofStatus(List<ProofView> proofs, List<String> missing,
                              List<String> missingLabels, boolean closable) {
    }

    public record ProofInput(String kind, String name, String type, String contentBase64,
                             String note) {
    }

    /** Taille maximale d'une preuve. Un PV scanné tient largement dedans. */
    private static final int MAX_PROOF_BYTES = 10 * 1024 * 1024;

    @Transactional(readOnly = true)
    public ProofStatus proofsOf(String requestId) {
        PublicRequest r = load(requestId);
        requireProofAccess(r);
        return etatDesPreuves(r);
    }

    /**
     * Verse une preuve au dossier.
     *
     * Déposable par l'administration et par le fournisseur à qui la demande a
     * été transmise : ce sont les deux mains qui exécutent. Le client ne verse
     * rien — il reçoit la prestation, il ne l'atteste pas lui-même, sans quoi
     * la preuve ne prouverait que sa bonne volonté.
     *
     * Le dépôt ne crée aucune réservation et n'en touche aucune : compléter un
     * dossier incomplet se fait sans rouvrir quoi que ce soit.
     */
    @Transactional
    public ProofStatus addProof(String requestId, ProofInput in) {
        PublicRequest r = load(requestId);
        UserAccount me = currentUser.require();
        boolean destinataire = currentUser.isSupplier()
                && r.supplierId != null && r.supplierId.equals(me.id);
        if (!currentUser.isAdmin() && !destinataire) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Seuls VOLTA et le prestataire désigné versent les pièces d'un dossier.");
        }
        if (in == null || !ProofRules.isKnown(in.kind())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Type de pièce inconnu.");
        }
        if (blank(in.contentBase64()) || blank(in.name())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Joignez un fichier pour verser cette pièce.");
        }
        byte[] decoded;
        try {
            decoded = java.util.Base64.getDecoder().decode(in.contentBase64());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le fichier déposé est illisible.");
        }
        if (decoded.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le fichier déposé est vide.");
        }
        if (decoded.length > MAX_PROOF_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le fichier dépasse 10 Mo.");
        }

        RequestProof p = new RequestProof();
        p.id = shortId("prv");
        p.requestId = r.id;
        p.kind = in.kind().trim().toUpperCase();
        p.originalName = in.name().trim();
        p.contentType = blank(in.type()) ? "application/octet-stream" : in.type().trim();
        p.size = decoded.length;
        p.uploadedBy = me.id;
        p.uploadedAt = Instant.now().toString();
        p.note = in.note() == null ? "" : in.note().trim();
        p.contentBase64 = in.contentBase64();
        proofs.save(p);

        trace(r, "Pièce versée : " + ProofRules.label(p.kind) + " — " + p.originalName);
        requests.save(r);
        audit.record("PROOF_ADDED", "REQUEST", r.id, r.reference, ProofRules.label(p.kind));
        return etatDesPreuves(r);
    }

    /** Le fichier lui-même, pour qui a le droit de le lire. */
    @Transactional(readOnly = true)
    public DownloadedFile downloadProof(String proofId) {
        RequestProof p = proofs.findById(proofId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pièce introuvable"));
        requireProofAccess(load(p.requestId));
        try {
            return new DownloadedFile(java.util.Base64.getDecoder().decode(p.contentBase64),
                    p.contentType, p.originalName);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "La pièce enregistrée est illisible.");
        }
    }

    /**
     * L'administration, le prestataire désigné, le client du dossier.
     *
     * Écrit en liste d'exceptions : tout autre compte est refusé. Dans l'autre
     * sens, un rôle ajouté demain lirait les pièces de tout le monde sans que
     * personne n'ait rien décidé.
     */
    private void requireProofAccess(PublicRequest r) {
        UserAccount me = currentUser.require();
        if (currentUser.isAdmin()) {
            return;
        }
        if (currentUser.isSupplier() && r.supplierId != null && r.supplierId.equals(me.id)) {
            return;
        }
        if (appartientA(r, me)) {
            return;
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "Les pièces de ce dossier ne vous sont pas accessibles.");
    }

    private ProofStatus etatDesPreuves(PublicRequest r) {
        List<RequestProof> versees = proofs.findByRequestIdOrderByUploadedAtAsc(r.id);
        Set<String> presentes = versees.stream().map(p -> p.kind).collect(Collectors.toSet());
        List<String> manquantes = ProofRules.requiredFor(r.kind).stream()
                .filter(k -> !presentes.contains(k))
                .toList();
        return new ProofStatus(
                versees.stream().map(ProofView::of).toList(),
                manquantes,
                manquantes.stream().map(ProofRules::label).toList(),
                manquantes.isEmpty());
    }

    /** La prestation commence, puis s'achève. Même main que la proposition. */
    @Transactional
    public AdminView setMission(String id, boolean termine) {
        AdminView vue = avancerMission(id, termine);
        if (emails != null) emails.requestProgress(load(id), termine);
        return vue;
    }

    /** Sans e-mail : la réservation, quand c'est elle qui avance, écrit déjà au client. */
    private AdminView avancerMission(String id, boolean termine) {
        UserAccount me = currentUser.require();
        PublicRequest r = load(id);
        boolean destinataire = currentUser.isSupplier()
                && r.supplierId != null && r.supplierId.equals(me.id);
        if (!currentUser.isAdmin() && !destinataire) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cette demande ne vous appartient pas");
        }
        String target = termine ? RequestWorkflow.DONE : RequestWorkflow.MISSION;
        RequestWorkflow.checkTransition(r.status, target);

        /*
         * Une pièce manquante ne bloque personne.
         *
         * Le bon signé n'arrive pas toujours : ni VOLTA ni le prestataire ne
         * doivent garder un dossier ouvert pour un fichier qu'ils n'ont pas.
         * L'historique garde seulement la pièce qui manquait.
         */
        String sansPieces = "";
        if (termine) {
            ProofStatus etat = etatDesPreuves(r);
            if (!etat.closable()) {
                sansPieces = "sans pièce : " + String.join(", ", etat.missingLabels());
            }
        }

        r.status = target;
        trace(r, (termine ? "Prestation terminée" : "Prestation démarrée")
                + (sansPieces.isEmpty() ? "" : " (" + sansPieces + ")"));
        r = requests.save(r);
        audit.record("REQUEST_" + target, "REQUEST", r.id, r.reference, sansPieces);
        accorderReservation(r, termine);
        return AdminView.of(r);
    }

    /**
     * La réservation ouverte par la demande avance avec elle.
     *
     * Sans ce lien, clôturer la demande laissait sa réservation « confirmée »
     * pour toujours. Une réservation annulée ou déjà close ne bouge pas.
     */
    private void accorderReservation(PublicRequest r, boolean termine) {
        RentalRequest resa = r.rentalRequestId == null ? null : rentals.findById(r.rentalRequestId).orElse(null);
        if (resa == null || RentalWorkflow.isTerminal(resa.status)) return;
        String cible = termine ? RentalWorkflow.COMPLETED : RentalWorkflow.IN_PROGRESS;
        if (cible.equals(resa.status)) return;
        resa.status = cible;
        resa.updatedAt = today();
        rentals.save(resa);
        audit.record(termine ? "RENTAL_COMPLETED" : "RENTAL_STARTED", "RENTAL_REQUEST", resa.id, resa.reference,
                "avec la demande " + r.reference);
    }

    /**
     * L'inverse : VOLTA démarre ou clôt depuis l'écran des réservations, la
     * demande d'origine suit. Une demande déjà finie, ou une réservation prise
     * au catalogue sans demande, ne change rien.
     */
    @Transactional
    public void suivreReservation(String rentalId, boolean termine) {
        requests.findFirstByRentalRequestId(rentalId).ifPresent(r -> {
            boolean attend = RequestWorkflow.VALIDATED.equals(r.status) || RequestWorkflow.MATCHED.equals(r.status)
                    || (termine && RequestWorkflow.MISSION.equals(r.status));
            if (attend) avancerMission(r.id, termine);
        });
    }

    /**
     * Les demandes transmises au fournisseur connecté.
     *
     * Il ne voit que ce que l'administration lui a passé : une demande non
     * transmise n'existe pas pour lui, et celle reprise en charge par VOLTA
     * disparaît de sa liste puisque son identifiant en a été retiré.
     */
    @Transactional(readOnly = true)
    public List<AdminView> listForSupplier() {
        UserAccount me = currentUser.requireRole(CurrentUser.ROLE_SUPPLIER);
        return requests.findBySupplierIdOrderByCreatedAtDesc(me.id).stream()
                .map(AdminView::of)
                .map(PublicRequestService::sansIdentiteDuClient)
                .toList();
    }

    /**
     * Ce qu'un fournisseur reçoit d'une demande : le besoin, pas le demandeur.
     *
     * L'{@link AdminView} porte le nom, la société, le téléphone et l'adresse
     * du déposant. C'est la vue de l'administration, qui arbitre et doit voir
     * les deux côtés. La servir telle quelle au fournisseur lui donnait de quoi
     * appeler directement — et VOLTA, qui se porte garante de la prestation, ne
     * peut le faire que sur ce qui passe par elle.
     *
     * Les notes internes partent avec : elles sont le carnet de l'équipe.
     *
     * Le sujet, le lieu et les réponses du formulaire restent — c'est ce qui
     * permet de chiffrer. Un fournisseur à qui l'on cacherait aussi le besoin
     * n'aurait rien à proposer.
     */
    private static AdminView sansIdentiteDuClient(AdminView v) {
        return new AdminView(v.id(), v.reference(), v.kind(), v.intent(), v.subject(),
                new ContactInput("Client VOLTA", "Client VOLTA", "", "", v.contact().city()),
                v.location(), v.status(), v.priority(), null, sansCoordonnees(v.payload()), "",
                null, v.createdAt(), v.updatedAt(), null, null, null,
                v.supplierId(), v.offerAmount(), v.orderedAt(), v.pricing(),
                v.managementMode(), v.supplierDecision(), v.clientSignedAt(), v.offerDetail());
    }

    /** Le formulaire recopie les coordonnées du client dans ses réponses : elles ne partent pas non plus. */
    private static Map<String, String> sansCoordonnees(Map<String, String> payload) {
        if (payload == null) return null;
        Map<String, String> besoin = new java.util.LinkedHashMap<>(payload);
        besoin.keySet().removeIf(k -> k.startsWith("contact"));
        return besoin;
    }

    /** Vrai si la demande est celle de ce compte — par le lien, le courriel ou le numéro. */
    private boolean appartientA(PublicRequest r, UserAccount me) {
        if (r.clientId != null && r.clientId.equals(me.id)) {
            return true;
        }
        if (!blank(me.email) && me.email.trim().equalsIgnoreCase(r.contactEmail)) {
            return true;
        }
        return !blank(me.phone) && me.phone.trim().equals(r.contactPhone);
    }

    /** Une ligne au journal interne du dossier, datée. */
    /** Clôturer deux fois ne doit pas effacer l'étape retenue la première. */
    private static void retenirDerniereEtape(PublicRequest r) {
        if (!RequestWorkflow.CLOSED.equals(r.status)) r.statusBeforeClosing = r.status;
    }

    private void trace(PublicRequest r, String ligne) {
        r.notes = (blank(r.notes) ? "" : r.notes + System.lineSeparator())
                + "[" + today() + "] " + ligne;
        r.updatedAt = Instant.now().toString();
    }

    public AdvanceResult advance(String id, String status, String notes) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        PublicRequest r = load(id);
        String target = status == null ? null : status.trim().toUpperCase();
        RequestWorkflow.checkTransition(r.status, target);

        String previous = r.status;
        if (RequestWorkflow.CLOSED.equals(target)) retenirDerniereEtape(r);
        r.status = target;
        if (!RequestWorkflow.CLOSED.equals(target)) r.statusBeforeClosing = null;
        if (!blank(notes)) {
            r.notes = (blank(r.notes) ? "" : r.notes + "\n")
                    + "[" + today() + " · " + target + "] " + notes.trim();
        }

        // Le compte d'équipe technique ne s'ouvre qu'aux candidats orientés
        // vers ce métier. Un consultant, en stage ou externe, est validé sans
        // recevoir un accès de technicien : jusqu'ici tout candidat validé en
        // devenait un, quelle que soit la décision prise en entretien.
        ProvisionedAccount account = null;
        if (RequestWorkflow.VALIDATED.equals(target) && INTENT_JOIN_TECHNICAL_TEAM.equals(r.intent)
                && blank(r.createdUserId) && opensTechnicalAccount(r.orientation)) {
            account = provisionTechnicalAccount(r);
        }
        // Un compte ouvert à l'instant a déjà reçu son e-mail de bienvenue.
        if (RequestWorkflow.VALIDATED.equals(target) && INTENT_JOIN_TECHNICAL_TEAM.equals(r.intent)
                && account == null && emails != null) {
            boolean technicien = !blank(r.createdUserId) && users.findById(r.createdUserId)
                    .map(u -> CurrentUser.ROLE_TECHNICAL.equalsIgnoreCase(u.role)).orElse(false);
            emails.candidate(r, "Votre candidature est acceptée", technicien
                    ? "Votre compte VOLTA est maintenant un compte technicien. Reconnectez-vous avec vos identifiants habituels."
                    : "Bienvenue chez VOLTA. L'équipe vous contacte pour la suite.", Map.of());
        }

        r.updatedAt = Instant.now().toString();
        r = requests.save(r);
        audit.record("REQUEST_" + target, "REQUEST", r.id, r.reference, previous + " vers " + target);
        // La note reste interne : le candidat apprend la décision, pas le commentaire.
        if (RequestWorkflow.SEARCHING.equals(target) && emails != null && INTENT_JOIN_TECHNICAL_TEAM.equals(r.intent)) {
            emails.candidate(r, "Votre candidature est retenue",
                    "VOLTA a étudié votre dossier et souhaite aller plus loin. L'équipe vous contacte pour un entretien.", Map.of());
        }
        if (RequestWorkflow.CLOSED.equals(target) && !RequestWorkflow.CLOSED.equals(previous) && emails != null) {
            emails.requestClosed(r, blank(notes) ? null : notes.trim(), false);
        }
        return new AdvanceResult(AdminView.of(r), account);
    }

    /**
     * Le compte client qui a servi à postuler, et à rien d'autre.
     *
     * Une adresse écrite dans le formulaire ne suffit pas : seul le compte
     * connecté au dépôt est transformé. Un client qui a des devis ou des
     * achats garderait ses dossiers hors de vue : l'équipe décide alors.
     */
    private boolean devientTechnicien(UserAccount compte, PublicRequest r) {
        return CurrentUser.ROLE_CLIENT.equalsIgnoreCase(compte.role) && compte.suspendedAt == null
                && compte.id.equals(r.clientId)
                && !requests.existsByClientIdAndIntentNot(compte.id, INTENT_JOIN_TECHNICAL_TEAM)
                && achats.findByClientIdOrderByCreatedAtDesc(compte.id).isEmpty();
    }

    @org.springframework.beans.factory.annotation.Autowired
    private ci.volta.backend.repository.PurchaseRequestRepository achats;

    /**
     * Ouvre un accès au candidat dont la candidature technique vient d'être
     * validée : sans lui, l'équipe technique nouvellement recrutée ne peut ni
     * se connecter, ni recevoir de mission.
     *
     * Un email déjà inscrit garde son compte existant — la validation ne le
     * remplace pas, elle se contente de lier le dossier au compte qui existe
     * déjà, pour que l'idempotence ne dépende pas de deviner s'il l'a créé lui.
     */
    private ProvisionedAccount provisionTechnicalAccount(PublicRequest r) {
        var existing = users.findByEmailIgnoreCase(r.contactEmail);
        if (existing.isPresent()) {
            UserAccount compte = existing.get();
            r.createdUserId = compte.id;
            if (devientTechnicien(compte, r)) {
                compte.role = CurrentUser.ROLE_TECHNICAL;
                users.save(compte);
                audit.record("USER_ROLE_CHANGED", "USER", compte.id, compte.email, "CLIENT vers TECHNICAL");
                r.notes = (blank(r.notes) ? "" : r.notes + "\n")
                        + "[" + today() + "] Le compte du candidat (" + compte.email + ") devient « Équipe technique ».";
                return null;
            }
            r.notes = (blank(r.notes) ? "" : r.notes + "\n")
                    + "[" + today() + "] Compte existant réutilisé (" + r.contactEmail + ")."
                    + (CurrentUser.ROLE_TECHNICAL.equalsIgnoreCase(existing.get().role) ? ""
                        : " Pour lui confier des vérifications, passez-le en « Équipe technique » dans Utilisateurs.");
            return null;
        }

        String rawPassword = generateTemporaryPassword();
        UserAccount account = new UserAccount();
        account.id = shortId("u");
        account.name = r.contactName;
        account.role = CurrentUser.ROLE_TECHNICAL;
        account.company = blank(r.contactCompany) ? r.payload.getOrDefault("specialty", "") : r.contactCompany;
        account.email = r.contactEmail;
        account.phone = r.contactPhone;
        account.city = blank(r.contactCity) ? r.location : r.contactCity;
        account.passwordHash = authService.encodePassword(rawPassword);
        // Compte ouvert par VOLTA à partir d'une candidature validée : tenu pour vérifié.
        account.emailVerifiedAt = java.time.Instant.now();
        // La clé de connexion par téléphone, si le numéro est libre.
        String cle = ci.volta.backend.domain.PhoneKey.of(account.phone);
        if (cle != null && users.findByPhoneKey(cle).isEmpty()) account.phoneKey = cle;
        account = users.save(account);
        if (emails != null) VoltaService.bienvenueTechnicien(emails, account);

        r.createdUserId = account.id;
        r.notes = (blank(r.notes) ? "" : r.notes + "\n")
                + "[" + today() + "] Compte équipe technique créé (" + account.email + ").";
        audit.record("REQUEST_ACCOUNT_CREATED", "REQUEST", r.id, r.reference, "Compte " + account.id + " créé");

        return new ProvisionedAccount(account.email, rawPassword, account.role);
    }

    /** Alphabet sans I, O, 0 ni 1 : un mot de passe temporaire se recopie aussi à la main. */
    private String generateTemporaryPassword() {
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder(12);
        for (int i = 0; i < 12; i++) {
            sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    @Transactional(readOnly = true)
    public DownloadedFile downloadAttachment(String requestId, String attachmentId) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        RequestAttachment a = attachments.findById(attachmentId)
                .filter(found -> requestId.equals(found.requestId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Pièce jointe introuvable."));
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(a.contentBase64);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Pièce jointe corrompue.");
        }
        return new DownloadedFile(bytes, a.contentType, a.originalName);
    }

    private PublicRequest load(String id) {
        return requests.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Demande introuvable : " + id));
    }
}
