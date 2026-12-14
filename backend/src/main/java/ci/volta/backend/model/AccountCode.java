package ci.volta.backend.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Code envoyé par e-mail pour un compte : validation de l'inscription
 * ({@code SIGNUP}) ou mot de passe oublié ({@code PASSWORD_RESET}).
 *
 * <p>Distinct de {@link VerificationCode}, qui vérifie les demandes déposées.
 *
 * <p>Une ligne par code envoyé ; les lignes d'un même parcours partagent un
 * {@code flowId}, l'identifiant opaque que garde le navigateur. Les limites
 * (60 s entre deux envois, 5 par heure et par compte, plafond par IP) se
 * comptent sur ces lignes, en base : elles tiennent après un redémarrage.
 *
 * <p>Rien n'est stocké en clair : le code, le jeton de réinitialisation,
 * l'identifiant saisi et l'IP n'y figurent qu'en empreinte HMAC-SHA256.
 */
@Entity
@Table(name = "account_codes", indexes = {
        @Index(name = "idx_ac_flow", columnList = "flowId,createdAt"),
        @Index(name = "idx_ac_user", columnList = "userId,createdAt"),
        @Index(name = "idx_ac_ip", columnList = "ipHash,createdAt"),
        @Index(name = "idx_ac_reset", columnList = "resetTokenHash")
})
public class AccountCode {

    public static final String SIGNUP = "SIGNUP";
    public static final String PASSWORD_RESET = "PASSWORD_RESET";

    @Id
    public String id;
    @Column(nullable = false, length = 64)
    public String flowId;
    @Column(nullable = false, length = 20)
    public String purpose;
    /** Nul quand l'identifiant saisi ne correspond à aucun compte (parcours simulé). */
    @Column(length = 40)
    public String userId;
    @Column(length = 64)
    public String identifierHash;
    @Column(length = 64)
    public String ipHash;
    /** Ce que l'écran affiche : j•••••r@g•••l.com. */
    @Column(length = 160)
    public String maskedEmail;
    /** Nul tant qu'aucun code n'est parti (mot de passe oublié, avant le complément d'e-mail). */
    @Column(length = 64)
    public String codeHash;
    public Instant sentAt;
    public Instant expiresAt;
    public Integer attempts;
    /** Compléments d'adresse faux sur ce parcours (mot de passe oublié). */
    public Integer emailAttempts;
    public Instant emailConfirmedAt;
    public Instant consumedAt;
    public Instant invalidatedAt;
    @Column(length = 64)
    public String resetTokenHash;
    public Instant resetTokenExpiresAt;
    public Instant resetUsedAt;
    @Column(nullable = false)
    public Instant createdAt;
}
