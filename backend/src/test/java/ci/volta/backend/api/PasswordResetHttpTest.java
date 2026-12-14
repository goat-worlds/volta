package ci.volta.backend.api;

import ci.volta.backend.account.EmailMask;
import ci.volta.backend.support.RecordingBrevoTransport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static ci.volta.backend.support.AccountFlows.field;
import static ci.volta.backend.support.AccountFlows.lastCodeFor;
import static ci.volta.backend.support.AccountFlows.randomIp;
import static ci.volta.backend.support.AccountFlows.registerAndVerify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Mot de passe oublié : identifiant, complément d'e-mail, code, nouveau mot de passe. */
@SpringBootTest
@TestPropertySource(properties = {
        "volta.brevo.api-key=test-brevo-key",
        "volta.brevo.sender-email=contact@voltaci.test",
        "volta.mail.admins=contact@voltaci.test"
})
class PasswordResetHttpTest {

    private static final String UA = "Mozilla/5.0 (Linux; Android 14; SM-A546B) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36";

    @Autowired WebApplicationContext context;
    @Autowired RecordingBrevoTransport brevo;

    MockMvc mvc;
    String ip;
    String email;
    String phone;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        brevo.reset();
        ip = randomIp();
        email = "yao." + UUID.randomUUID().toString().substring(0, 8) + "@exemple.ci";
        phone = "05" + String.format("%08d", (long) (Math.random() * 100_000_000L));
        registerAndVerify(mvc, brevo, """
                {"name":"Yao Kouamé","email":"%s","phone":"%s","password":"Ancien-Pass-2026","role":"CLIENT"}
                """.formatted(email, phone), email, ip);
        brevo.reset();
    }

    private ResultActions post(String path, String json) throws Exception {
        return ci.volta.backend.support.AccountFlows.post(mvc, path, json, ip);
    }

    private String start(String identifier) throws Exception {
        return post("/api/auth/password/start", "{\"identifier\":\"" + identifier + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String login() throws Exception {
        String body = post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"Ancien-Pass-2026\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return field(body, "token");
    }

    @Test
    @DisplayName("Bon complément : code reçu, nouveau mot de passe, autres sessions coupées, nouvelle session, e-mail d'alerte")
    void parcoursComplet() throws Exception {
        String sessionA = login();
        String sessionB = login();

        String debut = start(phone);
        assertThat(field(debut, "maskedEmail")).isEqualTo(EmailMask.mask(email)).contains("•");
        String flowId = field(debut, "flowId");

        post("/api/auth/password/email", "{\"flowId\":\"" + flowId + "\",\"email\":\"" + email.toUpperCase() + "\"}")
                .andExpect(status().isOk());
        assertThat(brevo.to("/smtp/email")).anyMatch(c -> c.json().contains("account.reset.code")
                && c.json().contains("VOLTA | Code de réinitialisation"));
        String code = lastCodeFor(brevo, email);

        String jeton = field(post("/api/auth/password/verify", "{\"flowId\":\"" + flowId + "\",\"code\":\"" + code + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "resetToken");

        // Mot de passe faible : refusé, le jeton reste utilisable.
        post("/api/auth/password/reset", "{\"resetToken\":\"" + jeton + "\",\"password\":\"12345678\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));

        String nouvelle = field(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/auth/password/reset").header("X-Forwarded-For", ip).header("User-Agent", UA)
                        .contentType("application/json")
                        .content("{\"resetToken\":\"" + jeton + "\",\"password\":\"Nouveau-Chantier-77\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "token");

        mvc.perform(get("/api/auth/me").header("X-Session-Token", sessionA)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("X-Session-Token", sessionB)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("X-Session-Token", nouvelle)).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));

        assertThat(brevo.to("/smtp/email")).anyMatch(c -> c.json().contains("account.password.changed")
                && c.json().contains("VOLTA | Votre mot de passe a été modifié")
                && c.json().contains("Chrome sur Android")
                && c.json().contains("05 00 98 13 13"));

        post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"Ancien-Pass-2026\"}")
                .andExpect(status().isUnauthorized());
        post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"Nouveau-Chantier-77\"}")
                .andExpect(status().isOk());
        // Le jeton ne sert qu'une fois.
        post("/api/auth/password/reset", "{\"resetToken\":\"" + jeton + "\",\"password\":\"Encore-Autre-88\"}")
                .andExpect(status().isGone()).andExpect(jsonPath("$.code").value("RESET_EXPIRED"));
    }

    @Test
    @DisplayName("Mauvais complément : même réponse, aucun code envoyé, le code tapé ne passe pas")
    void mauvaisComplement() throws Exception {
        String flowId = field(start(email), "flowId");
        String bon = post("/api/auth/password/email", "{\"flowId\":\"" + flowId + "\",\"email\":\"autre@exemple.ci\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maskedEmail").value(EmailMask.mask(email)))
                .andExpect(jsonPath("$.resendInSeconds").value(60))
                .andReturn().getResponse().getContentAsString();
        assertThat(bon).contains("flowId");
        assertThat(brevo.calls).isEmpty();
        post("/api/auth/password/verify", "{\"flowId\":\"" + flowId + "\",\"code\":\"123456\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
    }

    @Test
    @DisplayName("Identifiant inconnu : masque fictif stable, mêmes réponses, rien n'est envoyé")
    void identifiantInconnu() throws Exception {
        String inconnu = "07" + String.format("%08d", (long) (Math.random() * 100_000_000L));
        String a = start(inconnu);
        String b = start(inconnu);
        assertThat(field(a, "maskedEmail")).contains("•").contains("@").isEqualTo(field(b, "maskedEmail"));
        String mailInconnu = "personne." + UUID.randomUUID().toString().substring(0, 6) + "@exemple.ci";
        assertThat(field(start(mailInconnu), "maskedEmail")).isEqualTo(EmailMask.mask(mailInconnu));

        // Les réponses ont la même forme que pour un compte réel.
        String reel = start(phone);
        assertThat(cles(a)).isEqualTo(cles(reel));
        String suite = post("/api/auth/password/email", "{\"flowId\":\"" + field(a, "flowId") + "\",\"email\":\"x@y.ci\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String suiteReelle = post("/api/auth/password/email", "{\"flowId\":\"" + field(reel, "flowId") + "\",\"email\":\"x@y.ci\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(cles(suite)).isEqualTo(cles(suiteReelle));
        assertThat(brevo.calls).isEmpty();
    }

    private static java.util.List<String> cles(String json) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"([a-zA-Z]+)\"\\s*:").matcher(json);
        java.util.List<String> out = new java.util.ArrayList<>();
        while (m.find()) out.add(m.group(1));
        return out;
    }
}
