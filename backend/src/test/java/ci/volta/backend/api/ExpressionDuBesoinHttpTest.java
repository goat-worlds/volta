package ci.volta.backend.api;

import ci.volta.backend.model.BookingContract;
import ci.volta.backend.model.PublicRequest;
import ci.volta.backend.model.PurchaseRequest;
import ci.volta.backend.model.SaleListing;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.BookingContractRepository;
import ci.volta.backend.repository.PublicRequestRepository;
import ci.volta.backend.repository.PurchaseRequestRepository;
import ci.volta.backend.repository.RentalRequestRepository;
import ci.volta.backend.repository.SaleListingRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.service.AuthService;
import ci.volta.backend.support.RecordingBrevoTransport;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;

import static ci.volta.backend.support.AccountFlows.field;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** L'expression du besoin accompagne chaque service, du dépôt jusqu'au contrat. */
@SpringBootTest
@TestPropertySource(properties = {
        "volta.brevo.api-key=test-brevo-key",
        "volta.brevo.sender-email=contact@voltaci.test",
        "volta.mail.admins=direction@voltaci.test"
})
class ExpressionDuBesoinHttpTest {

    @Autowired WebApplicationContext context;
    @Autowired RecordingBrevoTransport brevo;
    @Autowired UserRepository users;
    @Autowired PublicRequestRepository requests;
    @Autowired RentalRequestRepository rentals;
    @Autowired SaleListingRepository listings;
    @Autowired PurchaseRequestRepository purchases;
    @Autowired BookingContractRepository contracts;
    @Autowired AuthService authService;

