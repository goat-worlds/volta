package ci.volta.backend.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * Le contrat PDF d'une demande validée, d'une réservation confirmée ou d'une
 * commande Market validée.
 *
 * Un seul par objet (contrainte d'unicité sur la source) : un double clic,
 * une relance réseau ou un redémarrage ne produisent jamais deux contrats
 * différents pour le même marché. Le PDF est gardé tel qu'il a été envoyé.
 */
@Entity
@Table(name = "booking_contracts",
        uniqueConstraints = @UniqueConstraint(name = "uk_contract_source", columnNames = {"sourceType", "sourceId"}),
        indexes = @Index(name = "idx_contract_client", columnList = "clientUserId"))
public class BookingContract {

    public static final String PUBLIC_REQUEST = "PUBLIC_REQUEST";
    public static final String RENTAL = "RENTAL";
    public static final String PURCHASE = "PURCHASE";

    @Id
    public String id;
    @Column(nullable = false, length = 40)
    public String reference;
    @Column(nullable = false, length = 20)
    public String sourceType;
    @Column(nullable = false, length = 60)
    public String sourceId;
    /** La référence de la demande, de la réservation ou de la commande. */
    @Column(length = 40)
    public String sourceReference;
    @Column(length = 40)
    public String clientUserId;
    public String clientName;
    public String clientEmail;
    /** Ce que porte le contrat : engin, service ou pièce. */
    public String subject;
    public Long amount;
    @Column(length = 20)
    public String version;
    @Column(length = 64)
    public String sha256;
    public long size;
    @Column(nullable = false)
    public Instant createdAt;
    /** Quand le contrat est parti par e-mail (client et équipe). */
    public Instant emailedAt;
    @JsonIgnore
    @Column(columnDefinition = "TEXT")
    public String pdfBase64;
}
