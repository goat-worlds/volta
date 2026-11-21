package ci.volta.backend.support;

import ci.volta.backend.messaging.BrevoTransport;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Faux Brevo, dans tous les contextes de test : aucun test ne peut appeler Brevo. */
@Component
@Primary
public class RecordingBrevoTransport implements BrevoTransport {

    public record Call(String url, String apiKey, String json) {
    }

    public final List<Call> calls = new CopyOnWriteArrayList<>();
    private volatile int status = 201;

    public void reset() {
        calls.clear();
        status = 201;
    }

    public void respondWith(int s) {
        status = s;
    }

    public List<Call> to(String suffix) {
        return calls.stream().filter(c -> c.url().endsWith(suffix)).toList();
    }

    @Override
    public Response post(String url, String apiKey, String json) {
        calls.add(new Call(url, apiKey, json));
        return new Response(status, status >= 300 ? "{\"code\":\"invalid_parameter\",\"message\":\"x\"}" : "{}");
    }
}
