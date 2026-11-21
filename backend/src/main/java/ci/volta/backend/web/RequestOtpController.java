package ci.volta.backend.web;

import ci.volta.backend.verification.OtpRejected;
import ci.volta.backend.verification.RequestOtpService;
import ci.volta.backend.verification.RequestOtpService.OtpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Code de vérification d'une demande déposée. Public : la référence et le
 * secret de suivi remis au dépôt tiennent lieu de compte.
 */
@RestController
@RequestMapping("/api/public/requests/{reference}/otp")
public class RequestOtpController {

    public record SendBody(String token) {
    }

    public record VerifyBody(String token, String code) {
    }

    private final RequestOtpService otp;

    public RequestOtpController(RequestOtpService otp) {
        this.otp = otp;
    }

    @GetMapping
    public OtpStatus status(@PathVariable String reference, @RequestParam String token) {
        return otp.status(reference, token);
    }

    @PostMapping({"/send", "/resend"})
    public OtpStatus send(@PathVariable String reference, @RequestBody(required = false) SendBody body) {
        return otp.send(reference, body == null ? null : body.token());
    }

    @PostMapping("/verify")
    public OtpStatus verify(@PathVariable String reference, @RequestBody(required = false) VerifyBody body) {
        return otp.verify(reference, body == null ? null : body.token(), body == null ? null : body.code());
    }

    /** 429 avec {@code Retry-After} quand c'est un délai ; le message reste lisible. */
    @ExceptionHandler(OtpRejected.class)
    public ResponseEntity<Map<String, Object>> rejected(OtpRejected e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", e.getStatusCode().value());
        body.put("message", e.getReason());
        ResponseEntity.BodyBuilder b = ResponseEntity.status(e.getStatusCode());
        if (e.retryAfterSeconds() > 0) b.header(HttpHeaders.RETRY_AFTER, String.valueOf(e.retryAfterSeconds()));
        return b.body(body);
    }
}
