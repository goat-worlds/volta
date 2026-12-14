package ci.volta.backend.api;

import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.Notification;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.EquipmentRepository;
import ci.volta.backend.repository.NotificationRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Les défauts relevés par l'audit 1.0.10, chacun prouvé par un test qui
 * échouait sur 1.0.9-pieces.
 */
@SpringBootTest
@org.springframework.test.context.TestPropertySource(properties = {
        "volta.brevo.api-key=test-brevo-key",
        "volta.brevo.sender-email=contact@voltaci.test"
})
class Audit1010HttpTest {

    @Autowired ci.volta.backend.support.RecordingBrevoTransport brevo;

    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired EquipmentRepository equipments;
    @Autowired NotificationRepository notifications;
    @Autowired AuthService authService;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private UserAccount compte(String slug, String role) {
        String email = slug + "@audit.test";
        UserAccount user = users.findByEmailIgnoreCase(email).orElseGet(() -> {
            UserAccount u = new UserAccount();
            u.id = "u-" + slug;
            u.name = slug;
            u.email = email;
            u.role = role;
            u.company = slug;
            u.phone = "";
            u.city = "";
            u.passwordHash = authService.encodePassword("secret123");
            u.emailVerifiedAt = java.time.Instant.now();
            return users.save(u);
        });
        user.role = role;
        return users.save(user);
    }

    private String jeton(String slug, String role) {
        UserAccount u = compte(slug, role);
        return authService.login(u.email, "secret123").token();
    }

    // ------------------------------------------------------------------
    @Nested
    @DisplayName("Webhooks réservés à l'administration")
    class Webhooks {

        @Test
        @DisplayName("Un client ne liste, ne crée ni ne supprime de webhook")
        void clientRefuse() throws Exception {
            String client = jeton("wh-client", "CLIENT");
            mvc.perform(get("/api/webhooks").header("Authorization", "Bearer " + client))
               .andExpect(status().isForbidden());
            mvc.perform(post("/api/webhooks").header("Authorization", "Bearer " + client)
                       .contentType(MediaType.APPLICATION_JSON)
                       .content("{\"url\":\"https://attaquant.example/hook\",\"event\":\"*\"}"))
               .andExpect(status().isForbidden());
            mvc.perform(delete("/api/webhooks/wh-x").header("Authorization", "Bearer " + client))
               .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("Un fournisseur et un technicien sont refusés aussi")
        void autresRolesRefuses() throws Exception {
            for (String[] r : new String[][]{{"wh-sup", "SUPPLIER"}, {"wh-tech", "TECHNICAL"}}) {
                mvc.perform(get("/api/webhooks").header("Authorization", "Bearer " + jeton(r[0], r[1])))
                   .andExpect(status().isForbidden());
            }
        }

        @Test
        @DisplayName("Sans compte : 401 ; administrateur : accès")
        void anonymeEtAdmin() throws Exception {
            mvc.perform(get("/api/webhooks")).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/webhooks").header("Authorization", "Bearer " + jeton("wh-admin", "ADMIN")))
               .andExpect(status().isOk());
        }

        @Test
        @DisplayName("Une adresse qui n'est pas http(s) est refusée")
        void urlInvalide() throws Exception {
            mvc.perform(post("/api/webhooks").header("Authorization", "Bearer " + jeton("wh-admin2", "ADMIN"))
                       .contentType(MediaType.APPLICATION_JSON)
                       .content("{\"url\":\"file:///etc/passwd\",\"event\":\"*\"}"))
               .andExpect(status().isBadRequest());
        }
    }

    // ------------------------------------------------------------------
    @Nested
    @DisplayName("Notifications adressées à une personne")
    class Notifications {

