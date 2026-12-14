package ci.volta.backend.account;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Refus lié à un compte, avec un code que l'écran reconnaît
 * ({@code EMAIL_NOT_VERIFIED}, {@code CODE_EXPIRED}…) et les données utiles
 * pour la suite ({@code flowId}, {@code maskedEmail}, {@code retryAfterSeconds}).
 *
 * Ne déclenche pas l'annulation de la transaction : un essai raté doit rester
 * compté (voir les {@code noRollbackFor} de {@link AccountCodeService}).
 */
public class AuthRefusal extends ResponseStatusException {

    private final String code;
    private final Map<String, Object> extras = new LinkedHashMap<>();

    public AuthRefusal(HttpStatus status, String code, String message) {
        super(status, message);
        this.code = code;
    }

    public AuthRefusal with(String key, Object value) {
        if (value != null) extras.put(key, value);
        return this;
    }

    public String code() {
        return code;
    }

    public Map<String, Object> extras() {
        return extras;
    }
}
