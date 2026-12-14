package ci.volta.backend.api;

import ci.volta.backend.model.BookingContract;
import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.RentalRequest;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.BookingContractRepository;
import ci.volta.backend.repository.EquipmentRepository;
import ci.volta.backend.repository.RentalRequestRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.service.AuthService;
import ci.volta.backend.support.RecordingBrevoTransport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static ci.volta.backend.support.AccountFlows.field;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contrat PDF et e-mails de suivi : bon déclencheur, un seul contrat par objet,
 * pièce jointe, bons destinataires (client d'un côté, équipe de l'autre).
 */
@SpringBootTest
@TestPropertySource(properties = {
        "volta.brevo.api-key=test-brevo-key",
        "volta.brevo.sender-email=contact@voltaci.test",
        "volta.mail.admins=contact@voltaci.test,direction@voltaci.test"
})
class BookingContractHttpTest {

    private static final String PDF_B64 = "JVBERi0"; // « %PDF- » en base64

    @Autowired WebApplicationContext context;
    @Autowired RecordingBrevoTransport brevo;
    @Autowired UserRepository users;
    @Autowired EquipmentRepository equipments;
    @Autowired RentalRequestRepository rentals;
    @Autowired BookingContractRepository contracts;
    @Autowired AuthService authService;

    MockMvc mvc;
    String suffix;
    UserAccount admin;
    UserAccount client;
    UserAccount supplier;
    String adminToken;
    String clientToken;
    String supplierToken;
    String otherClientToken;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        suffix = UUID.randomUUID().toString().substring(0, 6);
        admin = account("ct-admin-" + suffix, "ADMIN");
        client = account("ct-client-" + suffix, "CLIENT");
        supplier = account("ct-sup-" + suffix, "SUPPLIER");
        UserAccount other = account("ct-other-" + suffix, "CLIENT");
        adminToken = authService.login(admin.email, "secret123").token();
        clientToken = authService.login(client.email, "secret123").token();
        supplierToken = authService.login(supplier.email, "secret123").token();
        otherClientToken = authService.login(other.email, "secret123").token();
        brevo.reset();
    }

    private UserAccount account(String slug, String role) {
        UserAccount u = new UserAccount();
        u.id = "u-" + slug;
        u.name = "Nom " + slug;
        u.email = slug + "@client.test";
        u.company = "Société " + slug;
        u.phone = "07" + String.format("%08d", (long) (Math.random() * 100_000_000L));
        u.city = "Abidjan";
        u.role = role;
        u.passwordHash = authService.encodePassword("secret123");
        u.emailVerifiedAt = Instant.now();
        if ("SUPPLIER".equals(role)) {
            u.contractAcceptedAt = Instant.now().toString();
            u.contractValidatedAt = Instant.now().toString();
            // Dossier vérifié : vendre sur le Market l'exige.
            u.rccm = "CI-ABJ-TEST-" + slug;
            u.dfe = "DFE-" + slug;
        }
        return users.save(u);
    }

    private List<RecordingBrevoTransport.Call> mails(String tag) {
        return brevo.to("/smtp/email").stream().filter(c -> c.json().contains("\"" + tag + "\"")).toList();
    }

    /** Le client reçoit sa version, l'équipe la sienne : jamais l'un dans l'autre. */
    private void assertClientAndTeam(String tag, String clientEmail) {
        List<RecordingBrevoTransport.Call> toClient = mails(tag);
        List<RecordingBrevoTransport.Call> toTeam = mails(tag + ".admin");
        assertThat(toClient).as("e-mail " + tag + " au client").hasSize(1);
        assertThat(toTeam).as("e-mail " + tag + " à l'équipe").hasSize(1);
        assertThat(toClient.get(0).json()).contains("\"" + clientEmail + "\"")
                .doesNotContain("direction@voltaci.test").contains("\"subject\":\"VOLTA | ");
        assertThat(toTeam.get(0).json()).contains("direction@voltaci.test").contains("contact@voltaci.test")
                .contains("Ouvrir dans la console").contains(clientEmail);
    }

    private String json(String path, String token, String body) throws Exception {
        return mvc.perform(post(path).header("X-Session-Token", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString();
    }

    @Test
    @DisplayName("Demande publique : accusé, proposition, acceptation, contrat PDF joint au client et à l'équipe")
    void demandePublique() throws Exception {
        String depot = json("/api/public/requests", clientToken, """
                {"kind":"RENTAL","intent":"RENT_EQUIPMENT","subject":"Pelle 20 t, 2 semaines","location":"Yopougon",
                 "contact":{"name":"Awa Koné","company":"BTP Koné","phone":"0707070707","email":"%s","city":"Abidjan"},
                 "payload":{"equipmentType":"Pelle sur chenilles","startDate":"2026-12-15","endDate":"2026-12-28"},
                 "attachments":[]}
                """.formatted(client.email));
        String id = field(depot, "id");
        String reference = field(depot, "reference");
        assertClientAndTeam("request.received", client.email);
        assertThat(mails("request.received").get(0).json()).contains("mar. 15 déc. 2026").contains("Suivre ma demande");

        json("/api/admin/requests/" + id + "/handle", adminToken, "{\"note\":\"pris en charge\"}");
        brevo.reset();
        json("/api/requests/" + id + "/propose", adminToken, "{\"amount\":1250000,\"note\":\"tout compris\"}");
        assertClientAndTeam("request.quote", client.email);
        assertThat(mails("request.quote").get(0).json()).contains("1 250 000 FCFA");

        brevo.reset();
        json("/api/requests/" + id + "/response", clientToken, "{\"accepted\":true}");

        BookingContract c = contracts.findBySourceTypeAndSourceId(BookingContract.PUBLIC_REQUEST, id).orElseThrow();
        assertThat(c.amount).isEqualTo(1_250_000L);
        assertThat(c.clientUserId).isEqualTo(client.id);
        assertThat(c.emailedAt).isNotNull();
        assertClientAndTeam("contract.public_request", client.email);
        assertThat(mails("contract.public_request").get(0).json())
                .contains("\"attachment\"").contains("VOLTA-contrat-" + reference + ".pdf").contains(PDF_B64)
                .contains("VOLTA | Demande " + reference + " validée");
        assertThat(mails("contract.public_request.admin").get(0).json()).contains(PDF_B64);

        // La réservation née de l'acceptation ne reçoit pas un second contrat.
        RentalRequest ouverte = rentals.findAll().stream()
                .filter(r -> r.comment != null && r.comment.contains(reference)).findFirst().orElseThrow();
        assertThat(contracts.findBySourceTypeAndSourceId(BookingContract.RENTAL, ouverte.id)).isEmpty();

        // Téléchargement : le client, l'administration ; personne d'autre.
        mvc.perform(get("/api/me/contracts").header("X-Session-Token", clientToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].sourceReference").value(reference))
                .andExpect(jsonPath("$[0].pdfBase64").doesNotExist());
        byte[] pdf = mvc.perform(get("/api/contracts/" + c.id + "/pdf").header("X-Session-Token", clientToken))
                .andExpect(status().isOk()).andExpect(header().string("Content-Type", "application/pdf"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        mvc.perform(get("/api/contracts/" + c.id + "/pdf").header("X-Session-Token", otherClientToken))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/contracts/" + c.id + "/pdf").header("X-Session-Token", adminToken))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/contracts").header("X-Session-Token", clientToken))
                .andExpect(status().isForbidden());

        // Relancer depuis la console rend le même contrat.
        String again = json("/api/admin/contracts/PUBLIC_REQUEST/" + id, adminToken, "{}");
        assertThat(field(again, "id")).isEqualTo(c.id);
        assertThat(contracts.findAll().stream().filter(x -> id.equals(x.sourceId)).count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Refus de la proposition par le client : e-mail au client et à l'équipe, sans contrat")
    void propositionRefusee() throws Exception {
        String depot = json("/api/public/requests", clientToken, """
                {"kind":"RENTAL","intent":"RENT_EQUIPMENT","subject":"Niveleuse","location":"Bouaké",
                 "contact":{"name":"Awa Koné","phone":"0707070707","email":"%s"},"payload":{},"attachments":[]}
                """.formatted(client.email));
        String id = field(depot, "id");
        json("/api/admin/requests/" + id + "/handle", adminToken, "{}");
        json("/api/requests/" + id + "/propose", adminToken, "{\"amount\":800000}");
        brevo.reset();
        json("/api/requests/" + id + "/response", clientToken, "{\"accepted\":false,\"motif\":\"Trop cher\"}");
        assertClientAndTeam("request.declined", client.email);
        assertThat(mails("request.declined").get(0).json()).contains("Trop cher");
        assertThat(contracts.findBySourceTypeAndSourceId(BookingContract.PUBLIC_REQUEST, id)).isEmpty();
    }

    private RentalRequest reservation(String status) {
        Equipment eq = new Equipment();
        eq.id = "eq-ct-" + suffix;
        eq.name = "Pelle Komatsu PC200";
        eq.brand = "Komatsu";
        eq.model = "PC200";
        eq.supplierId = supplier.id;
        eq.status = "PUBLISHED";
        eq.level = "SILVER";
        eq.categoryId = "cat-1";
        eq.location = "Abidjan";
        eq.pricePerDay = 250_000;
        equipments.save(eq);
        RentalRequest r = new RentalRequest();
        r.id = "loc-ct-" + suffix;
        r.reference = "RES-CT-" + suffix.toUpperCase();
        r.equipmentId = eq.id;
        r.supplierId = supplier.id;
        r.clientId = client.id;
        r.startDate = LocalDate.of(2026, 12, 15).toString();
        r.endDate = LocalDate.of(2026, 12, 19).toString();
        r.location = "Chantier de Cocody";
        r.clientName = client.name;
        r.clientEmail = client.email;
        r.clientPhone = client.phone;
        r.status = status;
        r.createdAt = LocalDate.now().toString();
        return rentals.save(r);
    }

    @Test
    @DisplayName("Réservation confirmée : contrat de location (5 jours × tarif), joint au client et à l'équipe")
    void reservationConfirmee() throws Exception {
        RentalRequest r = reservation("PENDING");
        json("/api/rental-requests/" + r.id + "/qualify", adminToken, "{\"note\":\"ok\"}");
        mvc.perform(post("/api/rental-requests/" + r.id + "/accept").header("X-Session-Token", supplierToken))
                .andExpect(status().isOk());
        brevo.reset();
        mvc.perform(post("/api/rental-requests/" + r.id + "/confirm").header("X-Session-Token", adminToken))
                .andExpect(status().isOk());
        BookingContract c = contracts.findBySourceTypeAndSourceId(BookingContract.RENTAL, r.id).orElseThrow();
        assertThat(c.amount).isEqualTo(1_250_000L);
        assertClientAndTeam("contract.rental", client.email);
        assertThat(mails("contract.rental").get(0).json()).contains(PDF_B64)
                .contains("VOLTA | Réservation " + r.reference + " confirmée").contains("1 250 000 FCFA")
                .contains(client.phone == null ? "" : "");
        assertThat(mails("contract.rental.admin").get(0).json()).contains(client.phone);
    }

    @Test
    @DisplayName("Réservation annulée : motif envoyé au client et à l'équipe")
    void reservationAnnulee() throws Exception {
        RentalRequest r = reservation("PENDING");
        json("/api/rental-requests/" + r.id + "/cancel", adminToken, "{\"note\":\"Engin immobilisé pour panne\"}");
        assertClientAndTeam("rental.cancelled", client.email);
        assertThat(mails("rental.cancelled").get(0).json()).contains("Engin immobilisé pour panne")
                .contains("VOLTA | Réservation " + r.reference + " annulée");
        assertThat(contracts.findBySourceTypeAndSourceId(BookingContract.RENTAL, r.id)).isEmpty();
    }

    @Test
    @DisplayName("Market : commande reçue, offre, validation par l'acheteur, contrat de vente joint")
    void market() throws Exception {
        String listing = json("/api/market/listings", supplierToken, """
                {"title":"Chargeuse CAT 950","categoryId":"c-chargeuse","brand":"Caterpillar","model":"950H",
                 "year":2017,"hours":6200,"location":"San-Pédro","condition":"OCCASION",
                 "askingPrice":42000000,"negotiable":true,"description":"Révisée","photos":[],"documents":[]}
                """);
        String listingId = field(listing, "id");
        json("/api/market/listings/" + listingId + "/submit", supplierToken, "{}");
        json("/api/market/listings/" + listingId + "/publish", adminToken, "{}");
        brevo.reset();
        String order = json("/api/market/listings/" + listingId + "/requests", clientToken, """
                {"contactName":"Awa Koné","contactCompany":"BTP Koné","contactPhone":"0707070707",
                 "contactEmail":"%s","contactCity":"Abidjan","deliveryLocation":"Port de San-Pédro","quantity":1}
                """.formatted(client.email));
        String id = field(order, "id");
        String reference = field(order, "reference");
        assertClientAndTeam("market.received", client.email);
        for (String stage : new String[]{"QUALIFYING", "AVAILABILITY_CHECK", "COMMERCIAL_REVIEW"}) {
            json("/api/market/requests/" + id + "/stage", adminToken, "{\"stage\":\"" + stage + "\"}");
        }
        brevo.reset();
        json("/api/market/requests/" + id + "/stage", adminToken, "{\"stage\":\"OFFER\",\"offerAmount\":40500000}");
        assertClientAndTeam("market.offer", client.email);
        assertThat(mails("market.offer").get(0).json()).contains("40 500 000 FCFA");

        brevo.reset();
        json("/api/market/requests/" + id + "/response", clientToken, "{\"accepted\":true}");
        BookingContract c = contracts.findBySourceTypeAndSourceId(BookingContract.PURCHASE, id).orElseThrow();
        assertThat(c.amount).isEqualTo(40_500_000L);
        assertClientAndTeam("contract.purchase", client.email);
        assertThat(mails("contract.purchase").get(0).json()).contains(PDF_B64)
                .contains("VOLTA | Commande " + reference + " validée");
    }
}
