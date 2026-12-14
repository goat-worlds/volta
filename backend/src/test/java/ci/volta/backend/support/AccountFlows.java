package ci.volta.backend.support;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Inscription complète (formulaire puis code reçu par e-mail) pour les tests HTTP. */
public final class AccountFlows {

    private static final Pattern CODE = Pattern.compile("Code : (\\d{6})");

    private AccountFlows() {
    }

    public static String field(String json, String name) {
        Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        assertThat(m.find()).as("champ " + name + " dans " + json).isTrue();
        return m.group(1);
    }

    /** Le dernier code envoyé à cette adresse (version texte de l'e-mail). */
    public static String lastCodeFor(RecordingBrevoTransport brevo, String email) {
        List<RecordingBrevoTransport.Call> calls = brevo.to("/smtp/email").stream()
                .filter(c -> c.json().contains("\"" + email + "\"")).toList();
        assertThat(calls).as("e-mail envoyé à " + email).isNotEmpty();
        for (int i = calls.size() - 1; i >= 0; i--) {
            Matcher m = CODE.matcher(calls.get(i).json());
            if (m.find()) return m.group(1);
        }
        throw new AssertionError("aucun code dans les e-mails envoyés à " + email);
    }

    public static ResultActions post(MockMvc mvc, String path, String json, String ip) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                .header("X-Forwarded-For", ip)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    /** Inscrit puis vérifie le compte ; rend le jeton de session. */
    public static String registerAndVerify(MockMvc mvc, RecordingBrevoTransport brevo, String registerJson,
                                           String email, String ip) throws Exception {
        String body = post(mvc, "/api/auth/register", registerJson, ip)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String flowId = field(body, "flowId");
        String code = lastCodeFor(brevo, email);
        String auth = post(mvc, "/api/auth/signup/verify",
                "{\"flowId\":\"" + flowId + "\",\"code\":\"" + code + "\"}", ip)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return field(auth, "token");
    }

    public static String randomIp() {
        return "10." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "." + (1 + (int) (Math.random() * 250));
    }
}
