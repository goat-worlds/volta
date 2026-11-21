package ci.volta.backend.verification;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Refus d'un envoi ou d'un code qui ne doit PAS annuler la transaction : le
 * compteur d'essais, l'invalidation d'un code épuisé restent enregistrés.
 */
public class OtpRejected extends ResponseStatusException {

    private final long retryAfterSeconds;

    public OtpRejected(HttpStatus status, String reason, long retryAfterSeconds) {
        super(status, reason);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public OtpRejected(HttpStatus status, String reason) {
        this(status, reason, 0);
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
