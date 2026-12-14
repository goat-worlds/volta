package ci.volta.backend.api;

import ci.volta.backend.account.LegacyAccountsVerifier;
import ci.volta.backend.model.AccountCode;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.AccountCodeRepository;
import ci.volta.backend.repository.AppDataMarkRepository;
import ci.volta.backend.repository.NotificationRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.service.AuthService;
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

import java.time.Instant;
import java.util.List;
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

/** Inscription validée par un code envoyé par e-mail (Brevo simulé). */
@SpringBootTest
@TestPropertySource(properties = {
        "volta.brevo.api-key=test-brevo-key",
        "volta.brevo.sender-email=contact@voltaci.test",
        "volta.mail.admins=contact@voltaci.test,direction@voltaci.test"
})
class AccountSignupHttpTest {

    @Autowired WebApplicationContext context;
    @Autowired RecordingBrevoTransport brevo;
    @Autowired UserRepository users;
    @Autowired AccountCodeRepository codes;
    @Autowired AppDataMarkRepository marks;
    @Autowired NotificationRepository notifications;
    @Autowired AuthService authService;
    @Autowired LegacyAccountsVerifier legacy;

    MockMvc mvc;
    String ip;
    String email;
    String phone;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        brevo.reset();
        ip = randomIp();
        email = "awa." + UUID.randomUUID().toString().substring(0, 8) + "@exemple.ci";
        phone = "07" + String.format("%08d", (long) (Math.random() * 100_000_000L));
    }

    private ResultActions post(String path, String json) throws Exception {
        return ci.volta.backend.support.AccountFlows.post(mvc, path, json, ip);
    }

    private String particulier(String mail) {
        return """
                {"name":"Awa Koné","email":"%s","phone":"%s","password":"Chantier-Yop-2026","role":"CLIENT","clientType":"PARTICULIER"}
                """.formatted(mail, phone);
    }

    private String register() throws Exception {
        String body = post("/api/auth/register", particulier(email))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("VERIFICATION_REQUIRED"))
                .andExpect(jsonPath("$.token").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        return field(body, "flowId");
    }

    private ResultActions verify(String flowId, String code) throws Exception {
        return post("/api/auth/signup/verify", "{\"flowId\":\"" + flowId + "\",\"code\":\"" + code + "\"}");
    }

    private List<AccountCode> flow(String flowId) {
        return codes.findAll().stream().filter(c -> flowId.equals(c.flowId)).toList();
    }

    /** Recule les envois du parcours, sans sortir de l'heure. */
    private void vieillir(String flowId, int secondes) {
        for (AccountCode c : flow(flowId)) {
            if (c.sentAt != null) {
                c.sentAt = c.sentAt.minusSeconds(secondes);
                codes.save(c);
            }
        }
    }

    @Test
    @DisplayName("Particulier : compte créé non vérifié, code reçu, session ouverte au bon code, e-mail de bienvenue")
    void particulierCodeValide() throws Exception {
        String flowId = register();
        UserAccount u = users.findByEmailIgnoreCase(email).orElseThrow();
        assertThat(u.emailVerifiedAt).isNull();
        assertThat(brevo.to("/smtp/email")).anyMatch(c -> c.json().contains("account.signup.code")
                && c.json().contains("VOLTA | Code de confirmation"));

        String code = lastCodeFor(brevo, email);
        String auth = verify(flowId, code).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(email))
                .andReturn().getResponse().getContentAsString();
        String token = field(auth, "token");
        mvc.perform(get("/api/auth/me").header("X-Session-Token", token)).andExpect(status().isOk());
        assertThat(users.findByEmailIgnoreCase(email).orElseThrow().emailVerifiedAt).isNotNull();
        assertThat(brevo.to("/smtp/email")).anyMatch(c -> c.json().contains("account.welcome")
                && c.json().contains("VOLTA | Bienvenue"));

        // Le même code ne sert qu'une fois.
        verify(flowId, code).andExpect(status().isGone()).andExpect(jsonPath("$.code").value("CODE_EXPIRED"));
        // La connexion par mot de passe fonctionne désormais, par e-mail comme par téléphone.
        post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"Chantier-Yop-2026\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.token").exists());
        post("/api/auth/login", "{\"email\":\"" + phone + "\",\"password\":\"Chantier-Yop-2026\"}")
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("L'e-mail est obligatoire, particuliers compris")
    void emailObligatoire() throws Exception {
        post("/api/auth/register", """
                {"name":"Awa Koné","phone":"%s","password":"Chantier-Yop-2026","role":"CLIENT"}
                """.formatted(phone)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Un mot de passe trop court, courant ou contenant le nom ou l'e-mail est refusé")
    void motDePasseFaible() throws Exception {
        for (String mdp : List.of("court1", "azerty123", "kone-2026-xx", email)) {
            post("/api/auth/register", """
                    {"name":"Awa Koné","email":"%s","phone":"%s","password":"%s","role":"CLIENT"}
                    """.formatted(email, phone, mdp))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
        }
        assertThat(users.findByEmailIgnoreCase(email)).isEmpty();
    }

    @Test
    @DisplayName("Fournisseur, entreprise : l'administration n'est prévenue qu'après le code")
    void profilsProfessionnels() throws Exception {
        String piece = java.util.Base64.getEncoder().encodeToString("piece".getBytes());
        String[] profils = {
                "{\"name\":\"Kouadio Yao\",\"email\":\"%s\",\"password\":\"Pelle-Jaune-2026\",\"role\":\"SUPPLIER\",\"company\":\"%s\"}",
                "{\"name\":\"Kouadio Yao\",\"email\":\"%s\",\"phone\":\"PHONE\",\"password\":\"Pelle-Jaune-2026\",\"role\":\"CLIENT\","
                        + "\"clientType\":\"ENTREPRISE\",\"company\":\"%s\",\"rccm\":\"CI-ABJ-1\",\"dfe\":\"DFE-1\","
                        + "\"managerEmail\":\"dg@exemple.ci\",\"managerIdDocument\":{\"name\":\"cni.png\",\"type\":\"image/png\",\"contentBase64\":\"" + piece + "\"}}"
        };
        for (String modele : profils) {
            brevo.reset();
            String mail = "pro." + UUID.randomUUID().toString().substring(0, 8) + "@exemple.ci";
            String societe = "Engins " + UUID.randomUUID().toString().substring(0, 6);
            String body = post("/api/auth/register", modele.formatted(mail, societe).replace("PHONE", phone))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            assertThat(notifications.findAll()).noneMatch(n -> n.message != null && n.message.contains(societe));
            verify(field(body, "flowId"), lastCodeFor(brevo, mail)).andExpect(status().isOk());
            assertThat(notifications.findAll()).anyMatch(n -> "ADMIN".equals(n.role) && n.message.contains(societe));
            // Alerte à l'équipe par Brevo, aux adresses ADMIN_NOTIFICATION_EMAILS.
            assertThat(brevo.to("/smtp/email")).anyMatch(c -> c.json().contains("team.alert")
                    && c.json().contains("direction@voltaci.test") && c.json().contains(societe));
            phone = "07" + String.format("%08d", (long) (Math.random() * 100_000_000L));
        }
    }

    @Test
    @DisplayName("Équipe technique : pas d'inscription en ligne, VOLTA crée ces comptes elle-même")
    void techniqueRefuse() throws Exception {
        String mail = "tech." + UUID.randomUUID().toString().substring(0, 8) + "@exemple.ci";
        post("/api/auth/register", """
                {"name":"Kouadio Yao","email":"%s","password":"Pelle-Jaune-2026","role":"TECHNICAL","company":"Bureau X"}
                """.formatted(mail))
                .andExpect(status().isBadRequest());
        assertThat(users.findByEmailIgnoreCase(mail)).isEmpty();
    }

    @Test
    @DisplayName("Code faux : essais restants, puis blocage au cinquième ; le bon code ne passe plus")
    void tropDEssais() throws Exception {
        String flowId = register();
        String code = lastCodeFor(brevo, email);
        String faux = code.equals("000000") ? "111111" : "000000";
        for (int i = 4; i >= 1; i--) {
            verify(flowId, faux).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("CODE_INVALID"))
                    .andExpect(jsonPath("$.attemptsLeft").value(i));
        }
        verify(flowId, faux).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
        verify(flowId, code).andExpect(status().isGone());
        assertThat(users.findByEmailIgnoreCase(email).orElseThrow().emailVerifiedAt).isNull();
    }

    @Test
    @DisplayName("Code expiré au bout de 10 minutes")
    void codeExpire() throws Exception {
        String flowId = register();
        String code = lastCodeFor(brevo, email);
        for (AccountCode c : flow(flowId)) {
            c.expiresAt = Instant.now().minusSeconds(1);
            codes.save(c);
        }
        verify(flowId, code).andExpect(status().isGone()).andExpect(jsonPath("$.code").value("CODE_EXPIRED"));
    }

    @Test
    @DisplayName("Renvoi : 60 s d'attente, l'ancien code est invalidé, 5 codes par heure et par compte")
    void renvoiLimite() throws Exception {
        String flowId = register();
        String premier = lastCodeFor(brevo, email);
        post("/api/auth/signup/resend", "{\"flowId\":\"" + flowId + "\"}")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RESEND_TOO_SOON"))
                .andExpect(jsonPath("$.retryAfterSeconds").exists());
        for (int envoi = 2; envoi <= 5; envoi++) {
            vieillir(flowId, 61);
            post("/api/auth/signup/resend", "{\"flowId\":\"" + flowId + "\"}")
                    .andExpect(status().isOk()).andExpect(jsonPath("$.resendInSeconds").value(60));
        }
        String dernier = lastCodeFor(brevo, email);
        if (!dernier.equals(premier)) {
            verify(flowId, premier).andExpect(status().isBadRequest());
        }
        vieillir(flowId, 61);
        post("/api/auth/signup/resend", "{\"flowId\":\"" + flowId + "\"}")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_CODES"));
        verify(flowId, dernier).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Connexion d'un compte non vérifié : refus dédié, puis renvoi et saisie du code")
    void connexionNonVerifiee() throws Exception {
        register();
        brevo.reset();
        String refus = post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"Chantier-Yop-2026\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"))
                .andExpect(jsonPath("$.maskedEmail").exists())
                .andExpect(jsonPath("$.token").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(brevo.calls).as("aucun envoi automatique").isEmpty();
        // Mauvais mot de passe : le refus reste le 401 générique, sans rien révéler.
        post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"mauvais-mot\"}")
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").doesNotExist());

        String flowId = field(refus, "flowId");
        vieillir(flowId, 61);
        post("/api/auth/signup/resend", "{\"flowId\":\"" + flowId + "\"}").andExpect(status().isOk());
        verify(flowId, lastCodeFor(brevo, email)).andExpect(status().isOk()).andExpect(jsonPath("$.token").exists());
    }

    @Test
    @DisplayName("Ancien compte : tenu pour vérifié, connexion acceptée ; le marquage ne repasse jamais")
    void ancienCompte() throws Exception {
        assertThat(marks.existsById(LegacyAccountsVerifier.MARK)).isTrue();
        UserAccount ancien = new UserAccount();
        ancien.id = "u-" + UUID.randomUUID().toString().substring(0, 8);
        ancien.name = "Client historique";
        ancien.role = "CLIENT";
        ancien.email = "";
        ancien.phone = phone;
        ancien.phoneKey = ci.volta.backend.domain.PhoneKey.of(phone);
        ancien.emailVerifiedAt = Instant.parse("2026-12-15T08:00:00Z");
        ancien.passwordHash = authService.encodePassword("ancien-mot-2020");
        users.save(ancien);
        post("/api/auth/login", "{\"email\":\"" + phone + "\",\"password\":\"ancien-mot-2020\"}")
                .andExpect(status().isOk());

        // Un compte inscrit après le déploiement reste non vérifié, même si le marquage est relancé.
        phone = "07" + String.format("%08d", (long) (Math.random() * 100_000_000L));
        register();
        assertThat(legacy.markOnce(Instant.now())).isEqualTo(-1);
        assertThat(users.findByEmailIgnoreCase(email).orElseThrow().emailVerifiedAt).isNull();
    }

    @Test
    @DisplayName("Parcours inconnu : 404 dédié")
    void parcoursInconnu() throws Exception {
        verify("inexistant", "123456").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("FLOW_NOT_FOUND"));
    }

    @Test
    @DisplayName("Inscription complète par l'aide de test (utilisée par les autres classes)")
    void aideInscription() throws Exception {
        String token = registerAndVerify(mvc, brevo, particulier(email), email, ip);
        mvc.perform(get("/api/auth/me").header("X-Session-Token", token)).andExpect(status().isOk());
    }
}
