package ci.volta.backend.messaging;

import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.PublicRequest;
import ci.volta.backend.model.PurchaseRequest;
import ci.volta.backend.model.RentalRequest;
import ci.volta.backend.model.SaleListing;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.verification.RequestEmails;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

/**
 * Les e-mails qui suivent une demande, une réservation ou une commande Market,
 * envoyés au client ET à l'équipe VOLTA ({@code ADMIN_NOTIFICATION_EMAILS}).
 *
 * <p>Deux versions du même e-mail : le client reçoit l'essentiel et le bouton
 * vers son suivi ; l'équipe reçoit en plus les coordonnées du client et un
 * lien direct vers la console. Envois après le commit (Brevo) : une
 * transaction annulée n'envoie rien, une panne n'annule rien.
 *
 * <p>Un client sans adresse (ancien compte de particulier) : seule l'équipe
 * reçoit l'e-mail.
 */
@Component
public class TransactionEmails {

    /** Une pièce jointe éventuelle (le contrat), commune aux deux versions. */
    public record File(String name, byte[] content) {
    }

    private final BrevoService brevo;
    private final AdminRecipients admins;
    private final String site;

    public TransactionEmails(BrevoService brevo, AdminRecipients admins,
                             @Value("${volta.site-url:https://www.voltaci.com}") String site) {
        this.brevo = brevo;
        this.admins = admins;
        this.site = site == null || site.isBlank() ? EmailLayout.SITE : site.trim().replaceAll("/+$", "");
    }

    // ------------------------------------------------------------------ outils

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    public String consoleLink(String path, String reference) {
        return site + path + "?ref=" + enc(reference);
    }

    private static boolean has(String s) {
        return s != null && !s.isBlank();
    }

    /** Le contact du client, pour l'équipe seulement. */
    public record Contact(String name, String company, String phone, String email, String city) {
        static Contact of(PublicRequest r) {
            return new Contact(r.contactName, r.contactCompany, r.contactPhone, r.contactEmail, r.contactCity);
        }

        static Contact of(RentalRequest r, UserAccount client) {
            return new Contact(has(r.clientName) ? r.clientName : client == null ? null : client.name,
                    client == null ? null : client.company,
                    has(r.clientPhone) ? r.clientPhone : client == null ? null : client.phone,
                    has(r.clientEmail) ? r.clientEmail : client == null ? null : client.email,
                    client == null ? null : client.city);
        }

        static Contact of(PurchaseRequest p) {
            return new Contact(p.contactName, p.contactCompany, p.contactPhone, p.contactEmail, p.contactCity);
        }
    }

    /**
     * Envoie la version client (si l'adresse existe) et la version équipe.
     *
     * @param build remplit le contenu commun ; la version équipe y ajoute le contact et le lien console
     */
    public void send(String template, String subject, Contact contact, String clientButton, String clientUrl,
                     String consoleUrl, Consumer<EmailLayout.Content> build, String title, List<File> files) {
        List<BrevoService.Attachment> att = files == null ? List.of()
                : files.stream().map(f -> new BrevoService.Attachment(f.name(), f.content())).toList();

        if (contact != null && has(contact.email())) {
            EmailLayout.Content c = EmailLayout.Content.titled(title);
            build.accept(c);
            if (clientUrl != null) c.button(clientButton, clientUrl);
            brevo.send(new BrevoService.Email(template,
                    List.of(new BrevoService.Recipient(contact.email(), contact.name())),
                    subject, c.html(), c.text(), att));
        }

        EmailLayout.Content a = EmailLayout.Content.titled(title);
        build.accept(a);
        if (contact != null) {
            a.row("Client", contact.name())
             .row("Société", contact.company())
             .row("Téléphone", contact.phone())
             .row("E-mail", has(contact.email()) ? contact.email() : "Aucune adresse")
             .row("Ville", contact.city());
        }
        a.button("Ouvrir dans la console", consoleUrl);
        brevo.send(new BrevoService.Email(template + ".admin", admins.recipients(), subject, a.html(), a.text(), att));
    }

