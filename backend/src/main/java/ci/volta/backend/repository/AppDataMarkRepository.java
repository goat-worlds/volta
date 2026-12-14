package ci.volta.backend.repository;

import ci.volta.backend.model.AppDataMark;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppDataMarkRepository extends JpaRepository<AppDataMark, String> {
}
