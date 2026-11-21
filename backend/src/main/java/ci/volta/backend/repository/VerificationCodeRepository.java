package ci.volta.backend.repository;

import ci.volta.backend.model.VerificationCode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface VerificationCodeRepository extends JpaRepository<VerificationCode, String> {

    List<VerificationCode> findByTargetTypeAndTargetIdAndConsumedAtIsNullAndInvalidatedAtIsNullOrderByCreatedAtDesc(
            String targetType, String targetId);

    Optional<VerificationCode> findFirstByTargetTypeAndTargetIdOrderByCreatedAtDesc(String targetType, String targetId);

    long countByTargetTypeAndTargetIdAndCreatedAtAfter(String targetType, String targetId, Instant after);

    long countByRecipientHashAndCreatedAtAfter(String recipientHash, Instant after);

    long countByTargetTypeAndTargetIdAndConsumedAtIsNotNull(String targetType, String targetId);
}
