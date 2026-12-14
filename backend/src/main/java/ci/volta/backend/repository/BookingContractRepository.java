package ci.volta.backend.repository;

import ci.volta.backend.model.BookingContract;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BookingContractRepository extends JpaRepository<BookingContract, String> {

    Optional<BookingContract> findBySourceTypeAndSourceId(String sourceType, String sourceId);

    List<BookingContract> findByClientUserIdOrderByCreatedAtDesc(String clientUserId);

    List<BookingContract> findAllByOrderByCreatedAtDesc();
}
