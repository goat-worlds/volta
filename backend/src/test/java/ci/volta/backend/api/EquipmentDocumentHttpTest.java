package ci.volta.backend.api;

import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.UUID;

import static ci.volta.backend.support.AccountFlows.field;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dépôt réel des documents d'engin et d'annonce : contrôle du contenu, droits, lecture. */
@SpringBootTest
@TestPropertySource(properties = "app.document-upload-dir=target/test-uploads/documents")
class EquipmentDocumentHttpTest {

    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired AuthService authService;

    MockMvc mvc;
    String supplier;
    String client;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String s = UUID.randomUUID().toString().substring(0, 6);
        supplier = authService.login(account("doc-sup-" + s, "SUPPLIER").email, "secret123").token();
        client = authService.login(account("doc-cli-" + s, "CLIENT").email, "secret123").token();
    }

    private UserAccount account(String slug, String role) {
        UserAccount u = new UserAccount();
        u.id = "u-" + slug;
        u.name = slug;
        u.email = slug + "@volta.test";
        u.phone = "";
        u.role = role;
        u.passwordHash = authService.encodePassword("secret123");
        u.emailVerifiedAt = Instant.now();
        return users.save(u);
    }

    @Test
    @DisplayName("Un PDF déposé par un fournisseur est stocké et relisible par un compte connecté, pas par un anonyme")
    void depotEtLecture() throws Exception {
        MockMultipartFile pdf = new MockMultipartFile("file", "C:\\docs\\Certificat CE.pdf", "application/pdf",
                "%PDF-1.4 certificat".getBytes());
        String body = mvc.perform(multipart("/api/equipment/documents").file(pdf).header("X-Session-Token", supplier))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Certificat CE.pdf"))
                .andExpect(jsonPath("$.type").value("PDF"))
                .andReturn().getResponse().getContentAsString();
        String url = field(body, "url");
        assertThat(url).startsWith("/uploads/documents/").endsWith(".pdf");

        byte[] relu = mvc.perform(get(url).header("X-Session-Token", client))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(relu)).startsWith("%PDF");
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Un faux PDF, un format exotique ou un client sont refusés")
    void refus() throws Exception {
        MockMultipartFile fauxPdf = new MockMultipartFile("file", "facture.pdf", "application/pdf", "MZ\u0090\u0000".getBytes());
        mvc.perform(multipart("/api/equipment/documents").file(fauxPdf).header("X-Session-Token", supplier))
                .andExpect(status().isBadRequest());
        MockMultipartFile zip = new MockMultipartFile("file", "a.zip", "application/zip", "PK\u0003\u0004".getBytes());
        mvc.perform(multipart("/api/equipment/documents").file(zip).header("X-Session-Token", supplier))
                .andExpect(status().isBadRequest());
        MockMultipartFile pdf = new MockMultipartFile("file", "a.pdf", "application/pdf", "%PDF-1.4".getBytes());
        mvc.perform(multipart("/api/equipment/documents").file(pdf).header("X-Session-Token", client))
                .andExpect(status().isForbidden());
    }
}
