package ci.volta.backend.previews;

import ci.volta.backend.account.AccountEmails;
import ci.volta.backend.contract.BookingContractPdf;
import ci.volta.backend.contract.ContractData;
import ci.volta.backend.messaging.BrevoService;
import ci.volta.backend.messaging.EmailLayout;
import ci.volta.backend.messaging.TransactionEmails;
import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.PublicRequest;
import ci.volta.backend.model.PurchaseRequest;
import ci.volta.backend.model.RentalRequest;
import ci.volta.backend.model.SaleListing;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.support.RecordingBrevoTransport;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Aperçus des e-mails ({@code email-previews/}) et d'un contrat
 * ({@code contract-previews/}), à la racine du dépôt.
 *
 * Ne tourne qu'à la demande : {@code ./mvnw test -Dtest=PreviewsGenerator -Dvolta.previews=true}.
 * Données d'exemple fictives, aucun envoi (faux transport Brevo).
 */
@SpringBootTest
@EnabledIfSystemProperty(named = "volta.previews", matches = "true")
@TestPropertySource(properties = {
        "volta.brevo.api-key=preview",
        "volta.brevo.sender-email=contact@voltaci.com",
        "volta.mail.admins=contact@voltaci.com,direction@voltaci.com"
})
class PreviewsGenerator {

    @Autowired RecordingBrevoTransport brevo;
    @Autowired TransactionEmails emails;
    @Autowired BrevoService brevoService;

    private final ObjectMapper json = new ObjectMapper();

    private static Path root() {
        return Path.of(System.getProperty("user.dir")).getParent();
    }

    private static PublicRequest demande() {
        PublicRequest r = new PublicRequest();
        r.id = "req-exemple";
        r.reference = "DEM-26-0042";
        r.trackingToken = "EXEMPLE123";
        r.subject = "Pelle sur chenilles 20 t, 2 semaines";
        r.intent = "RENT_EQUIPMENT";
        r.location = "Yopougon, Abidjan";
        r.contactName = "Awa Koné";
        r.contactCompany = "BTP Koné & Fils";
        r.contactPhone = "07 07 12 34 56";
        r.contactEmail = "awa.kone@exemple.ci";
        r.contactCity = "Abidjan";
        r.offerAmount = 1_250_000L;
        r.payload = new LinkedHashMap<>(Map.of("equipmentType", "Pelle sur chenilles 20 t",
                "startDate", "2026-12-15", "endDate", "2026-12-28"));
        return r;
    }

    private static Equipment engin() {
        Equipment e = new Equipment();
        e.id = "eq-exemple";
        e.name = "Pelle Komatsu PC200";
        e.brand = "Komatsu";
        e.model = "PC200-8";
        e.location = "Abidjan";
        e.pricePerDay = 250_000;
        return e;
    }

    private static RentalRequest reservation() {
        RentalRequest r = new RentalRequest();
        r.id = "loc-exemple";
        r.reference = "RES-26-0107";
        r.startDate = "2026-12-15";
        r.endDate = "2026-12-19";
        r.location = "Chantier de Cocody";
        r.withOperator = true;
        r.clientName = "Awa Koné";
        r.clientPhone = "07 07 12 34 56";
        r.clientEmail = "awa.kone@exemple.ci";
        return r;
    }

    private static UserAccount client() {
        UserAccount u = new UserAccount();
        u.id = "u-exemple";
        u.name = "Awa Koné";
        u.company = "BTP Koné & Fils";
        u.email = "awa.kone@exemple.ci";
        u.phone = "07 07 12 34 56";
        u.city = "Abidjan";
        u.role = "CLIENT";
        u.clientType = "ENTREPRISE";
        return u;
    }

    private static SaleListing annonce() {
        SaleListing l = new SaleListing();
        l.id = "lst-exemple";
        l.reference = "ANN-26-0018";
        l.title = "Chargeuse Caterpillar 950H";
        l.brand = "Caterpillar";
        l.model = "950H";
        l.year = 2017;
        l.hours = 6200;
        l.askingPrice = 42_000_000L;
        return l;
    }

