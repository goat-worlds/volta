package ci.volta.backend.account;

import ci.volta.backend.messaging.BrevoService;
import ci.volta.backend.messaging.EmailLayout;
import ci.volta.backend.model.AccountCode;
import ci.volta.backend.model.AppDataMark;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.AccountCodeRepository;
import ci.volta.backend.repository.AppDataMarkRepository;
import ci.volta.backend.service.AuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Moteur de code commun à l'inscription ({@code SIGNUP}) et au mot de passe
 * oublié ({@code PASSWORD_RESET}).
 *
 * <ul>
 *   <li>6 chiffres tirés par {@link SecureRandom}, valables 10 minutes ;</li>
 *   <li>stockés en empreinte HMAC-SHA256 liée au parcours, comparés en temps
 *       constant ; 5 essais, puis le code est invalidé ;</li>
 *   <li>renvoi : 60 s minimum, 5 codes par heure et par compte, 20 par heure
 *       et par IP, comptés en base ;</li>
 *   <li>une entrée d'audit pour chaque envoi, échec, blocage et réussite,
 *       sans le code ni l'adresse en clair.</li>
 * </ul>
 *
 * <p>Les méthodes sont appelées depuis les transactions d'{@link
 * ci.volta.backend.service.AuthService}, déclarées {@code noRollbackFor =
 * AuthRefusal.class} : un essai raté reste compté.
 *
 * <p>Clé HMAC : {@code VOLTA_OTP_SECRET} s'il est défini, sinon une clé tirée
 * une fois et gardée en base ({@code app_data_marks}) : aucune variable de
 * plus à configurer, et les masques fictifs restent stables d'un redémarrage
 * à l'autre.
 */
@Service
public class AccountCodeService {

