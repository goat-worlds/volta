package ci.volta.backend.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Documents d'un engin ou d'une annonce : certificat CE, facture d'achat,
 * carte grise, rapport d'entretien.
 *
 * Le formulaire ne gardait qu'un libellé (« Certificat CE ») sans aucun
 * fichier derrière : l'administration voyait un document annoncé qu'elle ne
 * pouvait pas ouvrir. Le fichier est désormais déposé ici, sous un nom
 * généré ; l'écran garde son adresse dans {@code DocumentInfo.url}.
 *
 * Lecture réservée aux comptes connectés (SecurityConfig) : une facture n'a
 * pas à être publique, et l'adresse aléatoire ne suffit pas à elle seule.
 */
@RestController
@RequestMapping("/api/equipment/documents")
public class EquipmentDocumentController {

    /** Contenus acceptés, vérifiés sur le type déclaré et sur les premiers octets. */
    private static final List<String> ALLOWED_CONTENT_TYPES =
            List.of("application/pdf", "image/jpeg", "image/png");

    private static final long MAX_BYTES = 10L * 1024 * 1024;

    private final String uploadDir;

    public EquipmentDocumentController(@Value("${app.document-upload-dir:uploads/documents}") String uploadDir) {
        this.uploadDir = uploadDir;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPPLIER', 'ADMIN')")
    public ResponseEntity<?> upload(@RequestParam("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Le fichier est vide."));
        }
        if (file.getSize() > MAX_BYTES) {
            return ResponseEntity.badRequest().body(Map.of("message", "Le document dépasse 10 Mo."));
        }
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        byte[] bytes = file.getBytes();
        if (!ALLOWED_CONTENT_TYPES.contains(contentType) || !looksLike(contentType, bytes)) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Formats acceptés : PDF, JPEG ou PNG."));
        }

        Path dir = Paths.get(uploadDir);
        Files.createDirectories(dir);
        String filename = UUID.randomUUID() + switch (contentType) {
            case "application/pdf" -> ".pdf";
            case "image/png" -> ".png";
            default -> ".jpg";
        };
        Files.write(dir.resolve(filename), bytes);

        String name = cleanName(file.getOriginalFilename());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "url", "/uploads/documents/" + filename,
                "name", name,
                "type", contentType.equals("application/pdf") ? "PDF" : "IMAGE"));
    }

    /** Le contenu correspond-il au type annoncé ? Un exécutable renommé en .pdf ne passe pas. */
    static boolean looksLike(String contentType, byte[] b) {
        if (b.length < 4) return false;
        return switch (contentType) {
            case "application/pdf" -> b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F';
            case "image/png" -> (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
            case "image/jpeg" -> (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8;
            default -> false;
        };
    }

    /** Nom d'origine sans chemin ni caractère de contrôle, pour l'affichage seulement. */
    static String cleanName(String original) {
        if (original == null || original.isBlank()) return "Document";
        String base = original.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "").trim();
        if (base.isEmpty()) return "Document";
        return base.length() > 120 ? base.substring(0, 120) : base;
    }
}