    private static PurchaseRequest commande() {
        PurchaseRequest p = new PurchaseRequest();
        p.id = "ach-exemple";
        p.reference = "ACH-26-0009";
        p.contactName = "Awa Koné";
        p.contactCompany = "BTP Koné & Fils";
        p.contactPhone = "07 07 12 34 56";
        p.contactEmail = "awa.kone@exemple.ci";
        p.contactCity = "Abidjan";
        p.deliveryLocation = "Port de San-Pédro";
        p.quantity = 1;
        p.offerAmount = 40_500_000L;
        return p;
    }

    static ContractData exemple() {
        ContractData d = new ContractData();
        d.title = "Contrat de location";
        d.reference = "CT-RES-26-0107";
        d.sourceReference = "RES-26-0107";
        d.issuedAt = Instant.parse("2026-12-15T09:30:00Z");
        d.clientName = "Awa Koné";
        d.clientCompany = "BTP Koné & Fils";
        d.clientPhone = "07 07 12 34 56";
        d.clientEmail = "awa.kone@exemple.ci";
        d.clientCity = "Abidjan";
        d.clientRccm = "CI-ABJ-2021-B-00000";
        d.voltaName = "VOLTA by Génie Select";
        d.voltaPhone = "05 00 98 13 13";
        d.voltaEmail = "contact@voltaci.com";
        d.subject = "Location : Pelle Komatsu PC200";
        d.amount = 1_250_000L;
        d.amountNote = "250 000 FCFA par jour × 5 jours. Montant convenu, en francs CFA. Taxes selon la proposition acceptée.";
        d.paymentTerms = "Selon les modalités de la proposition acceptée, sur facture émise par VOLTA by Génie Select. "
                + "Aucun paiement n'est dû avant réception de la facture.";
        d.detail("Référence", "RES-26-0107")
         .detail("Engin", "Pelle Komatsu PC200 — Komatsu PC200-8")
         .detail("Dates", "du mar. 15 déc. 2026 au sam. 19 déc. 2026")
         .detail("Durée", "5 jours")
         .detail("Lieu", "Chantier de Cocody")
         .detail("Avec opérateur", "Oui")
         .detail("Statut", "Confirmée");
        d.conditions.add("Le prix, les dates et les conditions ci-dessus ne peuvent être modifiés que d'un commun accord écrit.");
        d.conditions.add("Les frais de transport, de mobilisation, de carburant ou d'opérateur non mentionnés ci-dessus ne sont pas inclus.");
        d.conditions.add("L'engin est utilisé conformément à sa destination et aux règles de sécurité. Le client signale sans délai tout incident, panne ou dommage.");
        d.conditions.add("Annulation, report ou prolongation : par écrit à VOLTA (05 00 98 13 13, contact@voltaci.com), selon les conditions de la proposition acceptée.");
        d.conditions.add("Aucune partie n'est responsable d'un retard causé par la force majeure ; les parties se concertent pour adapter l'opération.");
        d.conditions.add("Droit ivoirien et Actes uniformes OHADA. Règlement amiable sous 30 jours, à défaut juridiction compétente.");
        return d;
    }