    /**
     * Un message à un seul compte (fournisseur, technicien), sans copie à
     * l'équipe : c'est elle qui vient d'agir. Sans adresse, rien ne part.
     */
    public void toUser(String template, UserAccount u, String subject, String title, String text,
                       java.util.Map<String, String> rows, String button, String path) {
        if (u == null || !has(u.email)) return;
        EmailLayout.Content c = EmailLayout.Content.titled(title).paragraph(text);
        rows.forEach(c::row);
        c.button(button, site + path);
        brevo.send(new BrevoService.Email(template, List.of(new BrevoService.Recipient(u.email, u.name)),
                "VOLTA | " + subject, c.html(), c.text(), List.of()));
    }

    private static String objet(String message) {
        String s = message.replaceAll("\\s+", " ").trim();
        return "VOLTA | " + (s.length() > 120 ? s.substring(0, 119) + "…" : s);
    }

    private static String phrase(String message) {
        String s = message.trim();
        return s.matches("(?s).*[.!?]$") ? s : s + ".";
    }

    /** Une notification de l'espace, doublée d'un e-mail à la même personne. */
    public void notice(UserAccount u, String message, String path) {
        if (u == null || !has(u.email)) return;
        EmailLayout.Content c = EmailLayout.Content.titled("Du nouveau sur VOLTA").paragraph(phrase(message))
                .button("Ouvrir mon espace", site + path);
        brevo.send(new BrevoService.Email("account.notice", List.of(new BrevoService.Recipient(u.email, u.name)),
                objet(message), c.html(), c.text(), List.of()));
    }

    /** Un événement que l'équipe VOLTA doit traiter. */
    public void team(String message, String path) {
        EmailLayout.Content c = EmailLayout.Content.titled("À traiter").paragraph(phrase(message))
                .button("Ouvrir dans la console", site + path);
        brevo.send(new BrevoService.Email("team.notice", admins.recipients(), objet(message), c.html(), c.text(), List.of()));
    }

    /** La prestation commence ou s'achève : le client le sait sans rouvrir son espace. */
    public void requestProgress(PublicRequest r, boolean termine) {
        send(termine ? "request.done" : "request.started",
                "VOLTA | Prestation " + r.reference + (termine ? " terminée" : " démarrée"), Contact.of(r),
                "Suivre ma demande", track(r), consoleLink("/admin/demandes", r.reference),
                c -> requestRows(c, r, termine ? "Prestation terminée" : "Prestation en cours"),
                termine ? "Prestation terminée" : "Prestation démarrée", List.of());
    }

    /** Au candidat, qu'il ait un compte ou non : son entretien, puis la réponse. */
    public void candidate(PublicRequest r, String subject, String text, java.util.Map<String, String> rows) {
        if (!has(r.contactEmail)) return;
        EmailLayout.Content c = EmailLayout.Content.titled(subject).paragraph(text).row("Référence", r.reference);
        rows.forEach(c::row);
        c.button("Suivre ma candidature", track(r));
        brevo.send(new BrevoService.Email("candidate", List.of(new BrevoService.Recipient(r.contactEmail, r.contactName)),
                "VOLTA | " + subject + " — " + r.reference, c.html(), c.text(), List.of()));
    }

    /** Un dossier de pièces attend la vérification de l'équipe. */
    public void documentsToCheck(UserAccount u) {
        EmailLayout.Content c = EmailLayout.Content.titled("Pièces à vérifier")
                .paragraph("Un compte a déposé ses pièces : elles attendent votre vérification.")
                .row("Structure", has(u.company) ? u.company : u.name)
                .row("RCCM", u.rccm).row("DFE", u.dfe)
                .button("Ouvrir dans la console", site + "/admin/entreprises");
        brevo.send(new BrevoService.Email("documents.admin", admins.recipients(),
                "VOLTA | Pièces à vérifier", c.html(), c.text(), List.of()));
    }

    // ------------------------------------------------------------------ demandes publiques

    private static String intentLabel(PublicRequest r) {
        return has(r.subject) ? r.subject : r.intent;
    }

