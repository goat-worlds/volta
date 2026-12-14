package ci.volta.backend.verification;

import ci.volta.backend.messaging.BrevoService;
import ci.volta.backend.messaging.PhoneNumbers;
import ci.volta.backend.model.PublicRequest;
import ci.volta.backend.model.VerificationCode;
import ci.volta.backend.repository.PublicRequestRepository;
import ci.volta.backend.repository.VerificationCodeRepository;
import ci.volta.backend.security.TrackingTokens;
import ci.volta.backend.service.AuditService;
import ci.volta.backend.service.PublicRequestService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Vérification des demandes déposées sur VOLTA par un code à usage unique.
 *
 * <p><b>Désactivée par défaut</b> ({@code VOLTA_OTP_ENABLED=false}) : le dépôt
 * reste celui d'avant. Activée, une nouvelle demande naît en
 * {@code PENDING_VERIFICATION} : ni l'équipe ni un fournisseur n'en sont
 * avertis tant que le déposant n'a pas saisi le code reçu.
 *
 * <ul>
 *   <li>6 chiffres ({@link SecureRandom}), valables 5 min, usage unique ;</li>
 *   <li>stockés en empreinte HMAC-SHA256 liée à la demande (clé
 *       {@code VOLTA_OTP_SECRET}, obligatoire : sans elle, aucun code ne part) ;</li>
 *   <li>5 essais par code, puis code invalidé ; comparaison en temps constant ;</li>
 *   <li>renvoi : 60 s d'attente, 5 par heure et par demande, 10 par heure vers
 *       un même numéro ou e-mail, quelle que soit la demande ;</li>
 *   <li>un seul canal : SMS (code seul, sans lien) vers un mobile ivoirien,
 *       sinon e-mail ;</li>
 *   <li>Brevo absent ou clé manquante : 503, rien n'est généré, la demande
 *       n'est jamais tenue pour vérifiée ;</li>
 *   <li>accès par la référence ET le secret de suivi remis au dépôt : la
 *       demande n'a pas forcément de compte ;</li>
 *   <li>demande jamais vérifiée : fermée ({@code EXPIRED}) au bout de 30 min.</li>
 * </ul>
 */
@Service
public class RequestOtpService {

