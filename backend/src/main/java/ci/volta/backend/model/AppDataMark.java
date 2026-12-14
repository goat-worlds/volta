package ci.volta.backend.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Repère d'une opération sur les données déjà faite.
 *
 * Le schéma vit sous {@code ddl-auto=update}, sans outil de migration : une
 * opération qui ne doit tourner qu'une fois (marquer vérifiés les comptes
 * d'avant la vérification par e-mail) pose ici son repère et ne recommence
 * jamais, même après des dizaines de redémarrages.
 */
@Entity
@Table(name = "app_data_marks")
public class AppDataMark {
    @Id
    @Column(length = 80)
    public String id;
    @Column(nullable = false)
    public Instant appliedAt;
    @Column(columnDefinition = "TEXT")
    public String details;
}
