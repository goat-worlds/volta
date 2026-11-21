package ci.volta.backend.api;

import ci.volta.backend.model.PublicRequest;
import ci.volta.backend.model.VerificationCode;
import ci.volta.backend.repository.NotificationRepository;
import ci.volta.backend.repository.PublicRequestRepository;
import ci.volta.backend.repository.VerificationCodeRepository;
import ci.volta.backend.security.PublicRateLimitFilter;
import ci.volta.backend.support.RecordingBrevoTransport;
import ci.volta.backend.verification.RequestOtpService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Vérification des demandes déposées par code (OTP), interrupteur activé et
 * Brevo « configuré » (faux transport : aucun appel réel).
 */
@SpringBootTest
@TestPropertySource(properties = {
        "volta.otp.enabled=true",
        "volta.otp.secret=secret-de-test-volta-otp-0123456789abcdef",
        "volta.brevo.api-key=test-brevo-key",
        "volta.brevo.sender-email=no-reply@voltaci.test",
        "volta.brevo.sms-sender=VOLTA"
})
class RequestOtpHttpTest {

    private static final Pattern CODE = Pattern.compile("code de vérification est (\\d{6})");

    @Autowired WebApplicationContext context;
    @Autowired RecordingBrevoTransport brevo;
    @Autowired PublicRequestRepository requests;
    @Autowired VerificationCodeRepository codes;
    @Autowired NotificationRepository notifications;
    @Autowired RequestOtpService otp;

