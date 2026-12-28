package ci.volta.backend.api;

import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.PublicRequestRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Chaque service de l'accueil va du dépôt à la clôture par VOLTA, par les
 * mêmes appels que les écrans, sans qu'aucune pièce signée ne soit versée.
 */
@SpringBootTest
class ClotureParServiceHttpTest {

    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired PublicRequestRepository requests;
    @Autowired AuthService authService;
    @Autowired ci.volta.backend.repository.RentalRequestRepository rentals;

    MockMvc mvc;
    String admin;
    String client;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        admin = tokenFor("cps-admin", "ADMIN", "0700000771");
        client = tokenFor("cps-client", "CLIENT", "0700000772");
    }

    private String tokenFor(String slug, String role, String phone) {
        String email = slug + "@volta.test";
        users.findByEmailIgnoreCase(email).orElseGet(() -> {
            UserAccount u = new UserAccount();
            u.id = "u-" + slug;
            u.name = slug;
            u.email = email;
            u.role = role;
            u.company = "Entreprise ABC";
            u.phone = phone;
            u.city = "Abidjan";
            u.passwordHash = authService.encodePassword("secret123");
            u.emailVerifiedAt = java.time.Instant.now();
            return users.save(u);
        });
        return authService.login(email, "secret123").token();
    }

    private void agir(String chemin, String jeton, String corps, String attendu) throws Exception {
        mvc.perform(post(chemin).header("X-Session-Token", jeton)
                        .contentType(MediaType.APPLICATION_JSON).content(corps))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(attendu));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "FLEET_NEED,RENTAL,Bon de livraison",
            "BUILD_BASE_LIFE,CONSTRUCTION,Procès-verbal",
            "RENT_EQUIPMENT,RENTAL,Bon de livraison",
            "OFFER_EQUIPMENT,EQUIPMENT_OFFER,",
            "BUY_PARTS,PURCHASE,Bon de livraison",
            "MAINTAIN_EQUIPMENT,TECHNICIAN,Compte rendu",
            "FIND_TECHNICIAN,TECHNICIAN,Compte rendu",
            "TRAIN_TEAM,SUPPORT,Feuille de présence",
    })
    void duDepotALaCloture(String intent, String kind, String pieceManquante) throws Exception {
        // Depuis le dossier de la demande : la réservation suit.
        String id = commander(intent, kind);
        String resa = requests.findById(id).orElseThrow().rentalRequestId;
        agir("/api/requests/" + id + "/start", admin, "{}", "MISSION");
        assertThat(rentals.findById(resa).orElseThrow().status).isEqualTo("IN_PROGRESS");
        agir("/api/requests/" + id + "/complete", admin, "{}", "DONE");
        verifierClos(id, pieceManquante);

        // Depuis l'écran des réservations : la demande suit.
        id = commander(intent, kind);
        resa = requests.findById(id).orElseThrow().rentalRequestId;
        agir("/api/rental-requests/" + resa + "/start", admin, "{}", "IN_PROGRESS");
        assertThat(requests.findById(id).orElseThrow().status).isEqualTo("MISSION");
        agir("/api/rental-requests/" + resa + "/complete", admin, "{}", "COMPLETED");
        verifierClos(id, pieceManquante);
    }

    @org.junit.jupiter.api.Test
    void annulerLaDemandeOuSaReservationFermeLesDeux() throws Exception {
        // Depuis la demande, prestation déjà en cours.
        String id = commander("RENT_EQUIPMENT", "RENTAL");
        String resa = requests.findById(id).orElseThrow().rentalRequestId;
        agir("/api/requests/" + id + "/start", admin, "{}", "MISSION");
        agir("/api/admin/requests/" + id + "/close", admin, "{\"note\":\"Chantier reporté\"}", "CLOSED");
        assertThat(rentals.findById(resa).orElseThrow().status).isEqualTo("CANCELLED");

        // Depuis la réservation : la demande ne peut plus être démarrée.
        id = commander("RENT_EQUIPMENT", "RENTAL");
        resa = requests.findById(id).orElseThrow().rentalRequestId;
        agir("/api/rental-requests/" + resa + "/cancel", admin, "{\"note\":\"Chantier reporté\"}", "CANCELLED");
        assertThat(requests.findById(id).orElseThrow().status).isEqualTo("CLOSED");
        mvc.perform(post("/api/requests/" + id + "/start").header("X-Session-Token", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().is4xxClientError());
    }

    @org.junit.jupiter.api.Test
    void leFournisseurVoitLeBesoinPasLeClientEtVoltaPeutReprendre() throws Exception {
        String fournisseur = tokenFor("cps-supplier", "SUPPLIER", "0700000773");
        String out = mvc.perform(post("/api/public/requests").header("X-Session-Token", client)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"kind":"RENTAL","intent":"FLEET_NEED","subject":"Flotte","location":"Abidjan",
                                 "contact":{"name":"Awa Secret","phone":"0700000772","email":"cps-client@volta.test","city":"Abidjan"},
                                 "payload":{"contactName":"Awa Secret","contactPhone":"0700000772","engins":"2 Pelle hydraulique"},"attachments":[]}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var m = java.util.regex.Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(out);
        assertThat(m.find()).isTrue();
        String id = m.group(1);
        agir("/api/admin/requests/" + id + "/transmit", admin, "{\"supplierId\":\"u-cps-supplier\"}", "SEARCHING");

        String vue = mvc.perform(get("/api/supplier/requests").header("X-Session-Token", fournisseur))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(vue).contains("2 Pelle hydraulique").doesNotContain("Awa Secret", "0700000772");

        agir("/api/requests/" + id + "/propose", admin, "{\"amount\":100000}", "QUOTE_SENT");
        assertThat(requests.findById(id).orElseThrow().supplierId).isNull();
    }

    /** Dépôt, prix, accord et commande, par les appels des écrans. */
    private String commander(String intent, String kind) throws Exception {
        String out = mvc.perform(post("/api/public/requests").header("X-Session-Token", client)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"kind":"%s","intent":"%s","subject":"Essai %s","location":"Abidjan",
                                 "contact":{"name":"ABC","phone":"0700000772","email":"cps-client@volta.test","city":"Abidjan"},
                                 "payload":{"startDate":"2027-03-01","duration":"2 mois"},"attachments":[]}
                                """.formatted(kind, intent, intent)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var m = java.util.regex.Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(out);
        assertThat(m.find()).isTrue();
        String id = m.group(1);

        // Quatre gestes en tout : proposer, accepter, démarrer, clôturer.
        agir("/api/requests/" + id + "/propose", admin,
                "{\"amount\":250000,\"detail\":\"2 × poste : 250 000 FCFA\"}", "QUOTE_SENT");
        mvc.perform(get("/api/requests/mine").header("X-Session-Token", client))
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].offerDetail").value("2 × poste : 250 000 FCFA"));
        agir("/api/requests/" + id + "/response", client, "{\"accepted\":true}", "VALIDATED");
        var commandee = requests.findById(id).orElseThrow();
        assertThat(commandee.orderedAt).isNotNull();
        var resa = rentals.findById(commandee.rentalRequestId).orElseThrow();
        assertThat(resa.startDate).isEqualTo("2027-03-01");
        assertThat(resa.endDate).isEqualTo("2027-04-29");
        // Pas de seconde commande possible.
        mvc.perform(post("/api/requests/" + id + "/order").header("X-Session-Token", client))
                .andExpect(status().isConflict());
        return id;
    }

    private void verifierClos(String id, String pieceManquante) throws Exception {
        var demande = requests.findById(id).orElseThrow();
        assertThat(demande.status).isEqualTo("DONE");
        assertThat(rentals.findById(demande.rentalRequestId).orElseThrow().status).isEqualTo("COMPLETED");
        String notes = demande.notes;
        if (pieceManquante == null) {
            assertThat(notes).contains("Prestation terminée").doesNotContain("sans pièce");
        } else {
            assertThat(notes).contains("sans pièce", pieceManquante);
        }
        mvc.perform(get("/api/requests/mine").header("X-Session-Token", client))
                .andExpect(jsonPath("$[?(@.id=='" + id + "')].status").value("DONE"));
    }
}
