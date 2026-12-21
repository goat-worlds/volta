package ci.volta.backend.api;

import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.PublicRequest;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.EquipmentRepository;
import ci.volta.backend.repository.PublicRequestRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Une location commandée depuis la fiche d'un engin porte son prix dès le
 * dépôt : prix catalogue / heure × heures × quantité, copié dans la commande.
 * VOLTA l'accepte ou la refuse sans le modifier, et le prix copié survit à un
 * changement de tarif au catalogue.
 */
@SpringBootTest
class CommandePrixCatalogueHttpTest {

    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired EquipmentRepository equipments;
    @Autowired PublicRequestRepository requests;
    @Autowired AuthService authService;

    MockMvc mvc;
    String admin;
    String client;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        admin = tokenFor("cpc-admin", "ADMIN");
        client = tokenFor("cpc-client", "CLIENT");
    }

    private String tokenFor(String slug, String role) {
        String email = slug + "@volta.test";
        users.findByEmailIgnoreCase(email).orElseGet(() -> {
            UserAccount u = new UserAccount();
            u.id = "u-" + slug;
            u.name = slug;
            u.email = email;
            u.role = role;
            u.company = "Entreprise ABC";
            u.phone = "0700000555";
            u.city = "Abidjan";
            u.passwordHash = authService.encodePassword("secret123");
            u.emailVerifiedAt = java.time.Instant.now();
            return users.save(u);
        });
        return authService.login(email, "secret123").token();
    }

    private Equipment engin(String id, long prixJour) {
        Equipment eq = new Equipment();
        eq.id = id;
        eq.name = "Pelle hydraulique CAT 320";
        eq.supplierId = "u-cpc-supplier";
        eq.status = "PUBLISHED";
        eq.categoryId = "c-pelle";
        eq.hours = 100;
        eq.pricePerDay = prixJour;
        eq.location = "Abidjan";
        return equipments.save(eq);
    }

    private String commande(String equipmentId, String debut, String fin, String quantite, String prixPirate) {
        return """
                {"kind":"RENTAL","intent":"RENT_EQUIPMENT","subject":"Location — Pelle",
                 "location":"Abidjan",
                 "contact":{"name":"Entreprise ABC","phone":"0700000555","email":"cpc-client@volta.test","city":"Abidjan"},
                 "payload":{"equipmentId":"%s","startDate":"%s","endDate":"%s","quantity":"%s","unitPrice":"%s"},
                 "attachments":[]}
                """.formatted(equipmentId, debut, fin, quantite, prixPirate);
    }

    private String creer(String body) throws Exception {
        String out = mvc.perform(post("/api/public/requests").header("X-Session-Token", client)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(out);
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    @Test
    @DisplayName("Le total est calculé depuis le catalogue, figé, et accepté sans changement de prix")
    void prixAutomatiqueFigeEtAccepte() throws Exception {
        Equipment eq = engin("eq-cpc-1", 150_000);
        // Le navigateur tente d'imposer son prix : il est ignoré.
        String id = creer(commande(eq.id, "2027-01-10", "2027-01-14", "1", "1"));

        PublicRequest r = requests.findById(id).orElseThrow();
        assertThat(r.unitPriceSnapshot).isEqualTo(150_000L);
        assertThat(r.durationDays).isEqualTo(5);
        assertThat(r.durationHours).isEqualTo(40); // 8 h par jour à défaut
        assertThat(r.priceUnit).isEqualTo("HOUR");
        assertThat(r.subtotalAmount).isEqualTo(6_000_000L);
        assertThat(r.extraFees).isZero();
        assertThat(r.totalAmount).isEqualTo(6_000_000L);
        assertThat(r.offerAmount).isEqualTo(6_000_000L);
        assertThat(r.orderedAt).isNotNull();

        // Visible par le client…
        mvc.perform(get("/api/requests/mine").header("X-Session-Token", client))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].pricing.total").value(6_000_000))
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].pricing.unitPrice").value(150_000));

        // …et par VOLTA, qui ne peut pas proposer un autre prix.
        mvc.perform(post("/api/requests/" + id + "/propose").header("X-Session-Token", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":500000}"))
                .andExpect(status().isConflict());

        // Le catalogue change : la commande garde son prix.
        eq.pricePerDay = 999_000;
        equipments.save(eq);

        mvc.perform(post("/api/admin/requests/" + id + "/accept-order").header("X-Session-Token", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.offerAmount").value(6_000_000))
                .andExpect(jsonPath("$.pricing.unitPrice").value(150_000))
                .andExpect(jsonPath("$.pricing.total").value(6_000_000));

        assertThat(requests.findById(id).orElseThrow().rentalRequestId).isNotNull();

        // Une seconde acceptation est refusée.
        mvc.perform(post("/api/admin/requests/" + id + "/accept-order").header("X-Session-Token", admin))
                .andExpect(status().isConflict());

        // Le bon de commande se génère sur le prix figé.
        mvc.perform(get("/api/requests/" + id + "/bon-de-commande").header("X-Session-Token", client))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Quantité multipliée, dates incohérentes refusées, client ne peut pas accepter")
    void quantiteEtGardeFous() throws Exception {
        Equipment eq = engin("eq-cpc-2", 100_000);
        String id = creer(commande(eq.id, "2027-02-01", "2027-02-03", "2", "0"));
        PublicRequest r = requests.findById(id).orElseThrow();
        assertThat(r.totalAmount).isEqualTo(100_000L * 3 * 8 * 2);

        mvc.perform(post("/api/public/requests").header("X-Session-Token", client)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(commande(eq.id, "2027-02-05", "2027-02-01", "1", "0")))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/admin/requests/" + id + "/accept-order").header("X-Session-Token", client))
                .andExpect(status().isForbidden());

        // Refuser reste la clôture existante.
        mvc.perform(post("/api/admin/requests/" + id + "/close").header("X-Session-Token", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"indisponible\",\"refus\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));
    }

    @Test
    @DisplayName("Les heures saisies par le client sont facturées, dans la limite de la période")
    void heuresSaisies() throws Exception {
        Equipment eq = engin("eq-cpc-3", 30_000);
        String avecHeures = commande(eq.id, "2027-04-01", "2027-04-02", "1", "0")
                .replace("\"quantity\":\"1\"", "\"quantity\":\"1\",\"hours\":\"12\"");
        String id = creer(avecHeures);
        PublicRequest r = requests.findById(id).orElseThrow();
        assertThat(r.durationHours).isEqualTo(12);
        assertThat(r.totalAmount).isEqualTo(360_000L);

        String trop = commande(eq.id, "2027-04-01", "2027-04-01", "1", "0")
                .replace("\"quantity\":\"1\"", "\"quantity\":\"1\",\"hours\":\"25\"");
        mvc.perform(post("/api/public/requests").header("X-Session-Token", client)
                        .contentType(MediaType.APPLICATION_JSON).content(trop))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Une demande libre, sans engin du catalogue, reste à chiffrer à la main")
    void parcoursLibreSansPrix() throws Exception {
        String body = """
                {"kind":"RENTAL","intent":"RENT_EQUIPMENT","subject":"Location — pelle à Yamoussoukro",
                 "contact":{"name":"Entreprise ABC","phone":"0700000555","email":"cpc-client@volta.test","city":"Abidjan"},
                 "payload":{"equipmentType":"Pelle","duration":"3 semaines","startDate":"2027-03-01"},
                 "attachments":[]}
                """;
        String id = creer(body);
        PublicRequest r = requests.findById(id).orElseThrow();
        assertThat(r.unitPriceSnapshot).isNull();
        assertThat(r.offerAmount).isNull();
        assertThat(r.orderedAt).isNull();
        mvc.perform(post("/api/admin/requests/" + id + "/accept-order").header("X-Session-Token", admin))
                .andExpect(status().isConflict());
    }
}