    /**
     * Le détail d'une commande au prix catalogue, tel qu'il a été figé : les
     * e-mails ne le recalculent jamais à partir du catalogue.
     */
    static void priceRows(EmailLayout.Content c, PublicRequest r) {
        if (r.unitPriceSnapshot == null || r.totalAmount == null) return;
        if (ci.volta.backend.domain.TarifPorteChar.UNITE_KM.equals(r.priceUnit)) {
            c.row("Prix par km", Formats.money(r.unitPriceSnapshot))
             .row("Distance", r.distanceKm + " km")
             .row("Quantité", String.valueOf(r.orderQuantity))
             .row("Sous-total", Formats.money(r.subtotalAmount))
             .row("Complément, minimum hors Abidjan", r.extraFees > 0 ? Formats.money(r.extraFees) : null)
             .row("Total commande", Formats.money(r.totalAmount));
            return;
        }
        int jours = r.durationDays == null ? 1 : r.durationDays;
        boolean heure = "HOUR".equals(r.priceUnit) && r.durationHours != null;
        c.row(heure ? "Prix proposé par défaut / heure" : "Prix proposé par défaut / jour", Formats.money(r.unitPriceSnapshot))
         .row("Durée", heure ? r.durationHours + " h (" + jours + (jours > 1 ? " jours)" : " jour)")
                 : jours + (jours > 1 ? " jours" : " jour"))
         .row("Quantité", String.valueOf(r.orderQuantity == null ? 1 : r.orderQuantity))
         .row("Sous-total", Formats.money(r.subtotalAmount))
         .row("Frais supplémentaires", Formats.money(r.extraFees == null ? 0L : r.extraFees))
         .row("Total commande", Formats.money(r.totalAmount));
    }

    private static void requestRows(EmailLayout.Content c, PublicRequest r, String status) {
        if (r.unitPriceSnapshot != null && r.totalAmount != null) {
            c.price(Formats.money(r.totalAmount), "Total commande — prix calculé automatiquement");
            c.row("Référence", r.reference)
             .row("Objet", intentLabel(r))
             .row("Engin", payload(r, "equipmentName") != null ? payload(r, "equipmentName") : payload(r, "equipmentType"))
             .row("Dates", Formats.period(payload(r, "startDate"), payload(r, "endDate")))
             .row("Lieu", r.location);
            priceRows(c, r);
            c.row("Statut", status);
            return;
        }
        c.row("Référence", r.reference)
         .row("Objet", intentLabel(r))
         .row("Engin", payload(r, "equipmentType"))
         .row("Quantité", payload(r, "quantity"))
         .row("Dates", Formats.period(payload(r, "startDate"), payload(r, "endDate")))
         .row("Durée", ci.volta.backend.contract.BesoinClient.duree(r))
         .row("Lieu", r.location)
         .row("Statut", status);
    }

    private static String payload(PublicRequest r, String key) {
        String v = r.payload == null ? null : r.payload.get(key);
        return has(v) ? v.trim() : null;
    }

    private String track(PublicRequest r) {
        return RequestEmails.trackingLink(site, r);
    }

    /** Une ligne par pièce jointe à l'accusé de réception. */
    private static void besoinRow(EmailLayout.Content c, List<File> files) {
        for (File f : files) c.row("Expression du besoin", f.name() + " (joint)");
    }

    public void requestReceived(PublicRequest r, List<File> files) {
        boolean commande = r.unitPriceSnapshot != null && r.totalAmount != null;
        send(commande ? "order.received" : "request.received",
                "VOLTA | " + (commande ? "Nouvelle commande " : "Demande ") + r.reference + " reçue", Contact.of(r),
                "Suivre ma demande", track(r), consoleLink("/admin/demandes", r.reference),
                c -> {
                    requestRows(c, r, commande ? "Commande reçue, en attente d'acceptation par VOLTA" : "Reçue");
                    besoinRow(c, files);
                },
                commande ? "Nouvelle commande" : "Demande reçue", files);
    }

    /** Commande transmise au fournisseur : le besoin et le prix figé, sans l'identité du client. */
    public void orderToSupplier(PublicRequest r, UserAccount supplier) {
        Contact c = new Contact(supplier.name, supplier.company, supplier.phone, supplier.email, supplier.city);
        send("order.supplier", "VOLTA | Commande " + r.reference + " à confirmer", c,
                "Confirmer ou refuser", site + "/supplier/demandes", consoleLink("/admin/demandes", r.reference),
                content -> {
                    content.price(Formats.money(r.totalAmount), "Total commande — prix catalogue");
                    content.row("Référence", r.reference)
                     .row("Engin", payload(r, "equipmentName") != null ? payload(r, "equipmentName") : payload(r, "equipmentType"))
                     .row("Dates", Formats.period(payload(r, "startDate"), payload(r, "endDate")))
                     .row("Lieu", r.location)
                     .row("Client", "Client VOLTA");
                    priceRows(content, r);
                    content.row("Statut", "En attente de votre confirmation");
                }, "Commande à confirmer", List.of());
    }

