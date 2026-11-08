package ci.volta.backend.web;

import ci.volta.backend.model.UserAccount;
import ci.volta.backend.security.CurrentUser;
import ci.volta.backend.service.AuditService;
import ci.volta.backend.service.CompanyContractService;
import ci.volta.backend.service.MailService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * La société qui exploite VOLTA, et l'envoi du contrat par e-mail.
 *
 * <h2>Les informations de Génie Select</h2>
 *
 * Dénomination, RCCM, NCC, dirigeant et téléphone viennent de l'environnement
 * du serveur, pas du code : ce sont des valeurs réelles, qui changent sans
 * nouvelle version, et le dépôt est public. Un champ non renseigné arrive vide
 * et n'est pas imprimé — on n'invente rien sur un document contractuel.
 *
 * <h2>Le contrat par e-mail</h2>
 *
 * Le PDF est construit dans le navigateur, à partir du même texte que l'écran
 * (contratPdf.ts) : c'est lui, le dernier contrat généré, qui part. Le serveur
 * vérifie qu'il s'agit bien d'un PDF de taille raisonnable et l'envoie à
 * l'adresse du compte, en copie au service contrats, depuis
 * volta@genieselect.com. Il ne l'envoie jamais à une adresse choisie par
 * l'appelant : la route ne doit pas servir de relais d'e-mails.
 */
@RestController
@RequestMapping("/api")
public class SocieteController {

    /** Un contrat d'une quinzaine de pages, logo compris, pèse moins de 200 Ko. */
    private static final long MAX_PDF_BYTES = 3L * 1024 * 1024;

    public record Societe(String denomination, String rccm, String ncc, String dirigeant,
                          String telephone, String emailContrats, String emailGeneral,
                          boolean emailActif) {
    }

    public record EnvoiContrat(String destinataire) {
    }

    private final Societe societe;
    private final MailService mail;
    private final CurrentUser currentUser;
    private final AuditService audit;

    public SocieteController(MailService mail, CurrentUser currentUser, AuditService audit,
                             @Value("${volta.societe.denomination:Génie Select}") String denomination,
                             @Value("${volta.societe.rccm:}") String rccm,
                             @Value("${volta.societe.ncc:}") String ncc,
                             @Value("${volta.societe.dirigeant:}") String dirigeant,
                             @Value("${volta.societe.telephone:}") String telephone) {
        this.mail = mail;
        this.currentUser = currentUser;
        this.audit = audit;
        this.societe = new Societe(denomination.trim(), rccm.trim(), ncc.trim(), dirigeant.trim(),
                telephone.trim(), mail.contractsAddress(), mail.generalAddress(), mail.isConfigured());
    }

    @GetMapping("/public/societe")
    public Societe societe() {
        return societe;
    }

    @PostMapping("/me/contract/email")
    public EnvoiContrat envoyerContrat(@RequestParam("file") MultipartFile file) throws IOException {
        UserAccount me = currentUser.require();
        if (!CompanyContractService.doitSigner(me)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Ce contrat lie les entreprises clientes et les fournisseurs.");
        }
        if (me.email == null || me.email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Ajoutez une adresse e-mail à votre compte pour recevoir le contrat.");
        }
        if (file == null || file.isEmpty() || file.getSize() > MAX_PDF_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le contrat PDF est absent ou trop lourd.");
        }
        byte[] pdf = file.getBytes();
        // La signature d'un PDF, et non le type annoncé, que l'appelant choisit.
        if (pdf.length < 5 || !Arrays.equals(Arrays.copyOf(pdf, 5), "%PDF-".getBytes(StandardCharsets.US_ASCII))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le fichier envoyé n'est pas un PDF.");
        }
        String societeNom = me.company == null || me.company.isBlank() ? me.name : me.company;
        String texte = "Bonjour,\n\n"
                + "Vous trouverez ci-joint le contrat-cadre VOLTA de " + societeNom
                + ", dans sa dernière version générée depuis votre espace.\n\n"
                + "Pour toute question sur ce contrat, répondez simplement à cet e-mail.\n\n"
                + "L'équipe VOLTA\n" + mail.contractsAddress() + "\n";
        mail.sendContract(me.email.trim(), "Votre contrat VOLTA — " + societeNom, texte,
                new MailService.Attachment("VOLTA-contrat-" + societeNom.replaceAll("[^A-Za-z0-9]+", "-") + ".pdf",
                        "application/pdf", pdf));
        audit.record("CONTRACT_EMAILED", "USER", me.id, me.company, "vers " + me.email.trim());
        return new EnvoiContrat(me.email.trim());
    }
}
