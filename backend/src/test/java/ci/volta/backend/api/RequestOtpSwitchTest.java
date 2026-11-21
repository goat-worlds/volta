package ci.volta.backend.api;

import ci.volta.backend.repository.PublicRequestRepository;
import ci.volta.backend.support.RecordingBrevoTransport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** OTP activé mais Brevo non configuré : la demande n'est jamais tenue pour vérifiée. */
@SpringBootTest
@TestPropertySource(properties = {
        "volta.otp.enabled=true",
        "volta.otp.secret=secret-de-test-volta-otp-0123456789abcdef"
})
class RequestOtpSwitchTest {

    @Autowired WebApplicationContext context;
    @Autowired PublicRequestRepository requests;
    @Autowired RecordingBrevoTransport brevo;

    @Test
    @DisplayName("Sans Brevo : demande en attente, envoi refusé (503), aucun appel")
    void sansBrevo() throws Exception {
        brevo.reset();
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String body = mvc.perform(post("/api/public/requests").contentType(MediaType.APPLICATION_JSON).content("""
                {"kind":"RENTAL","intent":"RENT_EQUIPMENT","subject":"Grue","location":"Abidjan",
                 "contact":{"name":"Awa","company":"","phone":"0701020304","email":"awa@exemple.ci","city":""},
                 "payload":{},"attachments":[]}
                """)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String ref = champ(body, "reference");
        String token = champ(body, "trackingToken");
        mvc.perform(post("/api/public/requests/" + ref + "/otp/send").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}")).andExpect(status().isServiceUnavailable());
        mvc.perform(post("/api/public/requests/" + ref + "/otp/verify").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\",\"code\":\"123456\"}")).andExpect(status().is4xxClientError());
        assertThat(requests.findByReference(ref).orElseThrow().status).isEqualTo("PENDING_VERIFICATION");
        assertThat(brevo.calls).isEmpty();
    }

    private static String champ(String json, String nom) {
        Matcher m = Pattern.compile("\"" + nom + "\":\"([^\"]+)\"").matcher(json);
        assertThat(m.find()).isTrue();
        return m.group(1);
    }
}
