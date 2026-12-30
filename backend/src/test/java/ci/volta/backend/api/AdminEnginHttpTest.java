package ci.volta.backend.api;

import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.EquipmentRepository;
import ci.volta.backend.repository.SaleListingRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static ci.volta.backend.support.AccountFlows.field;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** L'administration crée elle-même un engin à louer ou à vendre, avec son niveau. */
@SpringBootTest
class AdminEnginHttpTest {

    private static final String PASS = "Zebre-Violet-2026";

    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired EquipmentRepository equipments;
    @Autowired SaleListingRepository listings;
    @Autowired AuthService auth;

    MockMvc mvc;
    UserAccount admin, supplier, client;
    String adminT, supplierT;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        admin = account("ADMIN");
        supplier = account("SUPPLIER");
        client = account("CLIENT");
        adminT = login(admin);
        supplierT = login(supplier);
    }

    private UserAccount account(String role) {
        UserAccount u = new UserAccount();
        String x = UUID.randomUUID().toString().substring(0, 8);
        u.id = "u-eng-" + x;
        u.name = "Compte " + role;
        u.role = role;
        u.company = "Structure " + x;
        u.email = "e" + x + "@engins.test";
        u.phone = "";
        u.city = "Abidjan";
        u.emailVerifiedAt = java.time.Instant.now();
        u.passwordHash = auth.encodePassword(PASS);
        return users.save(u);
    }

    private String login(UserAccount u) throws Exception {
        return field(envoi("/api/auth/login", null, "{\"email\":\"" + u.email + "\",\"password\":\"" + PASS + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "token");
    }

    private ResultActions envoi(String path, String token, String json) throws Exception {
        var r = post(path).contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(token == null ? r : r.header("X-Session-Token", token));
    }

    private static String corps(String proprietaire, String niveau, boolean louer, boolean vendre, long prixVente) {
        return "{\"fiche\":{\"name\":\"Grue VOLTA\",\"categoryId\":\"c-grue\",\"brand\":\"Liebherr\",\"model\":\"LTM\","
                + "\"hours\":10,\"location\":\"Abidjan\",\"pricePerDay\":40000,\"available\":true,"
                + "\"lastInspectionAt\":\"2026-01-01\"},"
                + "\"proprietaireId\":\"" + proprietaire + "\",\"niveau\":\"" + niveau + "\",\"aLouer\":" + louer
                + ",\"prixMinimum\":30000,\"aVendre\":" + vendre + ",\"prixVente\":" + prixVente + ",\"negociable\":true}";
    }

    @Test
    @DisplayName("Chaque niveau : l'engin de VOLTA est en ligne à la location et à la vente, sans fausse inspection")
    void lesDeux() throws Exception {
        for (String niveau : new String[]{"BASIC", "SILVER", "GOLD"}) {
            String r = envoi("/api/admin/engins", adminT, corps("", niveau, true, true, 90_000_000))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.engin.status").value("PUBLISHED"))
                    .andExpect(jsonPath("$.engin.level").value(niveau))
                    .andExpect(jsonPath("$.engin.supplierId").value(admin.id))
                    .andExpect(jsonPath("$.engin.lastInspectionAt").isEmpty())
                    .andExpect(jsonPath("$.annonce.status").value("PUBLISHED"))
                    .andReturn().getResponse().getContentAsString();
            String annonce = com.jayway.jsonpath.JsonPath.read(r, "$.annonce.id");
            String engin = com.jayway.jsonpath.JsonPath.read(r, "$.engin.id");
            mvc.perform(get("/api/market/listings/" + annonce)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.level").value(niveau)).andExpect(jsonPath("$.sellerId").doesNotExist());
            mvc.perform(get("/api/equipment")).andExpect(jsonPath("$[?(@.id=='" + engin + "')]").isNotEmpty());
        }
    }

    @Test
    @DisplayName("À vendre seulement : aucune fiche de location ; pour un fournisseur : l'engin est à lui")
    void venteEtFournisseur() throws Exception {
        long avant = equipments.count();
        envoi("/api/admin/engins", adminT, corps("", "GOLD", false, true, 5_000_000))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.engin").isEmpty());
        assertThat(equipments.count()).isEqualTo(avant);
        envoi("/api/admin/engins", adminT, corps(supplier.id, "SILVER", true, false, 0))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.engin.supplierId").value(supplier.id))
                .andExpect(jsonPath("$.annonce").isEmpty());
    }

    @Test
    @DisplayName("Refus : autre rôle, niveau inconnu, ni louer ni vendre, propriétaire client ; rien n'est créé à moitié")
    void refus() throws Exception {
        long engins = equipments.count();
        long annonces = listings.count();
        envoi("/api/admin/engins", supplierT, corps("", "GOLD", true, false, 0)).andExpect(status().isForbidden());
        envoi("/api/admin/engins", null, corps("", "GOLD", true, false, 0)).andExpect(status().isUnauthorized());
        envoi("/api/admin/engins", adminT, corps("", "PLATINE", true, false, 0)).andExpect(status().isBadRequest());
        envoi("/api/admin/engins", adminT, corps("", "GOLD", false, false, 0)).andExpect(status().isBadRequest());
        envoi("/api/admin/engins", adminT, corps(client.id, "GOLD", true, false, 0)).andExpect(status().isBadRequest());
        // La vente est refusée (prix nul) : l'engin à louer ne doit pas rester.
        envoi("/api/admin/engins", adminT, corps("", "GOLD", true, true, 0)).andExpect(status().isBadRequest());
        assertThat(equipments.count()).isEqualTo(engins);
        assertThat(listings.count()).isEqualTo(annonces);
    }

    @Test
    @DisplayName("Le niveau direct se corrige ; celui d'un engin de fournisseur garde le circuit d'inspection")
    void niveau() throws Exception {
        String id = com.jayway.jsonpath.JsonPath.read(envoi("/api/admin/engins", adminT, corps("", "BASIC", true, false, 0))
                .andReturn().getResponse().getContentAsString(), "$.engin.id");
        envoi("/api/admin/engins/" + id + "/niveau", adminT, "{\"level\":\"GOLD\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.level").value("GOLD"));
        String depose = field(envoi("/api/equipment", supplierT, "{\"name\":\"Pelle\",\"categoryId\":\"c-pelle\",\"hours\":1,"
                + "\"location\":\"Abidjan\",\"pricePerDay\":1000,\"adminQualified\":true}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "id");
        envoi("/api/admin/engins/" + depose + "/niveau", adminT, "{\"level\":\"GOLD\"}").andExpect(status().isConflict());
        envoi("/api/admin/engins/" + depose + "/niveau", supplierT, "{\"level\":\"GOLD\"}").andExpect(status().isForbidden());
    }
}