    private static final Logger log = LoggerFactory.getLogger(RequestOtpService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    public static final String TARGET = "REQUEST";

    public record OtpStatus(String reference, String state, String channel, String sentTo, Instant expiresAt,
                            long resendInSeconds, int attemptsLeft, String requestStatus) {
    }

    private final boolean enabled;
    private final byte[] key;
    private final Duration ttl;
    private final int maxAttempts;
    private final Duration cooldown;
    private final int maxPerRequestHour;
    private final int maxPerRecipientHour;
    private final Duration pendingExpiry;
    private final PublicRequestRepository requests;
    private final VerificationCodeRepository codes;
    private final BrevoService brevo;
    private final AuditService audit;
    private final PublicRequestService requestService;
    private final Clock clock;

    public RequestOtpService(@Value("${volta.otp.enabled:false}") boolean enabled,
                             @Value("${volta.otp.secret:}") String secret,
                             @Value("${volta.otp.ttl-seconds:300}") long ttlSeconds,
                             @Value("${volta.otp.max-attempts:5}") int maxAttempts,
                             @Value("${volta.otp.resend-cooldown-seconds:60}") long cooldownSeconds,
                             @Value("${volta.otp.max-sends-per-hour:5}") int maxPerRequestHour,
                             @Value("${volta.otp.max-sends-per-recipient-hour:10}") int maxPerRecipientHour,
                             @Value("${volta.otp.pending-expiry-minutes:30}") long pendingExpiryMinutes,
                             PublicRequestRepository requests, VerificationCodeRepository codes,
                             BrevoService brevo, AuditService audit,
                             @Lazy PublicRequestService requestService,
                             Optional<Clock> clock) {
        this.enabled = enabled;
        this.key = secret == null || secret.trim().length() < 32 ? null
                : sha256(secret.trim().getBytes(StandardCharsets.UTF_8));
        this.ttl = Duration.ofSeconds(Math.max(60, ttlSeconds));
        this.maxAttempts = Math.max(1, maxAttempts);
        this.cooldown = Duration.ofSeconds(Math.max(0, cooldownSeconds));
        this.maxPerRequestHour = Math.max(1, maxPerRequestHour);
        this.maxPerRecipientHour = Math.max(1, maxPerRecipientHour);
        this.pendingExpiry = Duration.ofMinutes(Math.max(5, pendingExpiryMinutes));
        this.requests = requests;
        this.codes = codes;
        this.brevo = brevo;
        this.audit = audit;
        this.requestService = requestService;
        this.clock = clock.orElse(Clock.systemUTC());
        if (enabled && key == null) {
            log.error("VOLTA_OTP_ENABLED=true mais VOLTA_OTP_SECRET absent ou trop court (32 caractères minimum) : "
                    + "aucun code ne partira, les demandes resteront en attente de vérification");
        } else if (enabled && !brevo.emailEnabled() && !brevo.smsEnabled()) {
            log.warn("VOLTA_OTP_ENABLED=true mais Brevo n'est pas configuré : aucun code ne partira, "
                    + "les demandes resteront en attente de vérification");
        } else if (enabled) {
            log.info("Vérification des demandes par code : active");
        }
    }

    /** Les nouvelles demandes doivent-elles être vérifiées ? */
    public boolean required() {
        return enabled;
    }

    private boolean deliveryAvailable() {
        return key != null && (brevo.emailEnabled() || brevo.smsEnabled());
    }

    // ------------------------------------------------------------------ accès

    private PublicRequest locked(String reference, String token) {
        PublicRequest r = reference == null ? null
                : requests.lockByReference(reference.trim().toUpperCase()).orElse(null);
        /* Un secret faux répond comme une référence inconnue (même règle que le suivi). */
        if (r == null || token == null || !TrackingTokens.matches(r.trackingToken, token.trim())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Demande introuvable");
        }
        return r;
    }

    // ------------------------------------------------------------------ envoi

    @Transactional(noRollbackFor = OtpRejected.class)
    public OtpStatus send(String reference, String token) {
        PublicRequest r = locked(reference, token);
        if (!PublicRequestService.PENDING_VERIFICATION.equals(r.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette demande ne demande pas de vérification");
        }
        if (!deliveryAvailable()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "L'envoi du code est momentanément indisponible. Réessayez dans quelques minutes.");
        }
        Instant now = clock.instant();
        Optional<VerificationCode> last = codes.findFirstByTargetTypeAndTargetIdOrderByCreatedAtDesc(TARGET, r.id);
        if (last.isPresent() && now.isBefore(last.get().createdAt.plus(cooldown))) {
            long wait = Math.max(1, Duration.between(now, last.get().createdAt.plus(cooldown)).toSeconds() + 1);
            throw new OtpRejected(HttpStatus.TOO_MANY_REQUESTS, "Patientez " + wait + " s avant de demander un nouveau code", wait);
        }
        Instant hourAgo = now.minus(Duration.ofHours(1));
        if (codes.countByTargetTypeAndTargetIdAndCreatedAtAfter(TARGET, r.id, hourAgo) >= maxPerRequestHour) {
            throw new OtpRejected(HttpStatus.TOO_MANY_REQUESTS,
                    "Trop de codes demandés pour cette demande : réessayez dans une heure", 3600);
        }
        Optional<String> mobile = PhoneNumbers.ivorianMobile(r.contactPhone);
        boolean viaSms = brevo.smsEnabled() && mobile.isPresent();
        boolean viaEmail = !viaSms && brevo.emailEnabled() && r.contactEmail != null && r.contactEmail.contains("@");
        if (!viaSms && !viaEmail) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Aucun numéro mobile ivoirien ni e-mail utilisable pour recevoir le code.");
        }
        String recipient = viaSms ? mobile.get() : r.contactEmail.trim().toLowerCase();
        String recipientHash = hash("RECIPIENT", recipient);
        if (codes.countByRecipientHashAndCreatedAtAfter(recipientHash, hourAgo) >= maxPerRecipientHour) {
            throw new OtpRejected(HttpStatus.TOO_MANY_REQUESTS,
                    "Trop de codes envoyés à ce destinataire : réessayez dans une heure", 3600);
        }

        invalidateActive(r.id, now);
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        int minutes = (int) Math.max(1, ttl.toMinutes());
        String sentTo;
        if (viaSms) {
            brevo.sendSms("request.otp", mobile.get(), smsText(code, minutes));
            sentTo = "SMS " + PhoneNumbers.maskPhone(mobile.get());
        } else {
            brevo.sendEmail("request.otp", r.contactEmail, r.contactName,
                    "VOLTA | Votre code de vérification",
                    RequestEmails.otpHtml(r, code, minutes), RequestEmails.otpText(r, code, minutes));
            sentTo = "E-mail " + PhoneNumbers.maskEmail(r.contactEmail);
        }
        VerificationCode c = new VerificationCode();
        c.id = "otp-" + UUID.randomUUID();
        c.targetType = TARGET;
        c.targetId = r.id;
        c.codeHash = hash(r.id, code);
        c.expiresAt = now.plus(ttl);
        c.createdAt = now;
        c.channel = viaSms ? "SMS" : "EMAIL";
        c.recipientHash = recipientHash;
        codes.save(c);
        audit.record("REQUEST_OTP_SENT", "REQUEST", r.id, r.reference, c.channel);
        return status(r, Optional.of(c), sentTo);
    }

