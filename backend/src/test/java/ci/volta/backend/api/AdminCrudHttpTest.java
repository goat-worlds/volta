package ci.volta.backend.api;

import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.EquipmentRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static ci.volta.backend.support.AccountFlows.field;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** CRUD de l'administration, corrections du fournisseur, mot de passe de chacun. */
@SpringBootTest
class AdminCrudHttpTest {

    private static final String PASS = "Zebre-Violet-2026";

    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired EquipmentRepository equipments;
    @Autowired AuthService auth;

    MockMvc mvc;
    UserAccount admin, supplier, other, tech, client;
    String adminT, supplierT, otherT, techT, clientT;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        admin = account("ADMIN");
        supplier = account("SUPPLIER");
        other = account("SUPPLIER");
        tech = account("TECHNICAL");
        client = account("CLIENT");
        adminT = login(admin.email, PASS);
        supplierT = login(supplier.email, PASS);
        otherT = login(other.email, PASS);
        techT = login(tech.email, PASS);
        clientT = login(client.email, PASS);
    }

    private UserAccount account(String role) {
        UserAccount u = new UserAccount();
        String x = UUID.randomUUID().toString().substring(0, 8);
        u.id = "u-crud-" + x;
        u.name = "Compte " + role;
        u.role = role;
        u.company = "Structure " + x;
        u.email = "q" + x + "@crud.test";
        u.phone = "";
        u.city = "Abidjan";
        u.emailVerifiedAt = java.time.Instant.now();
        u.passwordHash = auth.encodePassword(PASS);
        return users.save(u);
    }

    private ResultActions call(HttpMethod m, String path, String token, String json) throws Exception {
        var r = request(m, path).contentType(MediaType.APPLICATION_JSON);
        if (token != null) r = r.header("X-Session-Token", token);
        if (json != null) r = r.content(json);
        return mvc.perform(r);
    }

    private String login(String id, String password) throws Exception {
        return field(call(HttpMethod.POST, "/api/auth/login", null,
                "{\"email\":\"" + id + "\",\"password\":\"" + password + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "token");
    }

    private static String fiche(String name, long price) {
        return "{\"name\":\"" + name + "\",\"categoryId\":\"c-pelle\",\"brand\":\"CAT\",\"model\":\"320\",\"hours\":100,"
                + "\"location\":\"Abidjan\",\"pricePerDay\":" + price + "}";
    }

    private String engin(String token) throws Exception {
        return field(call(HttpMethod.POST, "/api/equipment", token, fiche("Pelle", 30000))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "id");
    }

    @Test
    @DisplayName("Le dossier d'un fournisseur arrive chez l'administration, qui le valide")
    void dossierFournisseur() throws Exception {
        supplier.contractAcceptedAt = java.time.Instant.now().toString();
        supplier.rccm = "CI-ABJ-2024-B-1";
        supplier.dfe = "1234567 A";
        users.save(supplier);
        String moi = "$[?(@.id=='" + supplier.id + "')]";
        call(HttpMethod.GET, "/api/admin/companies", adminT, null)
                .andExpect(status().isOk()).andExpect(jsonPath(moi).isNotEmpty())
                .andExpect(jsonPath("$[?(@.id=='" + tech.id + "')]").isEmpty());
        call(HttpMethod.GET, "/api/admin/companies", supplierT, null).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/admin/companies/" + supplier.id + "/validate", adminT, null)
                .andExpect(status().isOk());
        call(HttpMethod.GET, "/api/me/documents", supplierT, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.verifie").value(true));
    }

    @Test
    @DisplayName("Chaque profil change son mot de passe : actuel exigé, autres sessions fermées")
    void motDePasse() throws Exception {
        for (UserAccount u : new UserAccount[]{admin, supplier, tech, client}) {
            String t = login(u.email, PASS);
            String url = "/api/auth/password/change";
            call(HttpMethod.POST, url, t, "{\"currentPassword\":\"faux\",\"newPassword\":\"Autre-Chantier-77\"}")
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WRONG_PASSWORD"));
            call(HttpMethod.POST, url, t, "{\"currentPassword\":\"" + PASS + "\",\"newPassword\":\"court\"}")
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
            call(HttpMethod.POST, url, t, "{\"currentPassword\":\"" + PASS + "\",\"newPassword\":\"" + PASS + "\"}")
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SAME_PASSWORD"));
            String neuf = field(call(HttpMethod.POST, url, t,
                    "{\"currentPassword\":\"" + PASS + "\",\"newPassword\":\"Autre-Chantier-77\"}")
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "token");
            call(HttpMethod.GET, "/api/auth/me", t, null).andExpect(status().isUnauthorized());
            call(HttpMethod.GET, "/api/auth/me", neuf, null).andExpect(status().isOk());
            call(HttpMethod.POST, "/api/auth/login", null, "{\"email\":\"" + u.email + "\",\"password\":\"" + PASS + "\"}")
                    .andExpect(status().isUnauthorized());
            login(u.email, "Autre-Chantier-77");
        }
        call(HttpMethod.POST, "/api/auth/password/change", null, "{}").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Comptes : créer, connexion par téléphone, modifier, supprimer ; historique et soi-même protégés")
    void comptes() throws Exception {
        String tel = "07" + String.format("%08d", (long) (Math.random() * 100_000_000L));
        String mail = "z" + UUID.randomUUID().toString().substring(0, 8) + "@crud.test";
        String json = "{\"name\":\"Awa Kone\",\"email\":\"" + mail + "\",\"phone\":\"" + tel
                + "\",\"role\":\"TECHNICAL\",\"password\":\"%s\"}";
        call(HttpMethod.POST, "/api/users", adminT, json.formatted("123456")).andExpect(status().isBadRequest());
        String id = field(call(HttpMethod.POST, "/api/users", adminT, json.formatted(PASS))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "id");
        String t = login(tel, PASS);
        call(HttpMethod.PUT, "/api/users/" + client.id, adminT, "{\"phone\":\"" + tel + "\"}").andExpect(status().isConflict());

        call(HttpMethod.POST, "/api/admin/companies/" + id + "/revoke", adminT, "{\"motif\":\"essai\"}").andExpect(status().isOk());
        call(HttpMethod.GET, "/api/auth/me", t, null).andExpect(status().isUnauthorized());
        call(HttpMethod.POST, "/api/auth/login", null, "{\"email\":\"" + mail + "\",\"password\":\"" + PASS + "\"}")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));
        call(HttpMethod.POST, "/api/admin/companies/" + id + "/restore", adminT, null).andExpect(status().isOk());
        login(mail, PASS);

        call(HttpMethod.DELETE, "/api/users/" + id, clientT, null).andExpect(status().isForbidden());
        call(HttpMethod.DELETE, "/api/users/" + id, adminT, null).andExpect(status().isNoContent());
        assertThat(users.existsById(id)).isFalse();

        call(HttpMethod.DELETE, "/api/users/" + admin.id, adminT, null).andExpect(status().isConflict());
        call(HttpMethod.POST, "/api/admin/companies/" + admin.id + "/revoke", adminT, "{}").andExpect(status().isConflict());
        call(HttpMethod.PUT, "/api/users/" + admin.id, adminT, "{\"role\":\"CLIENT\"}").andExpect(status().isConflict());
        engin(supplierT);
        call(HttpMethod.DELETE, "/api/users/" + supplier.id, adminT, null).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Catégories : créer, renommer, supprimer ; doublon et catégorie utilisée refusés")
    void categories() throws Exception {
        String nom = "Élévateurs " + UUID.randomUUID().toString().substring(0, 6);
        call(HttpMethod.POST, "/api/admin/categories", supplierT, "{\"name\":\"" + nom + "\"}").andExpect(status().isForbidden());
        String id = field(call(HttpMethod.POST, "/api/admin/categories", adminT, "{\"name\":\"" + nom + "\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "id");
        call(HttpMethod.POST, "/api/admin/categories", adminT, "{\"name\":\"" + nom.toUpperCase() + "\"}").andExpect(status().isConflict());
        call(HttpMethod.PUT, "/api/admin/categories/" + id, adminT, "{\"name\":\"" + nom + " bis\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value(nom + " bis"));
        String e = field(call(HttpMethod.POST, "/api/equipment", supplierT, fiche("X", 1000).replace("c-pelle", id))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "id");
        call(HttpMethod.DELETE, "/api/admin/categories/" + id, adminT, null).andExpect(status().isConflict());
        call(HttpMethod.DELETE, "/api/equipment/" + e, adminT, null).andExpect(status().isNoContent());
        call(HttpMethod.DELETE, "/api/admin/categories/" + id, adminT, null).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("Engins : le fournisseur corrige le sien tant qu'il l'a en main, l'administration toujours")
    void engins() throws Exception {
        String id = engin(supplierT);
        call(HttpMethod.PUT, "/api/equipment/" + id, otherT, fiche("Vol", 1)).andExpect(status().isForbidden());
        call(HttpMethod.PUT, "/api/equipment/" + id, clientT, fiche("Vol", 1)).andExpect(status().isForbidden());
        call(HttpMethod.PUT, "/api/equipment/" + id, supplierT,
                fiche("Pelle B", 32000).replace("{", "{\"status\":\"PUBLISHED\",\"level\":\"GOLD\",\"supplierId\":\"x\","))
                .andExpect(status().isOk());
        Equipment e = equipments.findById(id).orElseThrow();
        assertThat(e.name).isEqualTo("Pelle B");
        assertThat(e.status).isEqualTo("DRAFT");
        assertThat(e.level).isNull();
        assertThat(e.supplierId).isEqualTo(supplier.id);

        e.status = "CORRECTIONS_REQUESTED";
        equipments.save(e);
        call(HttpMethod.PUT, "/api/equipment/" + id, supplierT, fiche("Pelle C", 32000)).andExpect(status().isOk());
        e = equipments.findById(id).orElseThrow();
        e.status = "PUBLISHED";
        equipments.save(e);
        call(HttpMethod.PUT, "/api/equipment/" + id, supplierT, fiche("Pelle D", 1)).andExpect(status().isConflict());
        call(HttpMethod.PUT, "/api/equipment/" + id, adminT, fiche("Pelle D", 33000)).andExpect(status().isOk());
        call(HttpMethod.DELETE, "/api/equipment/" + id, supplierT, null).andExpect(status().isConflict());
        call(HttpMethod.DELETE, "/api/equipment/" + id, adminT, null).andExpect(status().isConflict());

        String brouillon = engin(supplierT);
        call(HttpMethod.DELETE, "/api/equipment/" + brouillon, otherT, null).andExpect(status().isForbidden());
        call(HttpMethod.DELETE, "/api/equipment/" + brouillon, supplierT, null).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("Annonces et opportunités : modifier et supprimer")
    void annoncesEtOpportunites() throws Exception {
        String a = "{\"title\":\"%s\",\"categoryId\":\"c-pelle\",\"brand\":\"CAT\",\"model\":\"320\",\"location\":\"Abidjan\","
                + "\"condition\":\"OCCASION\",\"askingPrice\":1000000,\"description\":\"Essai\",\"photos\":[\"/x.png\"]}";
        String id = field(call(HttpMethod.POST, "/api/market/listings", adminT, a.formatted("Pelle A"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "id");
        call(HttpMethod.POST, "/api/market/listings/" + id + "/submit", adminT, null).andExpect(status().isOk());
        call(HttpMethod.PUT, "/api/market/listings/" + id, adminT, a.formatted("Pelle B"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Pelle B"));
        call(HttpMethod.DELETE, "/api/market/listings/" + id, otherT, null).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/market/listings/" + id + "/publish", adminT, null).andExpect(status().isOk());
        call(HttpMethod.DELETE, "/api/market/listings/" + id, adminT, null).andExpect(status().isConflict());
        call(HttpMethod.POST, "/api/market/listings/" + id + "/withdraw", adminT, null).andExpect(status().isOk());
        call(HttpMethod.DELETE, "/api/market/listings/" + id, adminT, null).andExpect(status().isNoContent());

        String o = field(call(HttpMethod.POST, "/api/opportunities", adminT,
                "{\"title\":\"Affaire\",\"prospectName\":\"Awa\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "id");
        call(HttpMethod.PUT, "/api/opportunities/" + o, adminT, "{\"title\":\"Affaire 2\",\"clientId\":\"" + client.id + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.clientId").value(client.id));
        call(HttpMethod.DELETE, "/api/opportunities/" + o, supplierT, null).andExpect(status().isForbidden());
        call(HttpMethod.DELETE, "/api/opportunities/" + o, adminT, null).andExpect(status().isNoContent());
    }
}