    MockMvc mvc;
    String admin;
    String client;
    String autre;
    String fournisseur;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        admin = jeton("edb-admin", "ADMIN", "0700000881");
        client = jeton("edb-client", "CLIENT", "0700000882");
        autre = jeton("edb-autre", "CLIENT", "0700000883");
        fournisseur = jeton("edb-sup", "SUPPLIER", "0700000884");
        brevo.reset();
    }

    private String jeton(String slug, String role, String phone) {
        String email = slug + "@volta.test";
        users.findByEmailIgnoreCase(email).orElseGet(() -> {
            UserAccount u = new UserAccount();
            u.id = "u-" + slug;
            u.name = slug;
            u.email = email;
            u.role = role;
            u.company = "Entreprise " + slug;
            u.phone = phone;
            u.city = "Abidjan";
            u.passwordHash = authService.encodePassword("secret123");
            u.emailVerifiedAt = Instant.now();
            return users.save(u);
        });
        return authService.login(email, "secret123").token();
    }

    private String deposer(String intent, String kind, String reponses) throws Exception {
        return field(poster("/api/public/requests", client, """
                {"kind":"%s","intent":"%s","subject":"Dossier de test","location":"Abidjan",
                 "contact":{"name":"Awa Secret","phone":"0700000882","email":"edb-client@volta.test","city":"Abidjan"},
                 "payload":{"contactName":"Awa Secret","contactPhone":"0700000882",%s},"attachments":[]}
                """.formatted(kind, intent, reponses)), "id");
    }

    private String poster(String chemin, String jeton, String corps) throws Exception {
        return mvc.perform(post(chemin).header("X-Session-Token", jeton)
                        .contentType(MediaType.APPLICATION_JSON).content(corps))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString();
    }

    private String lire(String chemin, String jeton) throws Exception {
        byte[] pdf = mvc.perform(get(chemin).header("X-Session-Token", jeton))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        return texte(pdf);
    }

    private static String texte(byte[] pdf) throws Exception {
        try (var doc = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(doc).replaceAll("\\s+", " ");
        }
    }

    private long mails(String tag, String contenu) {
        return brevo.to("/smtp/email").stream()
                .filter(c -> c.json().contains("\"" + tag + "\"") && c.json().contains(contenu)).count();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "FLEET_NEED|RENTAL|\"engins\":\"Pelle hydraulique;Bulldozer\",\"quantites\":\"3 pelles\"|Pelle hydraulique, Bulldozer|Quantités souhaitées 3 pelles|L'engin est utilisé",
            "BUY_PARTS|PURCHASE|\"machineModel\":\"Komatsu PC210\",\"partName\":\"Vérin\",\"quantity\":\"2\"|Machine Komatsu PC210|Pièce Vérin|vérifie les pièces",
            "FIND_TECHNICIAN|TECHNICIAN|\"trade\":\"Mécanicien\",\"quantity\":\"4\"|Métier Mécanicien|Nombre de personnes 4|donne accès au site",
            "MAINTAIN_EQUIPMENT|TECHNICIAN|\"equipmentLibre\":\"Caterpillar 320D\",\"symptomes\":\"Fuite\",\"immobilise\":\"oui\"|Machine Caterpillar 320D|Machine à l'arrêt Oui|donne accès au site",
            "TRAIN_TEAM|SUPPORT|\"domaine\":\"Conduite d’engins\",\"headcount\":\"6\",\"startDate\":\"2027-02-01\",\"duree\":\"2 semaines\"|Collaborateurs à former 6|Durée 2 semaines|donne accès au site",
            "BUILD_BASE_LIFE|CONSTRUCTION|\"projectType\":\"Base vie\",\"besoins\":\"Bungalows;Sanitaires\"|Type de projet Base vie|Installations attendues Bungalows, Sanitaires|donne accès au site",
            "RENT_EQUIPMENT|RENTAL|\"equipmentType\":\"Niveleuse\",\"duration\":\"3 semaines\"|Engin Niveleuse|Durée 3 semaines|L'engin est utilisé",
            "GROW_SALES|SUPPORT|\"goals\":\"Trouver des clients\",\"context\":\"PME\"|Objectifs Trouver des clients|Contexte PME|donne accès au site",
    })
    void duDepotAuContrat(String intent, String kind, String reponses, String attendu1, String attendu2,
                          String condition) throws Exception {
        String id = deposer(intent, kind, reponses);
        PublicRequest r = requests.findById(id).orElseThrow();
        String chemin = "/api/requests/" + id + "/bon-de-commande";

        // Dès le dépôt : jointe à l'accusé, téléchargeable, sans prix ni engagement.
        String fichier = "VOLTA-expression-du-besoin-" + r.reference + ".pdf";
        assertThat(mails("request.received", fichier)).isEqualTo(1);
        assertThat(mails("request.received.admin", fichier)).isEqualTo(1);
        for (String jeton : new String[]{client, admin}) {
            assertThat(lire(chemin, jeton)).contains("Expression du besoin", "EB-" + r.reference, attendu1, attendu2,
                            "ce document ne vous engage pas")
                    .doesNotContain("PRIX TOTAL", "Conditions de paiement", "Date, nom et signature");
        }
        mvc.perform(get(chemin).header("X-Session-Token", autre)).andExpect(status().isNotFound());
        mvc.perform(get(chemin).header("X-Session-Token", fournisseur)).andExpect(status().isNotFound());

        // Le fournisseur consulté lit le besoin, jamais le client.
        poster("/api/admin/requests/" + id + "/transmit", admin, "{\"supplierId\":\"u-edb-sup\"}");
        assertThat(lire(chemin, fournisseur)).contains(attendu1, attendu2, "Client VOLTA")
                .doesNotContain("Awa Secret", "0700000882", "edb-client");

        // Un prix proposé mais pas accepté n'entre pas dans le document.
        poster("/api/requests/" + id + "/propose", fournisseur, "{\"amount\":750000,\"detail\":\"Tout compris\"}");
        assertThat(lire(chemin, client)).doesNotContain("750 000", "Tout compris");

        // Accepté : le document et le contrat disent le même besoin, au même prix.
        poster("/api/requests/" + id + "/response", client, "{\"accepted\":true}");
        assertThat(lire(chemin, client)).contains("750 000 FCFA", attendu1, attendu2, "Commande passée le")
                .doesNotContain("Date, nom et signature");
        BookingContract c = contracts.findBySourceTypeAndSourceId(BookingContract.PUBLIC_REQUEST, id).orElseThrow();
        assertThat(lire("/api/contracts/" + c.id + "/pdf", client))
                .contains("CT-" + r.reference, "750 000 FCFA", attendu1, attendu2, condition, "Date, nom et signature");
        assertThat(mails("contract.public_request", fichier)).isEqualTo(1);

        // Le document reste lisible jusqu'à la fin.
        poster("/api/requests/" + id + "/start", admin, "{}");
        poster("/api/requests/" + id + "/complete", admin, "{}");
        assertThat(lire(chemin, client)).contains(attendu1);
        if ("TRAIN_TEAM".equals(intent)) {
            assertThat(rentals.findById(requests.findById(id).orElseThrow().rentalRequestId).orElseThrow().endDate)
                    .isEqualTo("2027-02-14");
        }
    }

    @Test
    @DisplayName("Proposer un engin ou candidater n'est pas exprimer un besoin")
    void pasPourUneOffre() throws Exception {
        String id = deposer("OFFER_EQUIPMENT", "EQUIPMENT_OFFER", "\"equipmentType\":\"Pelle\"");
        mvc.perform(get("/api/requests/" + id + "/bon-de-commande").header("X-Session-Token", client))
                .andExpect(status().isNotFound());
        assertThat(mails("request.received", "expression-du-besoin")).isZero();
    }

    @Test
    @DisplayName("Achat Volta Market : expression du besoin dès la demande, puis jointe au contrat de vente")
    void achatMarket() throws Exception {
        SaleListing l = new SaleListing();
        l.id = "sl-edb";
        l.reference = "ANN-EDB";
        l.title = "Chargeuse Volvo L120";
        l.sellerId = "u-edb-sup";
        l.status = "PUBLISHED";
        l.askingPrice = 45_000_000L;
        listings.save(l);
        String id = field(poster("/api/market/listings/sl-edb/requests", client, """
                {"contactName":"Awa Secret","contactPhone":"0700000882","contactEmail":"edb-client@volta.test",
                 "deliveryLocation":"Abidjan","usageLocation":"Yamoussoukro","quantity":1,"message":"Livraison en mars"}
                """), "id");
        PurchaseRequest p = purchases.findById(id).orElseThrow();
        String chemin = "/api/market/requests/" + id + "/expression-du-besoin";
        String fichier = "VOLTA-expression-du-besoin-" + p.reference + ".pdf";
        assertThat(mails("market.received", fichier)).isEqualTo(1);
        assertThat(lire(chemin, client)).contains("EB-" + p.reference, "Chargeuse Volvo L120", "Yamoussoukro", "Livraison en mars")
                .doesNotContain("PRIX TOTAL");
        assertThat(lire(chemin, admin)).contains("Chargeuse Volvo L120");
        mvc.perform(get(chemin).header("X-Session-Token", autre)).andExpect(status().isNotFound());
        mvc.perform(get(chemin).header("X-Session-Token", fournisseur)).andExpect(status().isNotFound());
        mvc.perform(get(chemin)).andExpect(status().is4xxClientError());

        p.status = "OFFER";
        p.offerAmount = 44_000_000L;
        purchases.save(p);
        poster("/api/market/requests/" + id + "/response", client, "{\"accepted\":true}");
        assertThat(lire(chemin, client)).contains("44 000 000 FCFA");
        assertThat(mails("contract.purchase", fichier)).isEqualTo(1);
    }
}