    MockMvc mvc;
    String reference;
    String token;
    String phone;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        brevo.reset();
        phone = "07" + String.format("%08d", (long) (Math.random() * 100_000_000L));
        String body = deposit(phone, "client-" + System.nanoTime() + "@exemple.ci");
        reference = champ(body, "reference");
        token = champ(body, "trackingToken");
    }

    private String deposit(String tel, String email) throws Exception {
        String json = """
                {"kind":"RENTAL","intent":"RENT_EQUIPMENT","subject":"Pelle 20 t, 2 semaines","location":"Abidjan",
                 "contact":{"name":"Awa Koné","company":"BTP","phone":"%s","email":"%s","city":"Abidjan"},
                 "payload":{},"attachments":[]}
                """.formatted(tel, email);
        return mvc.perform(post("/api/public/requests").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    private ResultActions send() throws Exception {
        return mvc.perform(post("/api/public/requests/" + reference + "/otp/send")
                .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token + "\"}"));
    }

    private ResultActions verify(String code) throws Exception {
        return mvc.perform(post("/api/public/requests/" + reference + "/otp/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\",\"code\":\"" + code + "\"}"));
    }

    private String lastCode() {
        List<RecordingBrevoTransport.Call> sms = brevo.to("/transactionalSMS/sms");
        assertThat(sms).as("SMS envoyé").isNotEmpty();
        Matcher m = CODE.matcher(sms.get(sms.size() - 1).json());
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    private PublicRequest request() {
        return requests.findByReference(reference).orElseThrow();
    }

    private long adminNotices() {
        return notifications.findAll().stream()
                .filter(n -> n.message != null && n.message.contains(reference)).count();
    }

    private void ageLastCode(long seconds) {
        VerificationCode c = codes.findFirstByTargetTypeAndTargetIdOrderByCreatedAtDesc("REQUEST", request().id).orElseThrow();
        c.createdAt = c.createdAt.minusSeconds(seconds);
        c.expiresAt = c.expiresAt.minusSeconds(seconds);
        codes.save(c);
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    private static String champ(String json, String nom) {
        Matcher m = Pattern.compile("\"" + nom + "\":\"([^\"]+)\"").matcher(json);
        assertThat(m.find()).as(nom + " dans " + json).isTrue();
        return m.group(1);
    }

    @Test
    @DisplayName("Code valide : la demande n'entre dans le flux qu'après la saisie du code")
    void codeValide() throws Exception {
        assertThat(request().status).isEqualTo("PENDING_VERIFICATION");
        assertThat(adminNotices()).as("équipe non prévenue avant vérification").isZero();

        send().andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PENDING"))
                .andExpect(jsonPath("$.sentTo", containsString("SMS +225")))
                .andExpect(jsonPath("$.attemptsLeft").value(5));
        assertThat(brevo.to("/smtp/email")).as("un seul canal").isEmpty();
        String code = lastCode();

        VerificationCode stored = codes.findFirstByTargetTypeAndTargetIdOrderByCreatedAtDesc("REQUEST", request().id).orElseThrow();
        assertThat(stored.codeHash).hasSize(64).doesNotContain(code);

        verify(code).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("VERIFIED"));
        assertThat(request().status).isEqualTo("RECEIVED");
        assertThat(adminNotices()).isEqualTo(1);
        assertThat(brevo.to("/smtp/email")).anySatisfy(c -> {
            assertThat(c.json()).contains("request.received").contains("https://www.voltaci.com/suivi?ref=");
        });
    }

    @Test
    @DisplayName("Le SMS ne contient que le code et sa durée, sans aucun lien")
    void smsSansLien() throws Exception {
        send().andExpect(status().isOk());
        String json = brevo.to("/transactionalSMS/sms").get(0).json();
        String content = champ(json, "content");
        for (String f : List.of("http", "www", "://", ".com", ".ci")) {
            assertThat(content.toLowerCase()).doesNotContain(f);
        }
        assertThat(content).contains("5 min");
    }

    @Test
    @DisplayName("Code incorrect : refusé, essais décomptés ; cinq échecs invalident le code")
    void codeIncorrectEtTentatives() throws Exception {
        send().andExpect(status().isOk());
        String code = lastCode();
        for (int i = 4; i >= 1; i--) {
            verify(wrong(code)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", containsString(String.valueOf(i))));
        }
        verify(wrong(code)).andExpect(status().isTooManyRequests());
        verify(code).andExpect(status().isGone());
        assertThat(request().status).isEqualTo("PENDING_VERIFICATION");
    }

    @Test
    @DisplayName("Code expiré après 5 minutes")
    void codeExpire() throws Exception {
        send().andExpect(status().isOk());
        String code = lastCode();
        ageLastCode(301);
        verify(code).andExpect(status().isGone());
        assertThat(request().status).isEqualTo("PENDING_VERIFICATION");
    }

    @Test
    @DisplayName("Code déjà utilisé : la seconde saisie ne rejoue rien")
    void codeDejaUtilise() throws Exception {
        send().andExpect(status().isOk());
        String code = lastCode();
        verify(code).andExpect(status().isOk());
        verify(code).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("VERIFIED"));
        assertThat(adminNotices()).as("annonce faite une seule fois").isEqualTo(1);
    }

    @Test
    @DisplayName("Deux vérifications simultanées n'annoncent la demande qu'une fois")
    void verificationsSimultanees() throws Exception {
        send().andExpect(status().isOk());
        String code = lastCode();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Callable<Integer> c = () -> verify(code).andReturn().getResponse().getStatus();
            results.add(pool.submit(c));
        }
        for (Future<Integer> f : results) assertThat(f.get()).isIn(200, 409);
        pool.shutdown();
        assertThat(request().status).isEqualTo("RECEIVED");
        assertThat(adminNotices()).isEqualTo(1);
    }

    @Test
    @DisplayName("Renvoi : 60 s d'attente, 5 par heure, l'ancien code est invalidé")
    void renvoiLimite() throws Exception {
        send().andExpect(status().isOk());
        String first = lastCode();
        send().andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
        ageLastCode(61);
        send().andExpect(status().isOk());
        String second = lastCode();
        if (!first.equals(second)) verify(first).andExpect(status().isBadRequest());
        for (int i = 0; i < 3; i++) {
            ageLastCode(61);
            send().andExpect(status().isOk());
        }
        ageLastCode(61);
        send().andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.message", containsString("heure")));
        assertThat(brevo.to("/transactionalSMS/sms")).hasSize(5);
    }

    @Test
    @DisplayName("Dix codes par heure au plus vers un même numéro, toutes demandes confondues")
    void limiteParDestinataire() throws Exception {
        for (int i = 0; i < 10; i++) {
            String body = deposit(phone, "autre-" + System.nanoTime() + "@exemple.ci");
            mvc.perform(post("/api/public/requests/" + champ(body, "reference") + "/otp/send")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"token\":\"" + champ(body, "trackingToken") + "\"}")).andExpect(status().isOk());
        }
        send().andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.message", containsString("destinataire")));
    }

    @Test
    @DisplayName("Sans le secret de suivi, la demande est introuvable")
    void secretExige() throws Exception {
        mvc.perform(post("/api/public/requests/" + reference + "/otp/send")
                .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"faux\"}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/public/requests/" + reference + "/otp/verify")
                .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"123456\"}")).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/requests/" + reference + "/otp").param("token", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("NONE"));
    }

    @Test
    @DisplayName("Panne Brevo : la demande reste en attente, jamais vérifiée")
    void panneBrevo() throws Exception {
        brevo.respondWith(500);
        send().andExpect(status().isOk());
        assertThat(request().status).isEqualTo("PENDING_VERIFICATION");
        assertThat(adminNotices()).isZero();
    }

    @Test
    @DisplayName("Sans mobile ivoirien, le code part par e-mail")
    void repliEmail() throws Exception {
        String body = deposit("+33612345678", "fr-" + System.nanoTime() + "@exemple.fr");
        mvc.perform(post("/api/public/requests/" + champ(body, "reference") + "/otp/send")
                .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + champ(body, "trackingToken") + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sentTo", containsString("E-mail")));
        assertThat(brevo.to("/transactionalSMS/sms")).isEmpty();
        assertThat(brevo.to("/smtp/email")).hasSize(1);
    }

    @Test
    @DisplayName("Demande jamais vérifiée : fermée au bout de 30 minutes, sans prévenir l'équipe")
    void expiration() throws Exception {
        PublicRequest r = request();
        r.createdAt = Instant.now().minusSeconds(31 * 60).toString();
        requests.save(r);
        assertThat(otp.expireUnverified()).isGreaterThanOrEqualTo(1);
        assertThat(request().status).isEqualTo("EXPIRED");
        assertThat(adminNotices()).isZero();
        send().andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Limite par IP : 30 requêtes par minute sur les routes du code")
    void limiteParIp() throws Exception {
        MockMvc limited = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(new PublicRateLimitFilter()).apply(springSecurity()).build();
        String ip = "203.0.113." + (int) (Math.random() * 250);
        int refused = 0;
        for (int i = 0; i < 31; i++) {
            int st = limited.perform(get("/api/public/requests/" + reference + "/otp").param("token", token)
                    .header("X-Forwarded-For", "1.2.3.4, " + ip + ", 172.18.0.2"))
                    .andReturn().getResponse().getStatus();
            if (st == 429) refused++;
        }
        assertThat(refused).isEqualTo(1);
    }
}
