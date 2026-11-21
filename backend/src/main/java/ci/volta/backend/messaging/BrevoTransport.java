package ci.volta.backend.messaging;

/** Appel HTTP vers Brevo ; remplacé dans les tests pour qu'aucun ne parte. */
public interface BrevoTransport {

    record Response(int status, String body) {
    }

    Response post(String url, String apiKey, String json) throws Exception;
}
