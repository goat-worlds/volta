package ci.volta.backend.api;

import ci.volta.backend.model.UserAccount;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Du dépôt de la candidature, avec ou sans compte, à l'accès technicien. */
@SpringBootTest
@TestPropertySource(properties = {
        "volta.brevo.api-key=test-brevo-key",
        "volta.brevo.sender-email=contact@voltaci.test"
})
class CandidatureHttpTest {

    private static final String PASS = "Zebre-Violet-2026";

    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired AuthService auth;
    @Autowired RecordingBrevoTransport brevo;

    MockMvc mvc;
    UserAccount admin, client;
    String adminT, clientT;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        admin = account("ADMIN");
        client = account("CLIENT");
        adminT = login(admin.email, PASS);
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

    private String text(ResultActions a) throws Exception {
        return a.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private String deposer(String token, String email, String intent) throws Exception {
        String objet = intent + " " + UUID.randomUUID();
        call(HttpMethod.POST, "/api/public/requests", token, "{\"kind\":\"SUPPORT\",\"intent\":\"" + intent + "\",\"subject\":\""
                + objet + "\",\"location\":\"Abidjan\",\"contact\":{\"name\":\"Awa Koné\",\"company\":\"\",\"phone\":\"0700000771\",\"email\":\""
                + email + "\",\"city\":\"Abidjan\"},\"payload\":{\"trade\":\"Mécanicien\"},\"attachments\":[{\"field\":\"cv\",\"name\":\"cv.pdf\","
                + "\"type\":\"application/pdf\",\"size\":4,\"contentBase64\":\"JVBERg==\"}]}")
                .andExpect(status().is2xxSuccessful());
        java.util.List<String> ids = com.jayway.jsonpath.JsonPath.read(
                text(call(HttpMethod.GET, "/api/admin/requests", adminT, null)), "$[?(@.subject=='" + objet + "')].id");
        return ids.get(0);
    }

    private String accepter(String id) throws Exception {
        return text(call(HttpMethod.POST, "/api/admin/requests/" + id + "/status", adminT, "{\"status\":\"VALIDATED\"}")
                .andExpect(status().isOk()));
    }

    private String role(String email) {
        return users.findByEmailIgnoreCase(email).orElseThrow().role;
    }

    @Test
    @DisplayName("sans compte : le CV est lisible par VOLTA, l'acceptation ouvre un accès qui fonctionne")
    void sansCompte() throws Exception {
        String email = "cand" + UUID.randomUUID().toString().substring(0, 8) + "@crud.test";
        String id = deposer(null, email, "JOIN_TECHNICAL_TEAM");
        String piece = com.jayway.jsonpath.JsonPath.read(
                text(call(HttpMethod.GET, "/api/admin/requests/" + id, adminT, null)), "$.attachments[0].id");
        String url = "/api/admin/requests/" + id + "/attachments/" + piece;
        assertThat(text(call(HttpMethod.GET, url, adminT, null).andExpect(status().isOk()))).isEqualTo("%PDF");
        call(HttpMethod.GET, url, clientT, null).andExpect(status().isForbidden());
        String mdp = com.jayway.jsonpath.JsonPath.read(accepter(id), "$.account.temporaryPassword");
        login(email, mdp);
        assertThat(role(email)).isEqualTo("TECHNICAL");
    }

    @Test
    @DisplayName("avec un compte client ouvert pour postuler : il devient technicien")
    void compteClientDevientTechnicien() throws Exception {
        String id = deposer(clientT, client.email, "JOIN_TECHNICAL_TEAM");
        accepter(id);
        assertThat(role(client.email)).isEqualTo("TECHNICAL");
        call(HttpMethod.POST, "/api/requests/" + id + "/order", clientT, null).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("un client qui a d'autres dossiers, ou une adresse écrite par un tiers : le compte ne change pas")
    void compteGarde() throws Exception {
        deposer(clientT, client.email, "TRAIN_TEAM");
        accepter(deposer(clientT, client.email, "JOIN_TECHNICAL_TEAM"));
        assertThat(role(client.email)).isEqualTo("CLIENT");
        UserAccount tiers = account("CLIENT");
        accepter(deposer(null, tiers.email, "JOIN_TECHNICAL_TEAM"));
        assertThat(role(tiers.email)).isEqualTo("CLIENT");
    }

    @Test
    @DisplayName("la rencontre : fixée par VOLTA seulement")
    void rencontre() throws Exception {
        String id = deposer(clientT, client.email, "JOIN_TECHNICAL_TEAM");
        String corps = "{\"meetingAt\":\"5 janvier, 10 h\",\"meetingNote\":\"Cocody\"}";
        call(HttpMethod.POST, "/api/admin/requests/" + id + "/meeting", clientT, corps).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/admin/requests/" + id + "/meeting", adminT, corps).andExpect(status().isOk());
    }

    @Test
    @DisplayName("une seule candidature en cours par adresse ; clôturée, on peut repostuler")
    void sansDoublon() throws Exception {
        String email = "cand" + UUID.randomUUID().toString().substring(0, 8) + "@crud.test";
        String id = deposer(null, email, "JOIN_TECHNICAL_TEAM");
        call(HttpMethod.POST, "/api/public/requests", null, "{\"kind\":\"SUPPORT\",\"intent\":\"JOIN_TECHNICAL_TEAM\","
                + "\"subject\":\"Encore\",\"contact\":{\"name\":\"Awa Koné\",\"phone\":\"0700000771\",\"email\":\""
                + email.toUpperCase() + "\"}}").andExpect(status().isConflict());
        deposer(null, email, "TRAIN_TEAM");
        call(HttpMethod.POST, "/api/admin/requests/" + id + "/status", adminT, "{\"status\":\"CLOSED\"}")
                .andExpect(status().isOk());
        deposer(null, email, "JOIN_TECHNICAL_TEAM");
    }

    /** Les objets des e-mails reçus par cette adresse, dans l'ordre. */
    private java.util.List<String> recus(String email) {
        return brevo.to("/smtp/email").stream().map(RecordingBrevoTransport.Call::json)
                .filter(j -> com.jayway.jsonpath.JsonPath.<java.util.List<String>>read(j, "$.to[*].email").contains(email))
                .map(j -> com.jayway.jsonpath.JsonPath.<String>read(j, "$.subject")).toList();
    }

    @Test
    @DisplayName("chaque étape de la candidature part par e-mail au candidat")
    void emailsDuCandidat() throws Exception {
        String email = "cand" + UUID.randomUUID().toString().substring(0, 8) + "@crud.test";
        String id = deposer(null, email, "JOIN_TECHNICAL_TEAM");
        call(HttpMethod.POST, "/api/admin/requests/" + id + "/select", adminT, "{\"note\":\"note-interne\"}").andExpect(status().isOk());
        call(HttpMethod.POST, "/api/admin/requests/" + id + "/meeting", adminT, "{\"meetingAt\":\"5 janvier, 10 h\"}")
                .andExpect(status().isOk());
        accepter(id);
        java.util.List<String> recus = recus(email);
        assertThat(recus).hasSize(4);
        assertThat(recus.get(0)).contains("reçue");
        assertThat(recus.get(1)).contains("candidature est retenue");
        assertThat(recus.get(2)).contains("entretien est fixé");
        assertThat(recus.get(3)).contains("compte technicien est ouvert");
        assertThat(brevo.to("/smtp/email")).noneMatch(c -> c.json().contains("note-interne"));

        String autre = "cand" + UUID.randomUUID().toString().substring(0, 8) + "@crud.test";
        String refuse = deposer(null, autre, "JOIN_TECHNICAL_TEAM");
        call(HttpMethod.POST, "/api/admin/requests/" + refuse + "/close", adminT, "{\"note\":\"Poste pourvu\",\"refus\":true}")
                .andExpect(status().isOk());
        assertThat(recus(autre)).hasSize(2).last().asString().contains("refusée");
    }

    @Test
    @DisplayName("un compte ouvert, suspendu puis rétabli par VOLTA : la personne reçoit chaque nouvelle")
    void emailsDuCompte() throws Exception {
        String email = "cli" + UUID.randomUUID().toString().substring(0, 8) + "@crud.test";
        call(HttpMethod.POST, "/api/users", adminT, "{\"name\":\"Awa Koné\",\"email\":\"" + email
                + "\",\"role\":\"SUPPLIER\",\"password\":\"" + PASS + "\"}").andExpect(status().is2xxSuccessful());
        String id = users.findByEmailIgnoreCase(email).orElseThrow().id;
        call(HttpMethod.POST, "/api/admin/companies/" + id + "/revoke", adminT, "{\"motif\":\"Pièces périmées\"}").andExpect(status().isOk());
        call(HttpMethod.POST, "/api/admin/companies/" + id + "/restore", adminT, null).andExpect(status().isOk());
        assertThat(recus(email)).hasSize(3);
        assertThat(recus(email).get(1)).contains("suspendu");
    }

    @Test
    @DisplayName("clôturée par VOLTA : le client garde sa dernière étape, l'entretien et les réponses datées, sans note interne")
    void clotureGardeLeDernierStatut() throws Exception {
        // Un autre dossier : le compte reste client et garde son espace.
        deposer(clientT, client.email, "TRAIN_TEAM");
        String id = deposer(clientT, client.email, "JOIN_TECHNICAL_TEAM");
        call(HttpMethod.POST, "/api/admin/requests/" + id + "/meeting", adminT,
                "{\"meetingAt\":\"25 janvier à 12 h\",\"meetingNote\":\"Angré\"}").andExpect(status().isOk());
        accepter(id);
        String clore = "/api/admin/requests/" + id + "/status";
        call(HttpMethod.POST, clore, adminT, "{\"status\":\"CLOSED\",\"notes\":\"NOTE-INTERNE\"}").andExpect(status().isOk());
        String json = text(call(HttpMethod.GET, "/api/requests/mine", clientT, null).andExpect(status().isOk()));
        String moi = "$[?(@.id=='" + id + "')]";
        var lu = com.jayway.jsonpath.JsonPath.parse(json);
        assertThat(lu.<java.util.List<String>>read(moi + ".status")).containsExactly("CLOSED");
        assertThat(lu.<java.util.List<String>>read(moi + ".statusBeforeClosing")).containsExactly("VALIDATED");
        assertThat(lu.<java.util.List<String>>read(moi + ".meetingAt")).containsExactly("25 janvier à 12 h");
        assertThat(lu.<java.util.List<String>>read(moi + ".reponses[*].action"))
                .containsExactly("REQUEST_RECEIVED", "REQUEST_MEETING", "REQUEST_VALIDATED", "REQUEST_CLOSED");
        assertThat(json).doesNotContain("NOTE-INTERNE").doesNotContain(admin.id).doesNotContain(admin.email);
    }
}
