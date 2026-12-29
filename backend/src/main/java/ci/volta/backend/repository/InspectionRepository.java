package ci.volta.backend.repository;

import ci.volta.backend.model.Inspection;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InspectionRepository extends JpaRepository<Inspection, String> {
    long countByTechnicalTeamIdAndStatusIn(String technicalTeamId, java.util.Collection<String> status);

    java.util.List<Inspection> findByEquipmentId(String equipmentId);
}
