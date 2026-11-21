package ci.volta.backend.config;

import ci.volta.backend.repository.EquipmentRepository;
import ci.volta.backend.repository.EquipmentReviewRepository;
import ci.volta.backend.repository.SaleListingRepository;
import ci.volta.backend.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La configuration de production (VOLTA_SEED_DEMO=false, rien d'autre) ne
 * crée AUCUNE donnée inventée : ni engin, ni annonce, ni avis, ni compte de
 * vitrine, ni administrateur sans configuration.
 *
 * Base H2 distincte : ce contexte ne doit pas partager le schéma des autres
 * tests, qui eux amorcent le catalogue.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:volta-sans-vitrine;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "volta.seed.demo=false",
        "volta.seed.catalog=false"
})
class CatalogSeederDisabledTest {

    @Autowired UserRepository users;
    @Autowired EquipmentRepository equipment;
    @Autowired SaleListingRepository listings;
    @Autowired EquipmentReviewRepository reviews;

    @Test
    @DisplayName("Production : aucun engin, annonce, avis ni compte fictif")
    void rienDInvente() {
        assertThat(equipment.count()).isZero();
        assertThat(listings.count()).isZero();
        assertThat(reviews.count()).isZero();
        assertThat(users.existsById("u-sup-1")).isFalse();
        assertThat(users.existsById("u-cli-v1")).isFalse();
    }

    @Test
    @DisplayName("Production : aucun administrateur n'est créé sans VOLTA_ADMIN_*")
    void aucunAdminInvente() {
        assertThat(users.findAll()).noneMatch(u -> "ADMIN".equalsIgnoreCase(u.role));
    }
}