    @Test
    void generate() throws Exception {
        brevo.reset();
        PublicRequest r = demande();
        RentalRequest loc = reservation();
        UserAccount u = client();

        // Comptes.
        send("account.signup.code", "VOLTA | Code de confirmation", AccountEmails.signupCode("482913", 10));
        send("account.reset.code", "VOLTA | Code de réinitialisation", AccountEmails.resetCode("731058", 10));
        send("account.welcome", "VOLTA | Bienvenue", AccountEmails.welcome(u));
        send("account.password.changed", "VOLTA | Votre mot de passe a été modifié",
                AccountEmails.passwordChanged(u, Instant.parse("2026-12-15T14:05:00Z"), "Chrome sur Android"));

        // Demandes, réservations, Market (versions client et équipe).
        emails.requestReceived(r, java.util.List.of());
        emails.requestQuoteSent(r);
        emails.requestDeclinedByClient(r, "Budget dépassé");
        emails.requestClosed(r, "Aucun engin disponible à ces dates", true);
        emails.requestClosed(r, null, false);
        emails.rentalReceived(loc, engin(), u);
        emails.rentalDeclined(loc, engin(), u);
        emails.rentalCancelled(loc, engin(), u, "Engin immobilisé pour panne");
        emails.rentalCompleted(loc, engin(), u);
        emails.marketReceived(commande(), annonce(), java.util.List.of());
        emails.marketOffer(commande(), annonce());
        emails.marketClosed(commande(), annonce(), "Trouvé ailleurs", true);

        // Contrat : e-mail avec la pièce jointe, et le PDF lui-même.
        byte[] pdf = BookingContractPdf.render(exemple());
        emails.send("contract.rental", "VOLTA | Réservation RES-26-0107 confirmée",
                new TransactionEmails.Contact("Awa Koné", "BTP Koné & Fils", "07 07 12 34 56", "awa.kone@exemple.ci", "Abidjan"),
                "Suivre ma demande", EmailLayout.SITE + "/client/locations",
                emails.consoleLink("/admin/requests", "RES-26-0107"),
                c -> c.price("1 250 000 FCFA", "250 000 FCFA par jour × 5 jours")
                        .row("Référence", "RES-26-0107")
                        .row("Engin", "Pelle Komatsu PC200")
                        .row("Dates", "du mar. 15 déc. 2026 au sam. 19 déc. 2026")
                        .row("Lieu", "Chantier de Cocody")
                        .row("Statut", "Confirmée")
                        .row("Contrat", "VOLTA-contrat-RES-26-0107.pdf (joint)"),
                "Réservation confirmée", List.of(new TransactionEmails.File("VOLTA-contrat-RES-26-0107.pdf", pdf)));

        Path mails = root().resolve("email-previews");
        Files.createDirectories(mails);
        StringBuilder index = new StringBuilder("<!doctype html><html lang=\"fr\"><meta charset=\"utf-8\"><title>Aperçus des e-mails VOLTA</title>"
                + "<body style=\"font-family:Arial,sans-serif;max-width:720px;margin:24px auto\"><h1>Aperçus des e-mails VOLTA</h1><ul>");
        for (RecordingBrevoTransport.Call call : brevo.to("/smtp/email")) {
            JsonNode n = json.readTree(call.json());
            String tag = n.path("tags").path(0).asText();
            String name = tag.replace('.', '-');
            Files.writeString(mails.resolve(name + ".html"), n.path("htmlContent").asText(), StandardCharsets.UTF_8);
            Files.writeString(mails.resolve(name + ".txt"), "Objet : " + n.path("subject").asText() + "\n\n"
                    + n.path("textContent").asText(), StandardCharsets.UTF_8);
            index.append("<li><a href=\"").append(name).append(".html\">").append(EmailLayout.esc(n.path("subject").asText()))
                 .append("</a> <small>(").append(tag).append(", <a href=\"").append(name).append(".txt\">texte</a>)</small></li>");
        }
        index.append("</ul></body></html>");
        Files.writeString(mails.resolve("index.html"), index.toString(), StandardCharsets.UTF_8);

        Path contracts = root().resolve("contract-previews");
        Files.createDirectories(contracts);
        Files.write(contracts.resolve("contrat-exemple.pdf"), pdf);
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDFRenderer renderer = new PDFRenderer(doc);
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                BufferedImage img = renderer.renderImageWithDPI(i, 110);
                ImageIO.write(img, "png", new File(contracts.resolve("contrat-exemple-page" + (i + 1) + ".png").toString()));
            }
        }
    }

    private void send(String tag, String subject, EmailLayout.Content c) {
        brevoService.send(new BrevoService.Email(tag, List.of(BrevoService.Recipient.of("awa.kone@exemple.ci")),
                subject, c.html(), c.text(), List.of()));
    }
}