        @Test
        @DisplayName("Un fournisseur ne lit pas la notification adressée à un confrère")
        void cloisonnement() throws Exception {
            UserAccount a = compte("notif-sup-a", "SUPPLIER");
            String tokenB = jeton("notif-sup-b", "SUPPLIER");
            String marqueur = "Réservation privée " + UUID.randomUUID();
            notifications.save(Notification.forUser("n-" + UUID.randomUUID().toString().substring(0, 8),
                    a.id, "SUPPLIER", marqueur, "2026-11-21"));

            String vuParB = mvc.perform(get("/api/notifications").header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(vuParB).doesNotContain(marqueur);

            String vuParA = mvc.perform(get("/api/notifications")
                            .header("Authorization", "Bearer " + jeton("notif-sup-a", "SUPPLIER")))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(vuParA).contains(marqueur);
        }

        @Test
        @DisplayName("Une demande de corrections ne prévient que le propriétaire de l'engin")
        void correctionsCiblees() throws Exception {
            UserAccount proprio = compte("notif-proprio", "SUPPLIER");
            compte("notif-confrere", "SUPPLIER");
            Equipment eq = new Equipment();
            eq.id = "eq-audit-" + UUID.randomUUID().toString().substring(0, 6);
            eq.name = "Niveleuse " + eq.id;
            eq.supplierId = proprio.id;
            eq.status = "SUBMITTED";
            eq.categoryId = "c-niveleuse";
            eq.pricePerDay = 100_000;
            eq.location = "Abidjan";
            equipments.save(eq);

            mvc.perform(post("/api/equipment/" + eq.id + "/request-correction")
                       .header("Authorization", "Bearer " + jeton("notif-admin", "ADMIN")))
               .andExpect(status().isOk());

            String confrere = mvc.perform(get("/api/notifications")
                            .header("Authorization", "Bearer " + jeton("notif-confrere", "SUPPLIER")))
                    .andReturn().getResponse().getContentAsString();
            assertThat(confrere).doesNotContain(eq.name);
            String proprietaire = mvc.perform(get("/api/notifications")
                            .header("Authorization", "Bearer " + jeton("notif-proprio", "SUPPLIER")))
                    .andReturn().getResponse().getContentAsString();
            assertThat(proprietaire).contains("Des corrections sont demandées pour " + eq.name);
        }

        @Test
        @DisplayName("Une inscription fournisseur prévient l'administration")
        void inscriptionFournisseurSignalee() throws Exception {
            String societe = "Engins Audit " + UUID.randomUUID().toString().substring(0, 6);
            String mail = UUID.randomUUID() + "@audit.test";
            // Depuis la vérification par e-mail, l'alerte part quand le code est saisi.
            ci.volta.backend.support.AccountFlows.registerAndVerify(mvc, brevo,
                    "{\"name\":\"Kouadio\",\"email\":\"" + mail + "\","
                            + "\"password\":\"secret123\",\"role\":\"SUPPLIER\",\"company\":\"" + societe + "\"}",
                    mail, ci.volta.backend.support.AccountFlows.randomIp());
            assertThat(notifications.findAll()).anyMatch(n ->
                    "ADMIN".equals(n.role) && n.message.contains("Nouvelle inscription fournisseur : " + societe));
        }
    }

    // ------------------------------------------------------------------
    @Nested
    @DisplayName("Validations et connexion")
    class Validations {

        @Test
        @DisplayName("Une adresse email mal formée est refusée à l'inscription")
        void emailInvalideInscription() throws Exception {
            mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                       .content("{\"name\":\"X\",\"email\":\"pas-une-adresse\",\"password\":\"secret123\","
                               + "\"role\":\"SUPPLIER\",\"company\":\"X SARL\"}"))
               .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("Une adresse email mal formée est refusée sur une demande publique")
        void emailInvalideDemande() throws Exception {
            mvc.perform(post("/api/public/requests").contentType(MediaType.APPLICATION_JSON)
                       .content("{\"kind\":\"RENTAL\",\"intent\":\"FLEET_NEED\",\"subject\":\"Test\","
                               + "\"contact\":{\"name\":\"A\",\"phone\":\"0700000000\",\"email\":\"jean\"}}"))
               .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("Après dix échecs, la connexion est freinée, même avec le bon mot de passe")
        void connexionFreinee() throws Exception {
            UserAccount u = compte("throttle-" + UUID.randomUUID().toString().substring(0, 6), "CLIENT");
            for (int i = 0; i < 10; i++) {
                mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                           .content("{\"email\":\"" + u.email + "\",\"password\":\"mauvais\"}"))
                   .andExpect(status().isUnauthorized());
            }
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                       .content("{\"email\":\"" + u.email + "\",\"password\":\"secret123\"}"))
               .andExpect(status().isTooManyRequests());
        }

        @Test
        @DisplayName("Un succès remet le compteur à zéro")
        void succesRemetAZero() throws Exception {
            UserAccount u = compte("throttle-ok-" + UUID.randomUUID().toString().substring(0, 6), "CLIENT");
            for (int i = 0; i < 9; i++) {
                mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                           .content("{\"email\":\"" + u.email + "\",\"password\":\"mauvais\"}"))
                   .andExpect(status().isUnauthorized());
            }
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                       .content("{\"email\":\"" + u.email + "\",\"password\":\"secret123\"}"))
               .andExpect(status().isOk());
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                       .content("{\"email\":\"" + u.email + "\",\"password\":\"mauvais\"}"))
               .andExpect(status().isUnauthorized());
        }
    }
}
