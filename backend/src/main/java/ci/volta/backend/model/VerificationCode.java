package ci.volta.backend.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Code de vérification d'une demande (OTP). Le code n'est jamais stocké :
 * seule son empreinte HMAC-SHA256, liée à la demande, l'est.
 */
@Entity
@Table(name = "verification_codes", indexes = {
        @Index(name = "idx_vc_target", columnList = "targetType,targetId"),
        @Index(name = "idx_vc_recipient", columnList = "recipientHash,createdAt")
})
public class VerificationCode {
    @Id
    public String id;
    @Column(nullable = false, length = 30)
    public String targetType;
    @Column(nullable = false, length = 100)
    public String targetId;
    @Column(nullable = false, length = 64)
    public String codeHash;
    @Column(nullable = false)
    public Instant expiresAt;
    public int attempts;
    @Column(nullable = false)
    public Instant createdAt;
    public Instant consumedAt;
    public Instant invalidatedAt;
    /** SMS ou EMAIL, pour le diagnostic ; jamais l'adresse. */
    @Column(length = 10)
    public String channel;
    /** Empreinte HMAC du numéro ou de l'e-mail : limite les envois vers un même destinataire. */
    @Column(length = 64)
    public String recipientHash;
}