    private static final Logger log = LoggerFactory.getLogger(AccountCodeService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String KEY_MARK = "account-code-hmac-key";

    /** Ce que l'écran reçoit pour poursuivre un parcours. */
    public record FlowView(String flowId, String maskedEmail, long resendInSeconds, Instant expiresAt) {
    }

    private final AccountCodeRepository codes;
    private final AppDataMarkRepository marks;
    private final BrevoService brevo;
    private final AuditService audit;
    private final TransactionTemplate newTx;
    private final Clock clock;
    private final String configuredSecret;
    private final Duration ttl;
    private final int maxAttempts;
    private final Duration cooldown;
    private final int maxPerAccountHour;
    private final int maxPerIpHour;
    private final int maxResetStartsPerIpHour;
    private final int maxEmailAttempts;
    private volatile byte[] key;

    public AccountCodeService(AccountCodeRepository codes, AppDataMarkRepository marks,
                              BrevoService brevo, AuditService audit, PlatformTransactionManager tx,
                              Optional<Clock> clock,
                              @Value("${volta.otp.secret:}") String secret,
                              @Value("${volta.auth.code.ttl-minutes:10}") long ttlMinutes,
                              @Value("${volta.auth.code.max-attempts:5}") int maxAttempts,
                              @Value("${volta.auth.code.cooldown-seconds:60}") long cooldownSeconds,
                              @Value("${volta.auth.code.max-per-account-hour:5}") int maxPerAccountHour,
                              @Value("${volta.auth.code.max-per-ip-hour:20}") int maxPerIpHour,
                              @Value("${volta.auth.reset.max-starts-per-ip-hour:30}") int maxResetStartsPerIpHour,
                              @Value("${volta.auth.reset.max-email-attempts:5}") int maxEmailAttempts) {
        this.codes = codes;
        this.marks = marks;
        this.brevo = brevo;
        this.audit = audit;
        this.newTx = new TransactionTemplate(tx);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock.orElse(Clock.systemUTC());
        this.configuredSecret = secret == null ? "" : secret.trim();
        this.ttl = Duration.ofMinutes(Math.max(1, ttlMinutes));
        this.maxAttempts = Math.max(1, maxAttempts);
        this.cooldown = Duration.ofSeconds(Math.max(0, cooldownSeconds));
        this.maxPerAccountHour = Math.max(1, maxPerAccountHour);
        this.maxPerIpHour = Math.max(1, maxPerIpHour);
        this.maxResetStartsPerIpHour = Math.max(1, maxResetStartsPerIpHour);
        this.maxEmailAttempts = Math.max(1, maxEmailAttempts);
    }

    public int ttlMinutes() {
        return (int) ttl.toMinutes();
    }

    public Instant now() {
        return Instant.now(clock);
    }

    // ------------------------------------------------------------------ empreintes

    private byte[] key() {
        byte[] k = key;
        if (k != null) return k;
        synchronized (this) {
            if (key == null) {
                key = configuredSecret.length() >= 32
                        ? sha256(("account-codes|" + configuredSecret).getBytes(StandardCharsets.UTF_8))
                        : HexFormat.of().parseHex(storedKey());
            }
            return key;
        }
    }

    /** La clé de repli, tirée une seule fois et gardée en base, dans sa propre transaction. */
    private String storedKey() {
        return newTx.execute(status -> marks.findById(KEY_MARK).map(m -> m.details).orElseGet(() -> {
            byte[] b = new byte[32];
            RANDOM.nextBytes(b);
            AppDataMark m = new AppDataMark();
            m.id = KEY_MARK;
            m.appliedAt = Instant.now(clock);
            m.details = HexFormat.of().formatHex(b);
            marks.saveAndFlush(m);
            log.info("Clé des codes de compte créée en base (VOLTA_OTP_SECRET absent)");
            return m.details;
        }));
    }

    byte[] hmacBytes(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key(), "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC indisponible", e);
        }
    }

    String hmac(String value) {
        return HexFormat.of().formatHex(hmacBytes(value));
    }

    private static byte[] sha256(byte[] in) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(in);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public String identifierHash(String normalizedIdentifier) {
        return hmac("id|" + (normalizedIdentifier == null ? "" : normalizedIdentifier.toLowerCase(Locale.ROOT)));
    }

    String ipHash(String ip) {
        return hmac("ip|" + (ip == null ? "" : ip.trim()));
    }

    /** Masque fictif stable pour une saisie qui ne correspond à aucun compte joignable. */
    public String decoyMask(String normalizedIdentifier) {
        return EmailMask.decoy(hmacBytes("decoy|" + normalizedIdentifier.toLowerCase(Locale.ROOT)));
    }

    private String codeHash(String flowId, String code) {
        return hmac("code|" + flowId + "|" + code);
    }

    private static String randomToken(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static String newCode() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    // ------------------------------------------------------------------ parcours

    /** Ouvre un parcours sans envoyer de code (l'envoi se fait par {@link #send}). */
    public AccountCode open(String purpose, UserAccount user, String identifierHash, String maskedEmail, String ip) {
        AccountCode c = new AccountCode();
        c.id = "ac-" + UUID.randomUUID();
        c.flowId = randomToken(24);
        c.purpose = purpose;
        c.userId = user == null ? null : user.id;
        c.identifierHash = identifierHash;
        c.ipHash = ipHash(ip);
        c.maskedEmail = maskedEmail;
        c.attempts = 0;
        c.emailAttempts = 0;
        c.createdAt = Instant.now(clock);
        return codes.save(c);
    }

    /** Dernier parcours d'inscription encore ouvert pour ce compte, sinon un nouveau. */
    public String signupFlowFor(UserAccount user, String ip) {
        return codes.findFirstByUserIdAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(user.id, AccountCode.SIGNUP)
                .map(c -> c.flowId)
                .orElseGet(() -> open(AccountCode.SIGNUP, user, identifierHash(user.email),
                        EmailMask.mask(user.email), ip).flowId);
    }

    /** Les lignes du parcours, la plus récente en tête ; 404 s'il n'existe pas ou n'a pas cet objet. */
    public List<AccountCode> lockFlow(String flowId, String purpose) {
        List<AccountCode> rows = flowId == null || flowId.isBlank() ? List.of() : codes.lockFlow(flowId.trim());
        if (rows.isEmpty() || !purpose.equals(rows.get(0).purpose)) {
            throw new AuthRefusal(HttpStatus.NOT_FOUND, "FLOW_NOT_FOUND",
                    "Cette demande n'est plus valable. Recommencez depuis le début.");
        }
        return rows;
    }

    public FlowView view(List<AccountCode> rows) {
        AccountCode head = rows.get(0);
        Instant now = Instant.now(clock);
        Instant lastSent = lastSent(rows);
        long wait = lastSent == null ? 0 : Math.max(0, Duration.between(now, lastSent.plus(cooldown)).toSeconds());
        AccountCode active = active(rows);
        return new FlowView(head.flowId, head.maskedEmail, wait, active == null ? null : active.expiresAt);
    }

    private static Instant lastSent(List<AccountCode> rows) {
        return rows.stream().map(r -> r.sentAt).filter(Objects::nonNull).max(Instant::compareTo).orElse(null);
    }

    private static AccountCode active(List<AccountCode> rows) {
        return rows.stream()
                .filter(r -> r.codeHash != null && r.consumedAt == null && r.invalidatedAt == null)
                .findFirst().orElse(null);
    }

    /**
     * Envoie (ou simule) un nouveau code sur ce parcours.
     *
     * @param recipient adresse réelle, ou {@code null} pour un parcours simulé :
     *                  tout se passe comme pour un vrai compte (délais, limites,
     *                  réponse), sans qu'aucun e-mail ne parte.
     */
    public FlowView send(List<AccountCode> rows, UserAccount user, String recipient, String ip) {
        Instant now = Instant.now(clock);
        AccountCode head = rows.get(0);
        Instant lastSent = lastSent(rows);
        if (lastSent != null && now.isBefore(lastSent.plus(cooldown))) {
            long wait = Math.max(1, Duration.between(now, lastSent.plus(cooldown)).toSeconds());
            throw new AuthRefusal(HttpStatus.TOO_MANY_REQUESTS, "RESEND_TOO_SOON",
                    "Patientez " + wait + " s avant de demander un nouveau code.")
                    .with("retryAfterSeconds", wait);
        }
        Instant hourAgo = now.minus(Duration.ofHours(1));
        String uid = head.userId == null ? "" : head.userId;
        if (head.userId != null && codes.countByUserIdAndSentAtAfter(head.userId, hourAgo) >= maxPerAccountHour) {
            audit.record("AUTH_CODE_LIMIT", "USER", uid, head.purpose, "limite par compte");
            throw new AuthRefusal(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_CODES",
                    "Trop de codes demandés. Réessayez dans une heure.").with("retryAfterSeconds", 3600);
        }
        String ipH = ipHash(ip);
        if (codes.countByIpHashAndSentAtAfter(ipH, hourAgo) >= maxPerIpHour) {
            audit.record("AUTH_CODE_LIMIT", "USER", uid, head.purpose, "limite par IP");
            throw new AuthRefusal(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_CODES",
                    "Trop de codes demandés. Réessayez dans une heure.").with("retryAfterSeconds", 3600);
        }

        for (AccountCode r : rows) {
            if (r.codeHash != null && r.consumedAt == null && r.invalidatedAt == null) {
                r.invalidatedAt = now;
                codes.save(r);
            }
        }
        AccountCode target = head.codeHash == null && head.sentAt == null ? head : copyOf(head);
        target.ipHash = ipH;
        String code = newCode();
        boolean real = recipient != null && user != null;
        // Parcours simulé : une empreinte qu'aucun code ne peut reproduire.
        target.codeHash = real ? codeHash(target.flowId, code) : hmac("void|" + UUID.randomUUID());
        target.sentAt = now;
        target.expiresAt = now.plus(ttl);
        target.attempts = 0;
        codes.save(target);

        if (real) {
            boolean signup = AccountCode.SIGNUP.equals(head.purpose);
            EmailLayout.Content c = signup
                    ? AccountEmails.signupCode(code, ttlMinutes())
                    : AccountEmails.resetCode(code, ttlMinutes());
            brevo.send(new BrevoService.Email(signup ? "account.signup.code" : "account.reset.code",
                    List.of(new BrevoService.Recipient(recipient, user.name)),
                    signup ? "VOLTA | Code de confirmation" : "VOLTA | Code de réinitialisation",
                    c.html(), c.text(), List.of()));
            audit.record("AUTH_CODE_SENT", "USER", user.id, head.purpose, head.maskedEmail);
        } else {
            audit.record("AUTH_CODE_SIMULATED", "USER", uid, head.purpose, "aucun envoi");
        }
        return new FlowView(head.flowId, head.maskedEmail, cooldown.toSeconds(), target.expiresAt);
    }

    private AccountCode copyOf(AccountCode head) {
        AccountCode c = new AccountCode();
        c.id = "ac-" + UUID.randomUUID();
        c.flowId = head.flowId;
        c.purpose = head.purpose;
        c.userId = head.userId;
        c.identifierHash = head.identifierHash;
        c.maskedEmail = head.maskedEmail;
        c.emailAttempts = head.emailAttempts;
        c.emailConfirmedAt = head.emailConfirmedAt;
        c.attempts = 0;
        c.createdAt = Instant.now(clock);
        return c;
    }

    /** Vérifie le code saisi ; rend la ligne consommée. Les échecs restent comptés. */
    public AccountCode verify(List<AccountCode> rows, String code) {
        Instant now = Instant.now(clock);
        AccountCode c = active(rows);
        String uid = rows.get(0).userId == null ? "" : rows.get(0).userId;
        String purpose = rows.get(0).purpose;
        if (c == null) {
            throw new AuthRefusal(HttpStatus.GONE, "CODE_EXPIRED", "Ce code n'est plus valable. Demandez-en un nouveau.");
        }
        if (now.isAfter(c.expiresAt)) {
            c.invalidatedAt = now;
            codes.save(c);
            audit.record("AUTH_CODE_EXPIRED", "USER", uid, purpose, c.maskedEmail);
            throw new AuthRefusal(HttpStatus.GONE, "CODE_EXPIRED", "Ce code a expiré. Demandez-en un nouveau.");
        }
        String typed = code == null ? "" : code.replaceAll("\\s", "");
        boolean ok = typed.matches("\\d{6}") && MessageDigest.isEqual(
                codeHash(c.flowId, typed).getBytes(StandardCharsets.US_ASCII),
                c.codeHash.getBytes(StandardCharsets.US_ASCII));
        if (!ok) {
            c.attempts = (c.attempts == null ? 0 : c.attempts) + 1;
            int left = maxAttempts - c.attempts;
            if (left <= 0) {
                c.invalidatedAt = now;
                codes.save(c);
                audit.record("AUTH_CODE_LOCKED", "USER", uid, purpose, c.maskedEmail);
                throw new AuthRefusal(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS",
                        "Trop d'essais. Demandez un nouveau code.").with("attemptsLeft", 0);
            }
            codes.save(c);
            audit.record("AUTH_CODE_FAILED", "USER", uid, purpose, c.maskedEmail);
            throw new AuthRefusal(HttpStatus.BAD_REQUEST, "CODE_INVALID",
                    "Code incorrect. " + left + (left > 1 ? " essais restants." : " essai restant."))
                    .with("attemptsLeft", left);
        }
        c.consumedAt = now;
        codes.save(c);
        audit.record("AUTH_CODE_VERIFIED", "USER", uid, purpose, c.maskedEmail);
        return c;
    }

    // ------------------------------------------------------------------ mot de passe oublié

    /** Limite les démarrages par IP (chaque démarrage crée une ligne). */
    public void requireResetStartAllowed(String ip) {
        Instant hourAgo = Instant.now(clock).minus(Duration.ofHours(1));
        if (codes.countByIpHashAndPurposeAndCreatedAtAfter(ipHash(ip), AccountCode.PASSWORD_RESET, hourAgo)
                >= maxResetStartsPerIpHour) {
            throw new AuthRefusal(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS",
                    "Trop de demandes. Réessayez dans une heure.").with("retryAfterSeconds", 3600);
        }
    }

    public void requireEmailAttemptsLeft(List<AccountCode> rows) {
        Integer n = rows.get(0).emailAttempts;
        if (n != null && n >= maxEmailAttempts) {
            throw new AuthRefusal(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS",
                    "Trop d'essais. Recommencez depuis le début.");
        }
    }

    /** Un complément d'adresse faux de plus. */
    public void countEmailMiss(List<AccountCode> rows) {
        AccountCode head = rows.get(0);
        head.emailAttempts = (head.emailAttempts == null ? 0 : head.emailAttempts) + 1;
        codes.save(head);
        audit.record("PASSWORD_RESET_EMAIL_MISMATCH", "USER", head.userId == null ? "" : head.userId,
                head.purpose, head.maskedEmail);
    }

    public void markEmailConfirmed(List<AccountCode> rows) {
        Instant now = Instant.now(clock);
        for (AccountCode r : rows) {
            r.emailConfirmedAt = now;
            codes.save(r);
        }
    }

    public boolean emailConfirmed(List<AccountCode> rows) {
        return rows.get(0).emailConfirmedAt != null;
    }

    /** Après le bon code : un jeton à usage unique, valable 10 minutes, pour choisir le mot de passe. */
    public String issueResetToken(AccountCode consumed) {
        String token = randomToken(32);
        consumed.resetTokenHash = hmac("reset|" + token);
        consumed.resetTokenExpiresAt = Instant.now(clock).plus(ttl);
        codes.save(consumed);
        return token;
    }

    private AccountCode resetRow(String token) {
        Instant now = Instant.now(clock);
        AccountCode c = token == null || token.isBlank() ? null
                : codes.findFirstByResetTokenHash(hmac("reset|" + token.trim())).orElse(null);
        if (c == null || c.userId == null || c.resetUsedAt != null || c.resetTokenExpiresAt == null
                || now.isAfter(c.resetTokenExpiresAt)) {
            throw new AuthRefusal(HttpStatus.GONE, "RESET_EXPIRED",
                    "Cette demande a expiré. Recommencez depuis « Mot de passe oublié ».");
        }
        return c;
    }

    /** Le compte du jeton, sans le consommer (un mot de passe refusé ne fait pas perdre le jeton). */
    public String peekResetToken(String token) {
        return resetRow(token).userId;
    }

    /** Le compte du jeton, qui est consommé. */
    public String consumeResetToken(String token) {
        AccountCode c = resetRow(token);
        c.resetUsedAt = Instant.now(clock);
        codes.save(c);
        return c.userId;
    }
}
