package ci.volta.backend.contract;

import ci.volta.backend.messaging.Formats;
import ci.volta.backend.messaging.TransactionEmails;
import ci.volta.backend.model.BookingContract;
import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.PublicRequest;
import ci.volta.backend.model.PurchaseRequest;
import ci.volta.backend.model.RentalRequest;
import ci.volta.backend.model.SaleListing;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.BookingContractRepository;
import ci.volta.backend.repository.EquipmentRepository;
import ci.volta.backend.repository.PublicRequestRepository;
import ci.volta.backend.repository.PurchaseRequestRepository;
import ci.volta.backend.repository.RentalRequestRepository;
import ci.volta.backend.repository.SaleListingRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.security.CurrentUser;
import ci.volta.backend.service.AuditService;
import ci.volta.backend.verification.RequestEmails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Contrats des marchés conclus : généré côté serveur, gardé, envoyé.
 *
 * <ul>
 *   <li>Demande publique : à l'acceptation de la proposition (VALIDATED) ;</li>
 *   <li>Réservation : à la confirmation (CONFIRMED), y compris quand elle naît
 *       d'un devis accepté. Une réservation ouverte par l'acceptation d'une
 *       demande publique n'en reçoit pas un second : le contrat est celui de
 *       la demande ;</li>
 *   <li>Commande Market : à la validation (VALIDATED).</li>
 * </ul>
 *
 * <p>Tout se passe après le commit de l'action métier, dans une transaction à
 * part : une génération ou un envoi qui échoue est journalisé, jamais
 * propagé. L'action du client ou de l'administrateur est déjà enregistrée,
 * et l'administration peut relancer depuis la console.
 *
 * <p>Un seul contrat par objet (contrainte d'unicité) : relancer rend le
 * contrat existant, sans en refaire un autre.
 */
@Service
public class ContractService {

    private static final Logger log = LoggerFactory.getLogger(ContractService.class);
    public static final String VERSION = "2026-12-b";

    private final BookingContractRepository contracts;
    private final PublicRequestRepository requests;
    private final RentalRequestRepository rentals;
    private final PurchaseRequestRepository purchases;
    private final SaleListingRepository listings;
    private final EquipmentRepository equipments;
    private final UserRepository users;
    private final TransactionEmails emails;
    private final AuditService audit;
    private final CurrentUser currentUser;
    private final TransactionTemplate newTx;
    private final String voltaName;
    private final String voltaRccm;
    private final String voltaNcc;
    private final String voltaRepresentative;
    private final String voltaPhone;
    private final String voltaEmail;
    private final String paymentTerms;
    private final String amountNote;
    private final String site;

    public ContractService(BookingContractRepository contracts, PublicRequestRepository requests,
                           RentalRequestRepository rentals, PurchaseRequestRepository purchases,
                           SaleListingRepository listings, EquipmentRepository equipments,
                           UserRepository users, TransactionEmails emails, AuditService audit,
                           CurrentUser currentUser, PlatformTransactionManager tx,
                           @Value("${volta.contrat.partie:VOLTA by Génie Select}") String voltaName,
                           @Value("${volta.societe.rccm:}") String voltaRccm,
                           @Value("${volta.societe.ncc:}") String voltaNcc,
                           @Value("${volta.societe.dirigeant:}") String voltaRepresentative,
                           @Value("${volta.societe.telephone:}") String voltaPhone,
                           @Value("${volta.brevo.sender-email:}") String voltaEmail,
                           @Value("${volta.contrat.paiement:Selon les modalités de la proposition acceptée, sur facture émise par VOLTA by Génie Select. Aucun paiement n'est dû avant réception de la facture.}") String paymentTerms,
                           @Value("${volta.contrat.mention-prix:Montant convenu, en francs CFA. Taxes selon la proposition acceptée.}") String amountNote,
                           @Value("${volta.site-url:https://www.voltaci.com}") String site) {
        this.contracts = contracts;
        this.requests = requests;
        this.rentals = rentals;
        this.purchases = purchases;
        this.listings = listings;
        this.equipments = equipments;
        this.users = users;
        this.emails = emails;
        this.audit = audit;
        this.currentUser = currentUser;
        this.newTx = new TransactionTemplate(tx);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.voltaName = voltaName;
        this.voltaRccm = voltaRccm;
        this.voltaNcc = voltaNcc;
        this.voltaRepresentative = voltaRepresentative;
        this.voltaPhone = blank(voltaPhone) ? "05 00 98 13 13" : voltaPhone.trim();
        this.voltaEmail = blank(voltaEmail) ? "contact@voltaci.com" : voltaEmail.trim();
        this.paymentTerms = paymentTerms;
        this.amountNote = amountNote;
        this.site = blank(site) ? "https://www.voltaci.com" : site.trim().replaceAll("/+$", "");
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    // ------------------------------------------------------------------ déclencheurs

    /** La proposition d'une demande publique vient d'être acceptée. */
    public void publicRequestValidated(String requestId) {
        afterCommit(BookingContract.PUBLIC_REQUEST, requestId, null, null);
    }

    /** Le client vient de passer commande : expression du besoin à l'équipe et au client, après le commit. */
    public void publicRequestOrdered(String requestId) {
        Runnable job = () -> {
            try {
                newTx.executeWithoutResult(s -> requests.findById(requestId).ifPresent(this::emailOrder));
            } catch (RuntimeException e) {
                log.warn("Expression du besoin {} non envoyée : {}", requestId, e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : " " + e.getMessage()));
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    job.run();
                }
            });
        } else {
            job.run();
        }
    }

    /** L'expression du besoin d'une demande, de tout service, générée à la volée dès le dépôt. */
    public Pdf orderForm(PublicRequest r) {
        return new Pdf("VOLTA-expression-du-besoin-" + r.reference + ".pdf", BookingContractPdf.render(orderData(r)));
    }

    /** La même, pour le fournisseur consulté : le besoin entier, sans l'identité du client. */
    public Pdf orderFormForSupplier(PublicRequest r) {
        ContractData d = orderData(r);
        d.clientName = "Client VOLTA";
        d.clientCompany = d.clientPhone = d.clientEmail = d.clientCity = d.clientRccm = null;
        d.details.removeIf(l -> "Raison sociale".equals(l.label()));
        return new Pdf("VOLTA-expression-du-besoin-" + r.reference + ".pdf", BookingContractPdf.render(d));
    }

    /** L'expression du besoin d'un achat Volta Market. */
    public Pdf purchaseNeed(PurchaseRequest p) {
        ContractData d = fromPurchase(p).data;
        boolean commandee = List.of("VALIDATED", "SOLD", "DELIVERED").contains(p.status == null ? "" : p.status);
        enExpression(d, p.reference, p.createdAt, commandee);
        d.detail("Lieu d'utilisation", p.usageLocation)
         .detail("Message", p.message)
         .detail("Demande déposée le", Formats.day(p.createdAt));
        return new Pdf("VOLTA-expression-du-besoin-" + p.reference + ".pdf", BookingContractPdf.render(d));
    }

    /** Pour son acheteur ou pour l'administration. Un autre compte reçoit 404. */
    public Pdf downloadPurchaseNeed(String id) {
        UserAccount me = currentUser.require();
        boolean admin = CurrentUser.ROLE_ADMIN.equals(me.role);
        PurchaseRequest p = purchases.findById(id)
                .filter(x -> admin || (x.clientId != null && x.clientId.equals(me.id)))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Commande introuvable"));
        audit.record("ORDER_FORM_DOWNLOADED", "PURCHASE", p.id, p.reference, admin ? "administration" : "client");
        return purchaseNeed(p);
    }

    /** À joindre à un accusé de réception ; vide si le PDF échoue : le dépôt, lui, ne doit jamais échouer. */
    public List<TransactionEmails.File> besoinJoint(String reference, java.util.function.Supplier<Pdf> pdf) {
        try {
            Pdf p = pdf.get();
            return List.of(new TransactionEmails.File(p.fileName(), p.bytes()));
        } catch (RuntimeException e) {
            log.warn("Expression du besoin {} non générée : {}", reference, e.toString());
            return List.of();
        }
    }

    /**
     * Fait d'un contrat une expression du besoin. Elle ne se signe pas et
     * n'attend aucune validation. Tant que le client n'a pas accepté de prix,
     * elle n'en porte aucun, ni aucune condition de contrat.
     */
    private static void enExpression(ContractData d, String reference, String date, boolean commandee) {
        d.title = "Expression du besoin";
        d.reference = "EB-" + reference;
        d.aSigner = false;
        d.details.removeIf(l -> "Statut".equals(l.label()) || (!commandee && "Détail du prix".equals(l.label())));
        if (!blank(date)) {
            try {
                d.issuedAt = date.length() > 10 ? Instant.parse(date)
                        : LocalDate.parse(date).atStartOfDay(Formats.ZONE).toInstant();
            } catch (RuntimeException ignored) {
                // Date illisible : celle du jour.
            }
        }
        if (commandee) return;
        d.amount = null;
        d.paymentTerms = null;
        d.conditionsTitle = "Et ensuite";
        d.conditions.clear();
        d.conditions.add("VOLTA étudie votre besoin et vous envoie une proposition de prix.");
        d.conditions.add("Vous restez libre de l'accepter ou de la refuser : ce document ne vous engage pas.");
        d.conditions.add("Si vous l'acceptez, VOLTA établit votre contrat. Seul le contrat se signe.");
    }

    private ContractData orderData(PublicRequest r) {
        ContractData d = fromRequest(r).data;
        boolean commandee = r.orderedAt != null;
        enExpression(d, r.reference, commandee ? r.orderedAt : r.createdAt, commandee);
        if (r.unitPriceSnapshot != null) {
            // Le prix catalogue a son propre tableau ; le message du client, lui, manquait.
            d.detail("Description du besoin", payload(r, "description"));
        }
        d.detail("Demande déposée le", commandee ? null : Formats.dayTime(r.createdAt));
        d.detail("Commande passée le", commandee ? Formats.dayTime(r.orderedAt) : null);
        return d;
    }

    private void emailOrder(PublicRequest r) {
        if (r.orderedAt == null) return;
        Built b = fromRequest(r);
        ContractData d = orderData(r);
        Pdf pdf = orderForm(r);
        boolean acceptee = r.unitPriceSnapshot != null && r.rentalRequestId != null;
        emails.send(acceptee ? "order.public_request.accepted" : "order.public_request",
                "VOLTA | Commande " + r.reference + (acceptee ? " acceptée" : " reçue"), b.contact,
                "Suivre ma demande", b.clientUrl, b.consoleUrl, content -> {
                    if (d.amount != null) content.price(Formats.money(d.amount), d.amountNote);
                    for (ContractData.Line l : d.details) content.row(l.label(), l.value());
                    content.row("Expression du besoin", pdf.fileName() + " (joint)");
                }, acceptee ? "Commande acceptée" : "Commande reçue", List.of(new TransactionEmails.File(pdf.fileName(), pdf.bytes())));
        audit.record("ORDER_FORM_EMAILED", "REQUEST", r.id, r.reference, "client et équipe");
    }

    /**
     * Une réservation vient d'être confirmée.
     *
     * @param agreedPrice le prix convenu (devis accepté), ou {@code null}
     * @param priceNote   d'où vient le prix (« Devis DEV-… accepté »)
     */
    public void rentalConfirmed(String rentalId, Long agreedPrice, String priceNote) {
        afterCommit(BookingContract.RENTAL, rentalId, agreedPrice, priceNote);
    }

    /** Une commande Market vient d'être validée par l'acheteur. */
    public void purchaseValidated(String purchaseId) {
        afterCommit(BookingContract.PURCHASE, purchaseId, null, null);
    }

    private void afterCommit(String type, String id, Long price, String note) {
        Runnable job = () -> {
            try {
                newTx.executeWithoutResult(s -> issue(type, id, price, note, true));
            } catch (RuntimeException e) {
                log.warn("Contrat {} {} non généré ou non envoyé : {}", type, id, e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : " " + e.getMessage()));
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    job.run();
                }
            });
        } else {
            job.run();
        }
    }

    // ------------------------------------------------------------------ génération

    /**
     * Rend le contrat de cet objet, en le créant s'il n'existe pas.
     *
     * @param send envoyer le PDF au client et à l'équipe (à la création, ou à la demande de l'admin)
     */
    BookingContract issue(String type, String id, Long price, String note, boolean send) {
        BookingContract existing = contracts.findBySourceTypeAndSourceId(type, id).orElse(null);
        if (existing != null) {
            if (send && existing.emailedAt == null) email(existing);
            return existing;
        }
        Built b = build(type, id, price, note);
        if (b == null) return null;
        byte[] pdf = BookingContractPdf.render(b.data);
        BookingContract c = new BookingContract();
        c.id = "ct-" + UUID.randomUUID();
        c.reference = b.data.reference;
        c.sourceType = type;
        c.sourceId = id;
        c.sourceReference = b.data.sourceReference;
        c.clientUserId = b.clientUserId;
        c.clientName = b.data.clientName;
        c.clientEmail = b.data.clientEmail;
        c.subject = b.data.subject;
        c.amount = b.data.amount;
        c.version = VERSION;
        c.size = pdf.length;
        c.sha256 = sha256(pdf);
        c.createdAt = b.data.issuedAt;
        c.pdfBase64 = Base64.getEncoder().encodeToString(pdf);
        c = contracts.saveAndFlush(c);
        audit.record("CONTRACT_ISSUED", "CONTRACT", c.id, c.reference, type + " " + c.sourceReference);
        if (send) email(c);
        return c;
    }

    private void email(BookingContract c) {
        Built b = build(c.sourceType, c.sourceId, c.amount, null);
        if (b == null) return;
        byte[] pdf = Base64.getDecoder().decode(c.pdfBase64);
        String fileName = "VOLTA-contrat-" + c.sourceReference + ".pdf";
        String title = switch (c.sourceType) {
            case BookingContract.PURCHASE -> "Commande validée";
            case BookingContract.RENTAL -> "Réservation confirmée";
            default -> "Demande validée";
        };
        String subject = "VOLTA | " + switch (c.sourceType) {
            case BookingContract.PURCHASE -> "Commande " + c.sourceReference + " validée";
            case BookingContract.RENTAL -> "Réservation " + c.sourceReference + " confirmée";
            default -> "Demande " + c.sourceReference + " validée";
        };
        ContractData d = b.data;
        // Demande ou achat : l'expression du besoin part avec le contrat, dans le même message.
        List<TransactionEmails.File> pieces = new java.util.ArrayList<>(List.of(new TransactionEmails.File(fileName, pdf)));
        if (BookingContract.PUBLIC_REQUEST.equals(c.sourceType)) {
            requests.findById(c.sourceId).filter(BesoinClient::existe).ifPresent(r ->
                    pieces.addAll(besoinJoint(r.reference, () -> orderForm(r))));
        } else if (BookingContract.PURCHASE.equals(c.sourceType)) {
            purchases.findById(c.sourceId).ifPresent(p ->
                    pieces.addAll(besoinJoint(p.reference, () -> purchaseNeed(p))));
        }
        emails.send("contract." + c.sourceType.toLowerCase(), subject, b.contact, "Suivre ma demande", b.clientUrl,
                b.consoleUrl, content -> {
                    if (d.amount != null) content.price(Formats.money(d.amount), d.amountNote);
                    content.row("Référence", d.sourceReference);
                    for (ContractData.Line l : d.details) {
                        if (!"Référence".equals(l.label())) content.row(l.label(), l.value());
                    }
                    for (TransactionEmails.File f : pieces) {
                        content.row(f.name().startsWith("VOLTA-contrat") ? "Contrat" : "Expression du besoin", f.name() + " (joint)");
                    }
                }, title, pieces);
        c.emailedAt = Instant.now();
        contracts.save(c);
        audit.record("CONTRACT_EMAILED", "CONTRACT", c.id, c.reference, "client et équipe");
    }

    private static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (Exception e) {
            return "";
        }
    }

    private record Built(ContractData data, String clientUserId, TransactionEmails.Contact contact,
                         String clientUrl, String consoleUrl) {
    }

    private ContractData base(String title, String sourceReference) {
        ContractData d = new ContractData();
        d.title = title;
        d.sourceReference = sourceReference;
        d.reference = "CT-" + sourceReference;
        d.issuedAt = Instant.now();
        d.voltaName = voltaName;
        d.voltaRccm = voltaRccm;
        d.voltaNcc = voltaNcc;
        d.voltaRepresentative = voltaRepresentative;
        d.voltaPhone = voltaPhone;
        d.voltaEmail = voltaEmail;
        d.paymentTerms = paymentTerms;
        d.amountNote = amountNote;
        return d;
    }

    private void commonConditions(ContractData d, boolean sale) {
        commonConditions(d, sale, null);
    }

    /** @param service la demande d'origine, quand elle porte sur autre chose qu'un engin ; {@code null} sinon */
    private void commonConditions(ContractData d, boolean sale, PublicRequest service) {
        boolean prestation = service != null && BesoinClient.prestation(service);
        d.conditions.add("Le prix, les dates et les conditions ci-dessus ne peuvent être modifiés que d'un commun accord écrit.");
        d.conditions.add(prestation
                ? "Les frais de déplacement, d'hébergement, de fournitures ou de pièces non mentionnés ci-dessus ne sont pas inclus."
                : "Les frais de transport, de mobilisation, de carburant ou d'opérateur non mentionnés ci-dessus ne sont pas inclus.");
        if (prestation) {
            d.conditions.add("Le client donne accès au site et aux informations nécessaires à la prestation. "
                    + "Il signale sans délai tout incident et formule ses réserves par écrit.");
        } else if (service != null && "BUY_PARTS".equals(service.intent)) {
            d.conditions.add("Le transfert de propriété intervient au paiement complet du prix, sauf accord écrit contraire. "
                    + "Le client vérifie les pièces à la livraison et signale toute réserve par écrit.");
        } else if (sale) {
            d.conditions.add("Le transfert de propriété intervient au paiement complet du prix, sauf accord écrit contraire. "
                    + "Le client vérifie l'engin à la livraison et signale toute réserve par écrit.");
        } else {
            d.conditions.add("L'engin est utilisé conformément à sa destination et aux règles de sécurité. "
                    + "Le client signale sans délai tout incident, panne ou dommage.");
        }
        d.conditions.add("Annulation, report ou prolongation : par écrit à VOLTA (" + voltaPhone + ", " + voltaEmail
                + "), selon les conditions de la proposition acceptée.");
        d.conditions.add("Aucune partie n'est responsable d'un retard causé par la force majeure ; les parties se concertent pour adapter l'opération.");
        d.conditions.add("Droit ivoirien et Actes uniformes OHADA. Règlement amiable sous 30 jours, à défaut juridiction compétente.");
    }

    private Built build(String type, String id, Long price, String note) {
        return switch (type) {
            case BookingContract.PUBLIC_REQUEST -> requests.findById(id).map(this::fromRequest).orElse(null);
            case BookingContract.RENTAL -> rentals.findById(id).map(r -> fromRental(r, price, note)).orElse(null);
            case BookingContract.PURCHASE -> purchases.findById(id).map(this::fromPurchase).orElse(null);
            default -> null;
        };
    }

    private static String payload(PublicRequest r, String key) {
        String v = r.payload == null ? null : r.payload.get(key);
        return blank(v) ? null : v.trim();
    }

    private Built fromRequest(PublicRequest r) {
        boolean sale = r.intent != null && (r.intent.startsWith("BUY_"));
        ContractData d = base(sale ? "Contrat de vente" : "Contrat de prestation", r.reference);
        d.subject = r.subject;
        UserAccount client = r.clientId == null ? null : users.findById(r.clientId).orElse(null);
        d.clientName = r.contactName;
        d.clientCompany = r.contactCompany;
        d.clientPhone = r.contactPhone;
        d.clientEmail = r.contactEmail;
        d.clientCity = r.contactCity;
        d.clientRccm = client == null ? null : client.rccm;
        d.amount = r.offerAmount;
        Equipment e = blank(payload(r, "equipmentId")) ? null : equipments.findById(payload(r, "equipmentId")).orElse(null);
        boolean catalogue = r.unitPriceSnapshot != null && r.totalAmount != null;
        d.detail("Référence", r.reference)
         .detail("Objet", r.subject)
         .detail("Engin", e != null ? e.name : !blank(payload(r, "equipmentName")) ? payload(r, "equipmentName") : payload(r, "equipmentType"))
         .detail("Dates", Formats.period(payload(r, "startDate"), payload(r, "endDate")))
         .detail("Lieu", r.location);
        if (catalogue && ci.volta.backend.domain.TarifPorteChar.UNITE_KM.equals(r.priceUnit)) {
            d.amount = r.totalAmount;
            d.amountNote = Formats.money(r.unitPriceSnapshot) + " par km × " + r.distanceKm + " km"
                    + (r.orderQuantity > 1 ? " × " + r.orderQuantity + " engins" : "")
                    + (r.extraFees > 0 ? ", porté au minimum hors Abidjan" : "")
                    + " — prix catalogue figé à la commande";
            d.detail("Prix par km", Formats.money(r.unitPriceSnapshot))
             .detail("Distance", r.distanceKm + " km")
             .detail("Quantité", String.valueOf(r.orderQuantity))
             .detail("Sous-total", Formats.money(r.subtotalAmount))
             .detail("Complément, minimum hors Abidjan", r.extraFees > 0 ? Formats.money(r.extraFees) : null)
             .detail("Total commande", Formats.money(r.totalAmount))
             .detail("Statut", "Commande acceptée par VOLTA");
        } else if (catalogue) {
            // Le prix figé à la commande, jamais celui du catalogue d'aujourd'hui.
            int jours = r.durationDays == null ? 1 : r.durationDays;
            boolean heure = "HOUR".equals(r.priceUnit) && r.durationHours != null;
            String duree = heure ? r.durationHours + " h (" + jours + (jours > 1 ? " jours)" : " jour)")
                    : jours + (jours > 1 ? " jours" : " jour");
            d.amount = r.totalAmount;
            d.amountNote = Formats.money(r.unitPriceSnapshot) + (heure ? " par heure × " + r.durationHours + " h"
                    : " par jour × " + duree)
                    + (r.orderQuantity != null && r.orderQuantity > 1 ? " × " + r.orderQuantity + " engins" : "")
                    + " — prix catalogue figé à la commande";
            d.detail(heure ? "Prix proposé par défaut / heure" : "Prix proposé par défaut / jour", Formats.money(r.unitPriceSnapshot))
             .detail("Durée", duree)
             .detail("Quantité", String.valueOf(r.orderQuantity == null ? 1 : r.orderQuantity))
             .detail("Sous-total", Formats.money(r.subtotalAmount))
             .detail("Frais supplémentaires", Formats.money(r.extraFees == null ? 0L : r.extraFees))
             .detail("Total commande", Formats.money(r.totalAmount))
             .detail("Statut", "Commande acceptée par VOLTA");
        } else {
            for (ContractData.Line l : BesoinClient.lignes(r)) d.detail(l.label(), l.value());
            d.detail("Détail du prix", r.offerDetail)
             .detail("Statut", "Proposition acceptée par le client");
        }
        commonConditions(d, sale, r);
        return new Built(d, r.clientId, contact(r), RequestEmails.trackingLink(site, r),
                emails.consoleLink("/admin/demandes", r.reference));
    }

    private static TransactionEmails.Contact contact(PublicRequest r) {
        return new TransactionEmails.Contact(r.contactName, r.contactCompany, r.contactPhone, r.contactEmail, r.contactCity);
    }

    private Built fromRental(RentalRequest r, Long price, String note) {
        ContractData d = base("Contrat de location", r.reference);
        Equipment e = blank(r.equipmentId) ? null : equipments.findById(r.equipmentId).orElse(null);
        UserAccount client = blank(r.clientId) ? null : users.findById(r.clientId).orElse(null);
        d.subject = e == null ? "Location d'engin" : "Location : " + e.name;
        d.clientName = !blank(r.clientName) ? r.clientName : client == null ? null : client.name;
        d.clientCompany = client == null ? null : client.company;
        d.clientPhone = !blank(r.clientPhone) ? r.clientPhone : client == null ? null : client.phone;
        d.clientEmail = !blank(r.clientEmail) ? r.clientEmail : client == null ? null : client.email;
        d.clientCity = client == null ? null : client.city;
        d.clientRccm = client == null ? null : client.rccm;
        long days = days(r.startDate, r.endDate);
        if (price != null) {
            d.amount = price;
            if (!blank(note)) d.amountNote = note + ". " + amountNote;
        } else if (e != null && e.pricePerDay > 0 && !ci.volta.backend.domain.TarifPorteChar.concerne(e.categoryId)) {
            d.amount = e.pricePerDay * days;
            d.amountNote = Formats.money(e.pricePerDay) + " par jour × " + days + (days > 1 ? " jours" : " jour")
                    + ". " + amountNote;
        }
        d.detail("Référence", r.reference)
         .detail("Engin", e == null ? null : e.name + (blank(e.brand) ? "" : " — " + e.brand + (blank(e.model) ? "" : " " + e.model)))
         .detail("Dates", Formats.period(r.startDate, r.endDate))
         .detail("Durée", days + (days > 1 ? " jours" : " jour"))
         .detail("Lieu", !blank(r.location) ? r.location : e == null ? null : e.location)
         .detail("Avec opérateur", r.withOperator ? "Oui" : null)
         .detail("Transport", r.transport ? "Demandé" : null)
         .detail("Statut", "Confirmée");
        commonConditions(d, false);
        TransactionEmails.Contact contact = new TransactionEmails.Contact(d.clientName, d.clientCompany, d.clientPhone,
                d.clientEmail, d.clientCity);
        return new Built(d, r.clientId, contact, site + "/client/locations",
                emails.consoleLink("/admin/requests", r.reference));
    }

    static long days(String start, String end) {
        try {
            LocalDate a = LocalDate.parse(start.substring(0, 10));
            LocalDate b = blank(end) ? a : LocalDate.parse(end.substring(0, 10));
            return Math.max(1, ChronoUnit.DAYS.between(a, b) + 1);
        } catch (RuntimeException ex) {
            return 1;
        }
    }

    private Built fromPurchase(PurchaseRequest p) {
        ContractData d = base("Contrat de vente", p.reference);
        SaleListing l = blank(p.listingId) ? null : listings.findById(p.listingId).orElse(null);
        UserAccount client = blank(p.clientId) ? null : users.findById(p.clientId).orElse(null);
        d.subject = l == null ? "Achat d'engin" : "Achat : " + l.title;
        d.clientName = p.contactName;
        d.clientCompany = p.contactCompany;
        d.clientPhone = p.contactPhone;
        d.clientEmail = p.contactEmail;
        d.clientCity = p.contactCity;
        d.clientRccm = client == null ? null : client.rccm;
        d.amount = p.offerAmount != null ? p.offerAmount : l == null ? null : l.askingPrice;
        d.detail("Référence", p.reference)
         .detail("Engin", l == null ? null : l.title)
         .detail("Marque et modèle", l == null ? null : ((blank(l.brand) ? "" : l.brand) + " " + (blank(l.model) ? "" : l.model)).trim())
         .detail("Année", l == null || l.year == null ? null : String.valueOf(l.year))
         .detail("Heures", l == null || l.hours == null ? null : l.hours + " h")
         .detail("Annonce", l == null ? null : l.reference)
         .detail("Quantité", String.valueOf(Math.max(1, p.quantity)))
         .detail("Livraison", p.deliveryLocation)
         .detail("Statut", "Offre acceptée par l'acheteur");
        commonConditions(d, true);
        return new Built(d, p.clientId, new TransactionEmails.Contact(p.contactName, p.contactCompany, p.contactPhone,
                p.contactEmail, p.contactCity), site + "/client/achats", emails.consoleLink("/admin/market", p.reference));
    }

    // ------------------------------------------------------------------ consultation

    public List<BookingContract> mine() {
        UserAccount me = currentUser.require();
        return contracts.findByClientUserIdOrderByCreatedAtDesc(me.id);
    }

    public List<BookingContract> all() {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        return contracts.findAllByOrderByCreatedAtDesc();
    }

    public record Pdf(String fileName, byte[] bytes) {
    }

    /** Le PDF, pour son client ou pour l'administration. Un autre compte reçoit 404. */
    public Pdf download(String id) {
        UserAccount me = currentUser.require();
        BookingContract c = contracts.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Contrat introuvable"));
        boolean admin = CurrentUser.ROLE_ADMIN.equals(me.role);
        if (!admin && (c.clientUserId == null || !c.clientUserId.equals(me.id))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Contrat introuvable");
        }
        audit.record("CONTRACT_DOWNLOADED", "CONTRACT", c.id, c.reference, admin ? "administration" : "client");
        return new Pdf("VOLTA-contrat-" + c.sourceReference + ".pdf", Base64.getDecoder().decode(c.pdfBase64));
    }

    /** Console : le contrat d'un objet, créé s'il manque, et renvoyé par e-mail si demandé. */
    public BookingContract ensure(String type, String sourceId, boolean resend) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        String t = type == null ? "" : type.trim().toUpperCase();
        if (!List.of(BookingContract.PUBLIC_REQUEST, BookingContract.RENTAL, BookingContract.PURCHASE).contains(t)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type de contrat inconnu");
        }
        BookingContract existing = contracts.findBySourceTypeAndSourceId(t, sourceId).orElse(null);
        if (existing != null) {
            if (resend) email(existing);
            return existing;
        }
        BookingContract c = issue(t, sourceId, null, null, true);
        if (c == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Dossier introuvable");
        return c;
    }

    /** Pour les aperçus et les tests : le PDF d'un exemple, sans rien enregistrer. */
    public static byte[] sample(ContractData d) {
        return BookingContractPdf.render(d);
    }

    /** Le contrat d'un objet, s'il existe. */
    public java.util.Optional<BookingContract> forSource(String type, String id) {
        return contracts.findBySourceTypeAndSourceId(type, id);
    }
}