    /** Le SMS ne contient que le code et sa durée : jamais de lien, pour qu'un faux SMS se repère. */
    static String smsText(String code, int minutes) {
        return "VOLTA : votre code de vérification est " + code + " (valable " + minutes
                + " min). Ne le communiquez à personne.";
    }

    // ------------------------------------------------------------------ vérification

    @Transactional(noRollbackFor = OtpRejected.class)
    public OtpStatus verify(String reference, String token, String rawCode) {
        PublicRequest r = locked(reference, token);
        String code = rawCode == null ? "" : rawCode.replaceAll("\\s", "");
        if (!code.matches("[0-9]{6}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le code comporte 6 chiffres");
        }
        if (!PublicRequestService.PENDING_VERIFICATION.equals(r.status)) {
            /* Double soumission : la première a déjà vérifié. Rien n'est rejoué. */
            if (codes.countByTargetTypeAndTargetIdAndConsumedAtIsNotNull(TARGET, r.id) > 0) {
                return status(r, Optional.empty(), null);
            }
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette demande ne demande pas de vérification");
        }
        if (key == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Vérification momentanément indisponible");
        }
        Instant now = clock.instant();
        List<VerificationCode> active = codes
                .findByTargetTypeAndTargetIdAndConsumedAtIsNullAndInvalidatedAtIsNullOrderByCreatedAtDesc(TARGET, r.id);
        VerificationCode c = active.isEmpty() ? null : active.get(0);
        if (c == null || !now.isBefore(c.expiresAt)) {
            if (c != null) {
                c.invalidatedAt = now;
                codes.save(c);
            }
            throw new OtpRejected(HttpStatus.GONE, "Code expiré : demandez-en un nouveau");
        }
        boolean ok = MessageDigest.isEqual(c.codeHash.getBytes(StandardCharsets.US_ASCII),
                hash(r.id, code).getBytes(StandardCharsets.US_ASCII));
        if (!ok) {
            c.attempts++;
            int left = maxAttempts - c.attempts;
            if (left <= 0) {
                c.invalidatedAt = now;
                codes.save(c);
                audit.record("REQUEST_OTP_LOCKED", "REQUEST", r.id, r.reference, "trop d'essais");
                throw new OtpRejected(HttpStatus.TOO_MANY_REQUESTS, "Trop d'essais : demandez un nouveau code");
            }
            codes.save(c);
            audit.record("REQUEST_OTP_FAILED", "REQUEST", r.id, r.reference, "essai erroné");
            throw new OtpRejected(HttpStatus.BAD_REQUEST,
                    "Code incorrect : " + left + (left > 1 ? " essais restants" : " essai restant"));
        }
        c.consumedAt = now;
        codes.save(c);
        audit.record("REQUEST_OTP_VERIFIED", "REQUEST", r.id, r.reference, c.channel);
        requestService.markVerified(r);
        return status(r, Optional.of(c), null);
    }

