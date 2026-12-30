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
            // Seul le client de référence porte le numéro du formulaire : la
            // propriété d'une demande se reconnaît aussi au téléphone.
            u.phone = "cpc-client".equals(slug) ? "0700000555" : "07" + String.format("%08d", Math.abs(slug.hashCode()) % 100_000_000);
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
    @DisplayName("Les heures ne sont pas modifiables : 8 h par jour, quoi qu'envoie le navigateur")
    void heuresSaisies() throws Exception {
        Equipment eq = engin("eq-cpc-3", 30_000);
        String avecHeures = commande(eq.id, "2027-04-01", "2027-04-02", "1", "0")
                .replace("\"quantity\":\"1\"", "\"quantity\":\"1\",\"hours\":\"12\"");
        String id = creer(avecHeures);
        PublicRequest r = requests.findById(id).orElseThrow();
        assertThat(r.durationHours).isEqualTo(16);
        assertThat(r.totalAmount).isEqualTo(30_000L * 16);
    }

    @Test
    @DisplayName("Engin d'un fournisseur : VOLTA transmet, le fournisseur confirme, VOLTA valide")
    void circuitFournisseur() throws Exception {
        String fournisseur = tokenFor("cpc-sup", "SUPPLIER");
        String autre = tokenFor("cpc-sup2", "SUPPLIER");
        Equipment eq = engin("eq-cpc-4", 20_000);
        eq.supplierId = "u-cpc-sup";
        equipments.save(eq);

        String id = creer(commande(eq.id, "2027-05-01", "2027-05-01", "1", "0"));
        assertThat(requests.findById(id).orElseThrow().managementMode).isEqualTo("SUPPLIER_MANAGED");

        // VOLTA ne valide pas avant le fournisseur une fois transmise.
        mvc.perform(post("/api/admin/requests/" + id + "/transmit-order").header("X-Session-Token", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SEARCHING"))
                .andExpect(jsonPath("$.supplierId").value("u-cpc-sup"));
        mvc.perform(post("/api/admin/requests/" + id + "/accept-order").header("X-Session-Token", admin))
                .andExpect(status().isConflict());

        // Le fournisseur voit la commande sans l'identité du client, avec le prix figé.
        mvc.perform(get("/api/supplier/requests").header("X-Session-Token", fournisseur))
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].contact.name").value("Client VOLTA"))
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].pricing.total").value(160_000));
        // Un autre fournisseur ne peut pas répondre, ni le fournisseur changer le prix.
        mvc.perform(post("/api/supplier/requests/" + id + "/order-response").header("X-Session-Token", autre)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"accepted\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/requests/" + id + "/propose").header("X-Session-Token", fournisseur)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":1}"))
                .andExpect(status().isConflict());

        mvc.perform(post("/api/supplier/requests/" + id + "/order-response").header("X-Session-Token", fournisseur)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"accepted\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.supplierDecision").value("ACCEPTED"));
        // Pas deux réponses.
        mvc.perform(post("/api/supplier/requests/" + id + "/order-response").header("X-Session-Token", fournisseur)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"accepted\":false}"))
                .andExpect(status().isConflict());

        mvc.perform(post("/api/admin/requests/" + id + "/accept-order").header("X-Session-Token", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.pricing.total").value(160_000));
    }

    @Test
    @DisplayName("Le fournisseur refuse : la commande revient à VOLTA, qui peut la gérer elle-même")
    void fournisseurRefuse() throws Exception {
        String fournisseur = tokenFor("cpc-sup3", "SUPPLIER");
        Equipment eq = engin("eq-cpc-5", 20_000);
        eq.supplierId = "u-cpc-sup3";
        equipments.save(eq);
        String id = creer(commande(eq.id, "2027-06-01", "2027-06-01", "1", "0"));
        mvc.perform(post("/api/admin/requests/" + id + "/transmit-order").header("X-Session-Token", admin))
                .andExpect(status().isOk());
        mvc.perform(post("/api/supplier/requests/" + id + "/order-response").header("X-Session-Token", fournisseur)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"accepted\":false,\"motif\":\"en panne\"}"))
                .andExpect(status().isOk());
        PublicRequest r = requests.findById(id).orElseThrow();
        assertThat(r.status).isEqualTo("QUALIFYING");
        assertThat(r.supplierId).isNull();
        assertThat(r.supplierDecision).isEqualTo("REFUSED");
        mvc.perform(post("/api/admin/requests/" + id + "/accept-order").header("X-Session-Token", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"));
    }

    @Test
    @DisplayName("Engin VOLTA : pas de fournisseur à qui transmettre, VOLTA accepte directement")
    void circuitVolta() throws Exception {
        Equipment eq = engin("eq-cpc-6", 20_000); // supplierId sans compte fournisseur
        String id = creer(commande(eq.id, "2027-07-01", "2027-07-01", "1", "0"));
        assertThat(requests.findById(id).orElseThrow().managementMode).isEqualTo("VOLTA_MANAGED");
        mvc.perform(post("/api/admin/requests/" + id + "/transmit-order").header("X-Session-Token", admin))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/admin/equipment/" + eq.id + "/management-mode").header("X-Session-Token", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"mode\":\"VOLTA_MANAGED\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/admin/requests/" + id + "/accept-order").header("X-Session-Token", admin))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Le client signe son bon de commande en cochant « J'accepte » ; une seule fois")
    void signatureDuClient() throws Exception {
        Equipment eq = engin("eq-cpc-7", 20_000);
        String id = creer(commande(eq.id, "2027-08-01", "2027-08-01", "1", "0"));
        String autreClient = tokenFor("cpc-client2", "CLIENT");

        mvc.perform(post("/api/requests/" + id + "/sign-order").header("X-Session-Token", client)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"accepte\":false}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/requests/" + id + "/sign-order").header("X-Session-Token", autreClient)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"accepte\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/requests/" + id + "/sign-order").header("X-Session-Token", client)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"accepte\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clientSignedAt").isNotEmpty());
        mvc.perform(post("/api/requests/" + id + "/sign-order").header("X-Session-Token", client)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"accepte\":true}"))
                .andExpect(status().isConflict());
        assertThat(requests.findById(id).orElseThrow().clientSignedName).isEqualTo("cpc-client");
        mvc.perform(get("/api/requests/" + id + "/bon-de-commande").header("X-Session-Token", client))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("VOLTA reprend une commande que le fournisseur n'a pas encore confirmée")
    void reprendreAuFournisseur() throws Exception {
        String fournisseur = tokenFor("cpc-sup4", "SUPPLIER");
        Equipment eq = engin("eq-cpc-8", 20_000);
        eq.supplierId = "u-cpc-sup4";
        equipments.save(eq);
        String id = creer(commande(eq.id, "2027-09-01", "2027-09-01", "1", "0"));
        mvc.perform(post("/api/admin/requests/" + id + "/transmit-order").header("X-Session-Token", admin))
                .andExpect(status().isOk());
        mvc.perform(post("/api/admin/requests/" + id + "/take-back").header("X-Session-Token", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"));
        assertThat(requests.findById(id).orElseThrow().supplierId).isNull();
        mvc.perform(post("/api/supplier/requests/" + id + "/order-response").header("X-Session-Token", fournisseur)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"accepted\":true}"))
                .andExpect(status().isForbidden());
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

    @Test
    @DisplayName("VOLTA et le fournisseur clôturent sans bon signé ; le dossier reste chez le client et l'admin")
    void clotureSansPiece() throws Exception {
        String fournisseur = tokenFor("cpc-supplier", "SUPPLIER");
        Equipment eq = engin("eq-cpc-clore", 10_000);
        String id = creer(commande(eq.id, "2027-03-10", "2027-03-11", "1", "1"));
        PublicRequest r = requests.findById(id).orElseThrow();
        r.status = "MISSION";
        r.supplierId = "u-cpc-supplier";
        requests.save(r);

        mvc.perform(post("/api/requests/" + id + "/complete").header("X-Session-Token", client))
                .andExpect(status().isForbidden());
        assertThat(requests.findById(id).orElseThrow().status).isEqualTo("MISSION");

        mvc.perform(post("/api/requests/" + id + "/complete").header("X-Session-Token", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"));
        assertThat(requests.findById(id).orElseThrow().notes).contains("sans pièce", "Bon de livraison");

        // Le fournisseur désigné clôt lui aussi sans fichier.
        r = requests.findById(id).orElseThrow();
        r.status = "MISSION";
        requests.save(r);
        mvc.perform(post("/api/requests/" + id + "/complete").header("X-Session-Token", fournisseur))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"));

        mvc.perform(get("/api/requests/mine").header("X-Session-Token", client))
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].status").value("DONE"));
        mvc.perform(get("/api/admin/requests").header("X-Session-Token", admin))
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].status").value("DONE"));
    }

    private String transport(String equipmentId, String depart, String arrivee, String km, String quantite) {
        return commande(equipmentId, "2027-05-10", "2027-05-30", quantite, "1").replace("\"quantity\":",
                "\"villeDepart\":\"" + depart + "\",\"villeArrivee\":\"" + arrivee + "\",\"km\":\"" + km + "\",\"quantity\":");
    }

    @Test
    @DisplayName("Porte-char : prix au km, minimum 250 000 FCFA hors d'Abidjan")
    void porteCharAuKm() throws Exception {
        Equipment eq = engin("eq-cpc-km", 2_300);
        eq.categoryId = "c-porte-char";
        equipments.save(eq);

        // Dans Abidjan : pas de minimum, et la durée ne compte pas.
        PublicRequest ville = requests.findById(creer(transport(eq.id, "Cocody, Abidjan", "Yopougon", "20", "1"))).orElseThrow();
        assertThat(ville.priceUnit).isEqualTo("KM");
        assertThat(ville.distanceKm).isEqualTo(20);
        assertThat(ville.extraFees).isZero();
        assertThat(ville.totalAmount).isEqualTo(46_000L);
        assertThat(ville.payload.get("endDate")).isEqualTo("2027-05-10");

        // Hors d'Abidjan, trajet court : porté au minimum, par porte-char.
        PublicRequest court = requests.findById(creer(transport(eq.id, "Abidjan", "Grand-Bassam", "40", "2"))).orElseThrow();
        assertThat(court.subtotalAmount).isEqualTo(184_000L);
        assertThat(court.extraFees).isEqualTo(316_000L);
        assertThat(court.totalAmount).isEqualTo(500_000L);

        // Trajet long : le kilométrage dépasse le minimum.
        String id = creer(transport(eq.id, "Abidjan", "Bouaké", "350", "1"));
        PublicRequest longue = requests.findById(id).orElseThrow();
        assertThat(longue.totalAmount).isEqualTo(805_000L);
        assertThat(longue.offerAmount).isEqualTo(805_000L);
        assertThat(longue.location).isEqualTo("Abidjan — Bouaké");
        mvc.perform(get("/api/requests/mine").header("X-Session-Token", client))
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].pricing.distanceKm").value(350))
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].pricing.total").value(805_000));
        mvc.perform(post("/api/admin/requests/" + id + "/accept-order").header("X-Session-Token", admin))
                .andExpect(status().isOk());
        mvc.perform(get("/api/requests/" + id + "/bon-de-commande").header("X-Session-Token", client))
                .andExpect(status().isOk());

        for (String km : new String[] {"", "0", "-5", "9999", "abc"}) {
            mvc.perform(post("/api/public/requests").header("X-Session-Token", client)
                            .contentType(MediaType.APPLICATION_JSON).content(transport(eq.id, "Abidjan", "Man", km, "1")))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/public/requests").header("X-Session-Token", client)
                        .contentType(MediaType.APPLICATION_JSON).content(transport(eq.id, "Abidjan", "", "100", "1")))
                .andExpect(status().isBadRequest());
    }
}