    /** Réponse du fournisseur : l'équipe VOLTA en est avertie, le client pas encore. */
    public void supplierAnsweredOrder(PublicRequest r, UserAccount supplier, boolean accepted, String motif) {
        Contact c = new Contact(supplier.name, supplier.company, supplier.phone, supplier.email, supplier.city);
        send(accepted ? "order.supplier.accepted" : "order.supplier.refused",
                "VOLTA | " + (r.totalAmount == null ? "Demande " : "Commande ") + r.reference
                        + (accepted ? " confirmée" : " refusée") + " par le fournisseur", c,
                "Mes demandes", site + "/supplier/demandes", consoleLink("/admin/demandes", r.reference),
                content -> {
                    content.row("Référence", r.reference)
                     .row("Total commande", r.totalAmount == null ? null : Formats.money(r.totalAmount))
                     .row("Réponse", accepted ? "Confirmée — VOLTA valide et confirme au client" : "Refusée")
                     .row("Motif", motif);
                }, accepted ? "Commande confirmée" : r.totalAmount == null ? "Demande refusée" : "Commande refusée", List.of());
    }

    public void requestQuoteSent(PublicRequest r) {
        // Le bouton mène là où l'on accepte ; le suivi public ne montre pas le prix.
        send("request.quote", "VOLTA | Proposition pour " + r.reference, Contact.of(r),
                "Voir la proposition", has(r.clientId) ? site + "/client/demandes" : track(r), consoleLink("/admin/demandes", r.reference),
                c -> {
                    c.price(Formats.money(r.offerAmount), "Montant proposé");
                    c.row("Détail du prix", r.offerDetail);
                    requestRows(c, r, "Proposition envoyée, en attente de votre réponse");
                }, "Proposition envoyée", List.of());
    }

    public void requestDeclinedByClient(PublicRequest r, String motif) {
        send("request.declined", "VOLTA | Proposition " + r.reference + " refusée", Contact.of(r),
                "Suivre ma demande", track(r), consoleLink("/admin/demandes", r.reference),
                c -> {
                    if (r.offerAmount != null) c.price(Formats.money(r.offerAmount), "Montant proposé");
                    requestRows(c, r, "Proposition refusée par le client");
                    c.row("Motif", motif);
                }, "Proposition refusée", List.of());
    }

    public void requestClosed(PublicRequest r, String motif, boolean refus) {
        String title = refus ? "Demande refusée" : "Demande clôturée";
        send(refus ? "request.refused" : "request.closed",
                "VOLTA | Demande " + r.reference + (refus ? " refusée" : " clôturée"), Contact.of(r),
                "Suivre ma demande", track(r), consoleLink("/admin/demandes", r.reference),
                c -> {
                    requestRows(c, r, refus ? "Refusée par VOLTA" : "Clôturée");
                    c.row("Motif", motif);
                }, title, List.of());
    }

    // ------------------------------------------------------------------ réservations

    static String equipmentLabel(Equipment e) {
        if (e == null) return null;
        String s = e.name == null ? "" : e.name;
        if (has(e.brand) || has(e.model)) s += " (" + ((e.brand == null ? "" : e.brand) + " " + (e.model == null ? "" : e.model)).trim() + ")";
        return s.isBlank() ? null : s;
    }

    private static void rentalRows(EmailLayout.Content c, RentalRequest r, Equipment e, String status) {
        c.row("Référence", r.reference)
         .row("Engin", equipmentLabel(e))
         .row("Dates", Formats.period(r.startDate, r.endDate))
         .row("Lieu", r.location)
         .row("Avec opérateur", r.withOperator ? "Oui" : null)
         .row("Transport", r.transport ? "Oui" : null)
         .row("Statut", status);
    }

    private String rentalsLink() {
        return site + "/client/locations";
    }

