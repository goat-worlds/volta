package ci.volta.backend.api;

import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.EquipmentRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.service.AuthService;
import ci.volta.backend.support.RecordingBrevoTransport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static ci.volta.backend.support.AccountFlows.field;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Du dépôt des pièces à la prestation, et de l'attribution du technicien à la décision. */
@SpringBootTest
@TestPropertySource(properties = {
        "volta.brevo.api-key=test-brevo-key",
        "volta.brevo.sender-email=contact@voltaci.test"
})
class FournisseurTechnicienHttpTest {

    private static final String PASS = "Zebre-Violet-2026";

    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired EquipmentRepository equipments;
    @Autowired AuthService auth;
    @Autowired RecordingBrevoTransport brevo;

    MockMvc mvc;
    UserAccount admin, supplier, other, tech, client;
    String adminT, supplierT, otherT, techT, clientT;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        admin = account("ADMIN");
        supplier = account("SUPPLIER");
        other = account("SUPPLIER");
        tech = account("TECHNICAL");
        client = account("CLIENT");
        adminT = login(admin.email, PASS);
        supplierT = login(supplier.email, PASS);
        otherT = login(other.email, PASS);
        techT = login(tech.email, PASS);
        clientT = login(client.email, PASS);
    }

    private UserAccount account(String role) {
        UserAccount u = new UserAccount();
        String x = UUID.randomUUID().toString().substring(0, 8);
        u.id = "u-crud-" + x;
        u.name = "Compte " + role;
        u.role = role;
        u.company = "Structure " + x;
        u.email = "q" + x + "@crud.test";
        u.phone = "";
        u.city = "Abidjan";
        u.emailVerifiedAt = java.time.Instant.now();
        u.passwordHash = auth.encodePassword(PASS);
        return users.save(u);
    }

    private ResultActions call(HttpMethod m, String path, String token, String json) throws Exception {
        var r = request(m, path).contentType(MediaType.APPLICATION_JSON);
        if (token != null) r = r.header("X-Session-Token", token);
        if (json != null) r = r.content(json);
        return mvc.perform(r);
    }

    private String login(String id, String password) throws Exception {
        return field(call(HttpMethod.POST, "/api/auth/login", null,
                "{\"email\":\"" + id + "\",\"password\":\"" + password + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "token");
    }

    private static String fiche(String name, long price) {
        return "{\"name\":\"" + name + "\",\"categoryId\":\"c-pelle\",\"brand\":\"CAT\",\"model\":\"320\",\"hours\":100,"
                + "\"location\":\"Abidjan\",\"pricePerDay\":" + price + "}";
    }

    private String engin(String token) throws Exception {
        return field(call(HttpMethod.POST, "/api/equipment", token, fiche("Pelle", 30000))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "id");
    }

    private String text(ResultActions a) throws Exception {
        return a.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private void prevenu(String token, String extrait) throws Exception {
        assertThat(text(call(HttpMethod.GET, "/api/notifications", token, null))).contains(extrait);
    }

    /** Combien d'e-mails portant ce texte dans l'objet cette personne a reçus. */
    private long ecrits(UserAccount u, String extrait) {
        return brevo.to("/smtp/email").stream().map(RecordingBrevoTransport.Call::json)
                .filter(j -> com.jayway.jsonpath.JsonPath.<java.util.List<String>>read(j, "$.to[*].email").contains(u.email))
                .filter(j -> com.jayway.jsonpath.JsonPath.<String>read(j, "$.subject").contains(extrait)).count();
    }

    private String demande() throws Exception {
        String objet = "Flotte " + UUID.randomUUID();
        call(HttpMethod.POST, "/api/public/requests", clientT, "{\"kind\":\"RENTAL\",\"intent\":\"FLEET_NEED\",\"subject\":\""
                + objet + "\",\"location\":\"Cocody\",\"contact\":{\"name\":\"Awa\",\"company\":\"\",\"phone\":\"0700000772\",\"email\":\""
                + client.email + "\",\"city\":\"Abidjan\"},\"payload\":{\"engins\":\"Grue\",\"duration\":\"4 mois\"},\"attachments\":[]}")
                .andExpect(status().is2xxSuccessful());
        String liste = text(call(HttpMethod.GET, "/api/admin/requests", adminT, null));
        java.util.List<String> ids = com.jayway.jsonpath.JsonPath.read(liste, "$[?(@.subject=='" + objet + "')].id");
        return ids.get(0);
    }

    private ResultActions transmettre(String id, UserAccount a) throws Exception {
        return call(HttpMethod.POST, "/api/admin/requests/" + id + "/transmit", adminT, "{\"supplierId\":\"" + a.id + "\"}");
    }

    private void suspendre(UserAccount u) throws Exception {
        call(HttpMethod.POST, "/api/admin/companies/" + u.id + "/revoke", adminT, "{\"motif\":\"essai\"}").andExpect(status().isOk());
    }

    @Test
    @DisplayName("Pièces déposées : l'administration est prévenue ; sans pièces, rien à valider")
    void pieces() throws Exception {
        String valider = "/api/admin/companies/" + supplier.id + "/validate";
        supplier.contractAcceptedAt = java.time.Instant.now().toString();
        users.save(supplier);
        call(HttpMethod.POST, valider, adminT, null).andExpect(status().isConflict());
        call(HttpMethod.POST, "/api/me/documents", supplierT, "{\"rccm\":\"CI-1\",\"dfe\":\"D-1\"}").andExpect(status().isOk());
        prevenu(adminT, "Pièces à vérifier : " + supplier.company);
        call(HttpMethod.POST, valider, adminT, null).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Devis : le fournisseur refuse, un autre le reçoit, son prix accepté lui est annoncé")
    void devis() throws Exception {
        String id = demande();
        transmettre(id, supplier).andExpect(status().isOk());
        transmettre(id, supplier).andExpect(status().isConflict());
        String reponse = "/api/supplier/requests/" + id + "/order-response";
        call(HttpMethod.POST, reponse, supplierT, "{\"accepted\":true}").andExpect(status().isConflict());
        call(HttpMethod.POST, reponse, supplierT, "{\"accepted\":false,\"motif\":\"indisponible\"}").andExpect(status().isOk());
        call(HttpMethod.GET, "/api/admin/requests", adminT, null)
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].status").value("QUALIFYING"))
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].supplierDecision").value("REFUSED"));

        transmettre(id, supplier).andExpect(status().isOk());
        transmettre(id, other).andExpect(status().isOk());
        prevenu(supplierT, "a été reprise par VOLTA");
        assertThat(ecrits(supplier, "a été reprise par VOLTA")).isEqualTo(1);
        call(HttpMethod.POST, "/api/requests/" + id + "/propose", supplierT, "{\"amount\":1000}").andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/requests/" + id + "/propose", otherT, "{\"amount\":900000}").andExpect(status().isOk());
        call(HttpMethod.POST, "/api/requests/" + id + "/response", clientT, "{\"accepted\":true}").andExpect(status().isOk());
        prevenu(otherT, "Votre prix est accepté");
        assertThat(ecrits(other, "Votre prix est accepté")).isEqualTo(1);
        call(HttpMethod.POST, "/api/requests/" + id + "/start", otherT, null).andExpect(status().isOk());
        assertThat(ecrits(client, "démarrée")).isEqualTo(1);
        call(HttpMethod.POST, "/api/requests/" + id + "/complete", adminT, null).andExpect(status().isOk());
        assertThat(ecrits(client, "terminée")).isEqualTo(1);
    }

    @Test
    @DisplayName("Fournisseur suspendu : ni prix, ni refus, ni nouvelle demande, ni engin")
    void suspendu() throws Exception {
        String id = demande();
        transmettre(id, supplier).andExpect(status().isOk());
        String engin = engin(supplierT);
        suspendre(supplier);
        call(HttpMethod.POST, "/api/requests/" + id + "/propose", supplierT, "{\"amount\":1000}").andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/equipment/" + engin + "/submit", supplierT, null).andExpect(status().isForbidden());
        transmettre(demande(), supplier).andExpect(status().isConflict());
        transmettre(id, other).andExpect(status().isOk());
    }

    // ------------------------------------------------------------ technicien

    private String soumis() throws Exception {
        String id = engin(supplierT);
        call(HttpMethod.POST, "/api/equipment/" + id + "/price-floor", supplierT, "{\"amount\":20000}").andExpect(status().isOk());
        call(HttpMethod.POST, "/api/equipment/" + id + "/submit", supplierT, null).andExpect(status().isOk());
        return id;
    }

    private String mission(String engin, UserAccount t) throws Exception {
        return field(text(call(HttpMethod.POST, "/api/inspections", adminT,
                "{\"equipmentId\":\"" + engin + "\",\"technicalTeamId\":\"" + t.id + "\"}").andExpect(status().isCreated())), "id");
    }

    private ResultActions reattribuer(String mission, UserAccount t, String token) throws Exception {
        return call(HttpMethod.POST, "/api/inspections/" + mission + "/reassign", token, "{\"technicalTeamId\":\"" + t.id + "\"}");
    }

    private ResultActions demarrer(String mission, String token) throws Exception {
        return call(HttpMethod.POST, "/api/inspections/" + mission + "/start", token, null);
    }

    private void rapport(String mission, String token, String resultat) throws Exception {
        call(HttpMethod.POST, "/api/inspections/" + mission + "/report", token,
                "{\"summary\":\"Vu\",\"checklist\":[{\"section\":\"Moteur\",\"label\":\"Fuite\",\"result\":\"" + resultat + "\"}]}")
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Mission réattribuée : l'ancien technicien perd la main, le nouveau la démarre et signe")
    void reattribution() throws Exception {
        UserAccount second = account("TECHNICAL");
        String secondT = login(second.email, PASS);
        String engin = soumis(), m = mission(engin, tech);
        demarrer(m, secondT).andExpect(status().isForbidden());
        demarrer(m, techT).andExpect(status().isOk());

        // Un technicien en mission ne change pas de rôle ; suspendu, l'administration sait quoi réattribuer.
        call(HttpMethod.PUT, "/api/users/" + tech.id, adminT, "{\"role\":\"CLIENT\"}").andExpect(status().isConflict());
        suspendre(tech);
        prevenu(adminT, "1 vérification(s) à confier à un autre technicien");

        reattribuer(m, second, secondT).andExpect(status().isForbidden());
        reattribuer(m, supplier, adminT).andExpect(status().isBadRequest());
        reattribuer(m, tech, adminT).andExpect(status().isConflict());
        reattribuer(m, second, adminT).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ASSIGNED"));
        assertThat(equipments.findById(engin).orElseThrow().status).isEqualTo("PENDING_INSPECTION");
        prevenu(secondT, "Nouvelle mission assignée");
        demarrer(m, secondT).andExpect(status().isOk());
        rapport(m, secondT, "CONFORME");
        reattribuer(m, second, adminT).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Après corrections, seul le dernier rapport décide ; le technicien connaît la décision")
    void dernierRapport() throws Exception {
        String engin = soumis(), m1 = mission(engin, tech);
        demarrer(m1, techT).andExpect(status().isOk());
        rapport(m1, techT, "NON_CONFORME");
        String gold = "/api/equipment/" + engin + "/reference";
        call(HttpMethod.POST, gold, adminT, "{\"level\":\"GOLD\"}").andExpect(status().isConflict());
        call(HttpMethod.POST, "/api/equipment/" + engin + "/request-correction", adminT, null).andExpect(status().isOk());
        prevenu(techT, "corrections demandées au fournisseur");
        call(HttpMethod.POST, "/api/equipment/" + engin + "/submit", supplierT, null).andExpect(status().isOk());
        String m2 = mission(engin, tech);
        demarrer(m1, techT).andExpect(status().isConflict());
        demarrer(m2, techT).andExpect(status().isOk());
        rapport(m2, techT, "CONFORME");
        call(HttpMethod.POST, gold, adminT, "{\"level\":\"GOLD\"}").andExpect(status().isOk());
        prevenu(techT, "sur la base de votre rapport");
        assertThat(ecrits(tech, "sur la base de votre rapport")).isEqualTo(1);
        assertThat(ecrits(supplier, "corrections sont demandées")).isEqualTo(1);
        assertThat(ecrits(supplier, "référencé GOLD")).isEqualTo(1);
    }

    @Test
    @DisplayName("Engin refusé avant la visite : la mission est annulée")
    void missionAnnulee() throws Exception {
        String engin = soumis(), m = mission(engin, tech);
        call(HttpMethod.POST, "/api/equipment/" + engin + "/reject", adminT, null).andExpect(status().isOk());
        call(HttpMethod.GET, "/api/inspections", techT, null)
                .andExpect(jsonPath("$[?(@.id=='" + m + "')].status").value("CANCELLED"));
        demarrer(m, techT).andExpect(status().isConflict());
        call(HttpMethod.PUT, "/api/inspections/" + m + "/checklist", techT, "[]").andExpect(status().isConflict());
    }

    @Test
    @DisplayName("De la candidature au rapport : le candidat devient technicien, transmet, relit et ne modifie plus")
    void candidatureJusquAuRapport() throws Exception {
        UserAccount candidat = account("CLIENT");
        String candidatT = login(candidat.email, PASS);
        String objet = "Candidature " + UUID.randomUUID();
        call(HttpMethod.POST, "/api/public/requests", candidatT, "{\"kind\":\"SUPPORT\",\"intent\":\"JOIN_TECHNICAL_TEAM\",\"subject\":\""
                + objet + "\",\"location\":\"Abidjan\",\"contact\":{\"name\":\"Candidat\",\"company\":\"\",\"phone\":\"0700000773\",\"email\":\""
                + candidat.email + "\",\"city\":\"Abidjan\"},\"payload\":{\"trade\":\"Mécanicien\"},\"attachments\":[]}")
                .andExpect(status().is2xxSuccessful());
        java.util.List<String> ids = com.jayway.jsonpath.JsonPath.read(
                text(call(HttpMethod.GET, "/api/admin/requests", adminT, null)), "$[?(@.subject=='" + objet + "')].id");
        String dossier = "/api/admin/requests/" + ids.get(0);
        String engin = soumis();
        // Pas encore accepté : aucune mission possible.
        call(HttpMethod.POST, "/api/inspections", adminT,
                "{\"equipmentId\":\"" + engin + "\",\"technicalTeamId\":\"" + candidat.id + "\"}").andExpect(status().isBadRequest());
        call(HttpMethod.POST, dossier + "/select", adminT, "{}").andExpect(status().isOk());
        call(HttpMethod.POST, dossier + "/status", adminT, "{\"status\":\"VALIDATED\"}").andExpect(status().isOk());

        String t = login(candidat.email, PASS);
        String m = mission(engin, candidat);
        prevenu(t, "Nouvelle mission assignée");
        String base = "/api/inspections/" + m;
        demarrer(m, t).andExpect(status().isOk());
        call(HttpMethod.PUT, base + "/checklist", t, "[{\"section\":\"Moteur\",\"label\":\"Fuite\",\"result\":\"CONFORME\"}]").andExpect(status().isOk());
        call(HttpMethod.PUT, base + "/findings", t, "{\"anomalies\":[\"Rayure\"]}").andExpect(status().isOk());
        rapport(m, t, "CONFORME");
        prevenu(adminT, "Rapport d'inspection transmis");

        String corps = "{\"summary\":\"Autre\",\"checklist\":[{\"section\":\"Moteur\",\"label\":\"Fuite\",\"result\":\"NON_CONFORME\"}]}";
        for (String jeton : java.util.List.of(t, adminT)) {
            call(HttpMethod.PUT, base + "/report", jeton, corps).andExpect(status().is4xxClientError());
            call(HttpMethod.PUT, base + "/checklist", jeton, "[]").andExpect(status().is4xxClientError());
            call(HttpMethod.PUT, base + "/findings", jeton, "{\"anomalies\":[]}").andExpect(status().is4xxClientError());
        }
        call(HttpMethod.POST, base + "/report", t, corps).andExpect(status().isConflict());

        // Décision prise : le rapport reste lisible par son auteur, et par lui seul parmi les techniciens.
        call(HttpMethod.POST, "/api/equipment/" + engin + "/reference", adminT, "{\"level\":\"SILVER\"}").andExpect(status().isOk());
        String lu = "$[?(@.inspectionId=='" + m + "')].summary";
        call(HttpMethod.GET, "/api/reports", t, null).andExpect(jsonPath(lu).value("Vu"));
        call(HttpMethod.GET, "/api/inspections", t, null).andExpect(jsonPath("$[?(@.id=='" + m + "')].anomalies[0]").value("Rayure"));
        call(HttpMethod.GET, "/api/reports", techT, null).andExpect(jsonPath(lu).isEmpty());
    }
}
