package ci.volta.backend.api;

import ci.volta.backend.model.ChecklistItem;
import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.Inspection;
import ci.volta.backend.model.Report;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.EquipmentRepository;
import ci.volta.backend.repository.InspectionRepository;
import ci.volta.backend.repository.ReportRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Les travaux demandés le 8 novembre 2026 (docs/TRAVAUX-DEMANDES.md), vérifiés
 * à travers la pile HTTP : formulaire fournisseur, rapport modifiable jusqu'à
 * la décision, masquage des fournisseurs, « À louer », société et e-mails.
 */
@SpringBootTest
class TravauxDemandesHttpTest {

    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired EquipmentRepository equipments;
    @Autowired InspectionRepository inspections;
    @Autowired ReportRepository reports;
    @Autowired AuthService authService;

    MockMvc mvc;
    String supplier;
    String technical;
    String client;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        supplier = tokenFor("td-supplier", "SUPPLIER", "Société Secrète SARL");
        technical = tokenFor("td-tech", "TECHNICAL", "Équipe technique");
        client = tokenFor("td-client", "CLIENT", "Client SA");
    }

    private String tokenFor(String slug, String role, String company) {
        String email = slug + "@volta.test";
        UserAccount user = users.findByEmailIgnoreCase(email).orElseGet(() -> {
            UserAccount u = new UserAccount();
            u.id = "u-" + slug;
            u.name = slug;
            u.email = email;
            u.role = role;
            u.company = company;
            u.phone = "";
            u.city = "";
            u.passwordHash = authService.encodePassword("secret123");
            u.emailVerifiedAt = java.time.Instant.now();
            return users.save(u);
        });
        user.role = role;
        users.save(user);
        return authService.login(email, "secret123").token();
    }

    // ── 1. Formulaire fournisseur ────────────────────────────────────

    @Test
    @DisplayName("Un engin sans compteur est refusé par le serveur, avec le champ nommé")
    void compteurObligatoire() throws Exception {
        mvc.perform(post("/api/equipment").header("X-Session-Token", supplier)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Pelle\",\"categoryId\":\"c-pelle\",\"pricePerDay\":25000,\"location\":\"Abidjan\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("compteur")));
    }

    @Test
    @DisplayName("Un prix à zéro et une localisation vide sont refusés")
    void prixEtLieuObligatoires() throws Exception {
        mvc.perform(post("/api/equipment").header("X-Session-Token", supplier)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Pelle\",\"categoryId\":\"c-pelle\",\"hours\":10,\"pricePerDay\":0,\"location\":\"Abidjan\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("prix")));
        mvc.perform(post("/api/equipment").header("X-Session-Token", supplier)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Pelle\",\"categoryId\":\"c-pelle\",\"hours\":10,\"pricePerDay\":25000,\"location\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("localisation")));
    }

    @Test
    @DisplayName("Une fiche complète entre, sans année inventée ; sa soumission exige le prix minimum")
    void soumissionExigeLePrixMinimum() throws Exception {
        String body = mvc.perform(post("/api/equipment").header("X-Session-Token", supplier)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Pelle\",\"categoryId\":\"c-pelle\",\"hours\":0,\"pricePerDay\":25000,\"location\":\"Abidjan\",\"forRent\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.year").doesNotExist())
                .andExpect(jsonPath("$.forRent").value(true))
                .andReturn().getResponse().getContentAsString();
        String id = body.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        mvc.perform(post("/api/equipment/" + id + "/submit").header("X-Session-Token", supplier))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("prix minimum")));

        mvc.perform(post("/api/equipment/" + id + "/price-floor").header("X-Session-Token", supplier)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":20000}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/equipment/" + id + "/submit").header("X-Session-Token", supplier))
                .andExpect(status().isOk());
    }

    // ── 7. À louer ───────────────────────────────────────────────────

    @Test
    @DisplayName("« À louer » se bascule par le propriétaire, et par lui seul")
    void aLouer() throws Exception {
        Equipment eq = engin("eq-td-louer", users.findByEmailIgnoreCase("td-supplier@volta.test").orElseThrow().id, "DRAFT");
        mvc.perform(post("/api/equipment/" + eq.id + "/for-rent").header("X-Session-Token", supplier)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"forRent\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.forRent").value(false));
        mvc.perform(post("/api/equipment/" + eq.id + "/for-rent").header("X-Session-Token", client)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"forRent\":true}"))
                .andExpect(status().isForbidden());
    }

    // ── 2. Rapport modifiable jusqu'à la décision ────────────────────

    @Test
    @DisplayName("Le rapport transmis se complète tant que l'admin n'a pas décidé, puis se fige")
    void rapportModifiableJusquALaDecision() throws Exception {
        String techId = users.findByEmailIgnoreCase("td-tech@volta.test").orElseThrow().id;
        Equipment eq = engin("eq-td-rapport", "u-td-supplier", "PENDING_ADMIN_REVIEW");
        Inspection insp = new Inspection();
        insp.id = "insp-td";
        insp.reference = "VER-26-9001";
        insp.equipmentId = eq.id;
        insp.technicalTeamId = techId;
        insp.status = "DONE";
        insp.checklist = List.of(new ChecklistItem("Moteur", "Démarrage", "CONFORME", null));
        inspections.save(insp);
        Report r = new Report();
        r.id = "rep-td";
        r.inspectionId = insp.id;
        r.equipmentId = eq.id;
        r.submittedAt = "2026-11-08";
        r.summary = "Premier jet";
        r.checklist = insp.checklist;
        reports.save(r);

        String corps = "{\"summary\":\"Complété\",\"checklist\":[{\"section\":\"Moteur\",\"label\":\"Démarrage\",\"result\":\"A_SURVEILLER\",\"observation\":\"fumée\"}]}";
        mvc.perform(put("/api/inspections/" + insp.id + "/report").header("X-Session-Token", technical)
                        .contentType(MediaType.APPLICATION_JSON).content(corps))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary").value("Complété"))
                .andExpect(jsonPath("$.updatedAt").exists());
        mvc.perform(put("/api/inspections/" + insp.id + "/findings").header("X-Session-Token", technical)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"anomalies\":[\"Fuite\"]}"))
                .andExpect(status().isOk());

        // L'administration tranche : le rapport se fige, côté serveur.
        eq.status = "REFERENCED";
        equipments.save(eq);
        mvc.perform(put("/api/inspections/" + insp.id + "/report").header("X-Session-Token", technical)
                        .contentType(MediaType.APPLICATION_JSON).content(corps))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/inspections/" + insp.id + "/findings").header("X-Session-Token", technical)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"anomalies\":[]}"))
                .andExpect(status().isConflict());
    }

    // ── 4. Masquage des fournisseurs ─────────────────────────────────

    @Test
    @DisplayName("Ni le client ni l'équipe technique ne reçoivent le nom d'un fournisseur")
    void fournisseurMasque() throws Exception {
        for (String token : List.of(client, technical)) {
            String json = mvc.perform(get("/api/users").header("X-Session-Token", token))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            org.assertj.core.api.Assertions.assertThat(json).doesNotContain("Société Secrète SARL");
        }
    }

    // ── 5 et 6. Société et e-mails ───────────────────────────────────

    @Test
    @DisplayName("La société est publique, sans valeur inventée ; les adresses sont celles de Génie Select")
    void societe() throws Exception {
        mvc.perform(get("/api/public/societe"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.denomination").value("Génie Select"))
                .andExpect(jsonPath("$.rccm").value(""))
                .andExpect(jsonPath("$.emailContrats").value("volta@genieselect.com"))
                .andExpect(jsonPath("$.emailGeneral").value("info@genieselect.com"))
                .andExpect(jsonPath("$.emailActif").value(false));
    }

    @Test
    @DisplayName("Sans serveur SMTP, l'envoi du contrat est refusé en le disant, sans 5xx")
    void contratParEmailSansSmtp() throws Exception {
        MockMultipartFile pdf = new MockMultipartFile("file", "contrat.pdf", "application/pdf", "%PDF-1.4 test".getBytes());
        mvc.perform(multipart("/api/me/contract/email").file(pdf).header("X-Session-Token", supplier))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("pas encore configuré")));

        MockMultipartFile pasPdf = new MockMultipartFile("file", "x.pdf", "application/pdf", "<html>".getBytes());
        mvc.perform(multipart("/api/me/contract/email").file(pasPdf).header("X-Session-Token", supplier))
                .andExpect(status().isBadRequest());

        mvc.perform(multipart("/api/me/contract/email").file(pdf).header("X-Session-Token", technical))
                .andExpect(status().isForbidden());
    }

    private Equipment engin(String id, String supplierId, String statut) {
        Equipment eq = new Equipment();
        eq.id = id;
        eq.name = "Engin " + id;
        eq.supplierId = supplierId;
        eq.status = statut;
        eq.categoryId = "c-pelle";
        eq.hours = 100;
        eq.pricePerDay = 100_000;
        eq.location = "Abidjan";
        return equipments.save(eq);
    }
}