    public void rentalReceived(RentalRequest r, Equipment e, UserAccount client) {
        send("rental.received", "VOLTA | Réservation " + r.reference + " reçue", Contact.of(r, client),
                "Suivre ma demande", rentalsLink(), consoleLink("/admin/requests", r.reference),
                c -> rentalRows(c, r, e, "Reçue, en cours de qualification"), "Demande de réservation reçue", List.of());
    }

    public void rentalDeclined(RentalRequest r, Equipment e, UserAccount client) {
        send("rental.declined", "VOLTA | Réservation " + r.reference + " refusée", Contact.of(r, client),
                "Suivre ma demande", rentalsLink(), consoleLink("/admin/requests", r.reference),
                c -> rentalRows(c, r, e, "Engin indisponible"), "Réservation refusée", List.of());
    }

    public void rentalCancelled(RentalRequest r, Equipment e, UserAccount client, String motif) {
        send("rental.cancelled", "VOLTA | Réservation " + r.reference + " annulée", Contact.of(r, client),
                "Suivre ma demande", rentalsLink(), consoleLink("/admin/requests", r.reference),
                c -> {
                    rentalRows(c, r, e, "Annulée");
                    c.row("Motif", motif);
                }, "Réservation annulée", List.of());
    }

    public void rentalStarted(RentalRequest r, Equipment e, UserAccount client) {
        send("rental.started", "VOLTA | Réservation " + r.reference + " démarrée", Contact.of(r, client),
                "Voir ma réservation", rentalsLink(), consoleLink("/admin/requests", r.reference),
                c -> rentalRows(c, r, e, "En cours"), "Prestation démarrée", List.of());
    }

    public void rentalCompleted(RentalRequest r, Equipment e, UserAccount client) {
        send("rental.completed", "VOLTA | Réservation " + r.reference + " terminée", Contact.of(r, client),
                "Suivre ma demande", rentalsLink(), consoleLink("/admin/requests", r.reference),
                c -> rentalRows(c, r, e, "Terminée"), "Réservation terminée", List.of());
    }

    // ------------------------------------------------------------------ Market

    private static void marketRows(EmailLayout.Content c, PurchaseRequest p, SaleListing l, String status) {
        c.row("Référence", p.reference)
         .row("Engin", l == null ? null : l.title)
         .row("Annonce", l == null ? null : l.reference)
         .row("Quantité", p.quantity > 1 ? String.valueOf(p.quantity) : null)
         .row("Livraison", p.deliveryLocation)
         .row("Statut", status);
    }

    private String purchasesLink() {
        return site + "/client/achats";
    }

    public void marketReceived(PurchaseRequest p, SaleListing l, List<File> files) {
        send("market.received", "VOLTA | Commande " + p.reference + " reçue", Contact.of(p),
                "Suivre ma demande", purchasesLink(), consoleLink("/admin/market", p.reference),
                c -> {
                    if (l != null) c.price(Formats.money(l.askingPrice), "Prix affiché");
                    marketRows(c, p, l, "Reçue");
                    besoinRow(c, files);
                }, "Demande d'achat reçue", files);
    }

    public void marketOffer(PurchaseRequest p, SaleListing l) {
        send("market.offer", "VOLTA | Offre pour " + p.reference, Contact.of(p),
                "Voir l'offre", purchasesLink(), consoleLink("/admin/market", p.reference),
                c -> {
                    c.price(Formats.money(p.offerAmount != null ? p.offerAmount : l == null ? null : l.askingPrice), "Prix proposé");
                    marketRows(c, p, l, "Offre envoyée, en attente de votre réponse");
                }, "Offre envoyée", List.of());
    }

    public void marketClosed(PurchaseRequest p, SaleListing l, String motif, boolean refusedByClient) {
        String title = refusedByClient ? "Offre refusée" : "Commande clôturée";
        send(refusedByClient ? "market.declined" : "market.closed",
                "VOLTA | Commande " + p.reference + (refusedByClient ? " : offre refusée" : " clôturée"), Contact.of(p),
                "Suivre ma demande", purchasesLink(), consoleLink("/admin/market", p.reference),
                c -> {
                    if (p.offerAmount != null) c.price(Formats.money(p.offerAmount), "Prix proposé");
                    marketRows(c, p, l, refusedByClient ? "Refusée par le client" : "Clôturée");
                    c.row("Motif", motif);
                }, title, List.of());
    }
}