    @Transactional(readOnly = true)
    public OtpStatus status(String reference, String token) {
        PublicRequest r = reference == null ? null
                : requests.findByReference(reference.trim().toUpperCase()).orElse(null);
        if (r == null || token == null || !TrackingTokens.matches(r.trackingToken, token.trim())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Demande introuvable");
        }
        return status(r, codes.findFirstByTargetTypeAndTargetIdOrderByCreatedAtDesc(TARGET, r.id), null);
    }

    private OtpStatus status(PublicRequest r, Optional<VerificationCode> last, String sentTo) {
        Instant now = clock.instant();
        if (!PublicRequestService.PENDING_VERIFICATION.equals(r.status)) {
            boolean verified = codes.countByTargetTypeAndTargetIdAndConsumedAtIsNotNull(TARGET, r.id) > 0;
            return new OtpStatus(r.reference, verified ? "VERIFIED" : "NOT_REQUIRED", null, null, null, 0, 0, r.status);
        }
        if (last.isEmpty()) {
            return new OtpStatus(r.reference, "NONE", null, null, null, 0, maxAttempts, r.status);
        }
        VerificationCode c = last.get();
        boolean usable = c.consumedAt == null && c.invalidatedAt == null && now.isBefore(c.expiresAt);
        long resendIn = Math.max(0, Duration.between(now, c.createdAt.plus(cooldown)).toSeconds());
        return new OtpStatus(r.reference, usable ? "PENDING" : "EXPIRED", c.channel, sentTo,
                usable ? c.expiresAt : null, resendIn, usable ? maxAttempts - c.attempts : 0, r.status);
    }

    private void invalidateActive(String targetId, Instant now) {
        codes.findByTargetTypeAndTargetIdAndConsumedAtIsNullAndInvalidatedAtIsNullOrderByCreatedAtDesc(TARGET, targetId)
                .forEach(c -> {
                    c.invalidatedAt = now;
                    codes.save(c);
                });
    }

    // ------------------------------------------------------------------ expiration

    /** Demandes jamais vérifiées : fermées passé le délai, sans prévenir personne. */
    @Scheduled(fixedDelayString = "${volta.otp.sweep-ms:60000}", initialDelayString = "${volta.otp.sweep-initial-delay-ms:60000}")
    @Transactional
    public int expireUnverified() {
        String limit = clock.instant().minus(pendingExpiry).toString();
        int n = 0;
        for (PublicRequest r : requests.findByStatusAndCreatedAtLessThan(PublicRequestService.PENDING_VERIFICATION, limit)) {
            requestService.markExpired(r);
            n++;
        }
        return n;
    }

    // ------------------------------------------------------------------ empreintes

    String hash(String targetId, String code) {
        if (key == null) throw new IllegalStateException("VOLTA_OTP_SECRET manquant");
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((TARGET + ":" + targetId + ":" + code)
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC indisponible", e);
        }
    }

    private static byte[] sha256(byte[] in) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(in);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
