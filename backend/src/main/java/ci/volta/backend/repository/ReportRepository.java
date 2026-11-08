package ci.volta.backend.repository;

import ci.volta.backend.model.Report;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReportRepository extends JpaRepository<Report, String> {
    List<Report> findByInspectionId(String inspectionId);
}
