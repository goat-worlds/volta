package ci.volta.backend.repository;

import ci.volta.backend.model.AccountCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface AccountCodeRepository extends JpaRepository<AccountCode, String> {

    /** Le parcours, du plus récent au plus ancien, verrouillé : deux saisies simultanées ne comptent pas un seul essai. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from AccountCode c where c.flowId = ?1 order by c.createdAt desc")
    List<AccountCode> lockFlow(String flowId);

    Optional<AccountCode> findFirstByResetTokenHash(String resetTokenHash);

    long countByUserIdAndSentAtAfter(String userId, Instant since);

    long countByIpHashAndSentAtAfter(String ipHash, Instant since);

    long countByIpHashAndPurposeAndCreatedAtAfter(String ipHash, String purpose, Instant since);

    Optional<AccountCode> findFirstByUserIdAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(String userId, String purpose);
}
