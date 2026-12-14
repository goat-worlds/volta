package ci.volta.backend.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;

/**
 * Les e-mails que VOLTA envoie.
 *
 * <h2>Deux adresses</h2>
 *
 * Les contrats partent de {@code volta@genieselect.com} : c'est l'adresse qui
 * apparaît dans les échanges contractuels, et celle à laquelle le cocontractant
 * répondra. Le reste part de {@code info@genieselect.com}, l'adresse générale.
 * Les deux se changent par l'environnement, sans recompiler.
 *
 * <h2>Aucun identifiant dans le code</h2>
 *
 * Le dépôt est public. Le serveur SMTP, l'utilisateur et le mot de passe
 * viennent du {@code .env} du serveur, ignoré par git. Sans {@code SMTP_HOST},
 * l'envoi est désactivé : la demande est refusée avec un message qui le dit,
 * plutôt que de laisser croire qu'un contrat est parti.
 *
 * <h2>Pourquoi pas l'autoconfiguration de Spring</h2>
 *
 * Elle s'active dès que la propriété d'hôte existe, même vide, et produirait
 * alors un expéditeur qui échoue au premier envoi. Construire l'expéditeur ici
 * rend la règle lisible : pas d'hôte, pas d'envoi.
 */
@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    /** Une pièce jointe : son nom, son type et son contenu. */
    public record Attachment(String filename, String contentType, byte[] content) {
    }

    private final JavaMailSenderImpl sender;
    private final String contracts;
    private final String general;
    private final String alertes;
    /**
     * Brevo est le transport de tous les e-mails ({@code VOLTA_MAIL_TRANSPORT=brevo},
     * par défaut). Le SMTP reste en place, utilisable avec
     * {@code VOLTA_MAIL_TRANSPORT=smtp}.
     */
    private final boolean viaBrevo;
    private final ci.volta.backend.messaging.BrevoService brevo;
    private final ci.volta.backend.messaging.AdminRecipients admins;
    private final java.util.concurrent.ExecutorService alertExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    public MailService(@Value("${volta.mail.host:}") String host,
                       @Value("${volta.mail.port:587}") int port,
                       @Value("${volta.mail.username:}") String username,
                       @Value("${volta.mail.password:}") String password,
                       @Value("${volta.mail.starttls:true}") boolean starttls,
                       @Value("${volta.mail.ssl:false}") boolean ssl,
                       @Value("${volta.mail.contrats:volta@genieselect.com}") String contracts,
                       @Value("${volta.mail.general:info@genieselect.com}") String general,
                       @Value("${volta.mail.alertes:}") String alertes,
                       @Value("${volta.mail.transport:brevo}") String transport,
                       ci.volta.backend.messaging.BrevoService brevo,
                       ci.volta.backend.messaging.AdminRecipients admins) {
        this.brevo = brevo;
        this.admins = admins;
        this.viaBrevo = !"smtp".equalsIgnoreCase(transport == null ? "" : transport.trim());
        log.info("Transport des e-mails : {}", viaBrevo ? "Brevo (API)" : "SMTP");
        this.contracts = contracts;
        this.general = general;
        this.alertes = alertes == null || alertes.isBlank() ? general : alertes.trim();
        if (host == null || host.isBlank()) {
            this.sender = null;
            log.info("Envoi d'e-mails désactivé : SMTP_HOST n'est pas défini");
            return;
        }
        JavaMailSenderImpl s = new JavaMailSenderImpl();
        s.setHost(host.trim());
        s.setPort(port);
        if (username != null && !username.isBlank()) {
            s.setUsername(username.trim());
            s.setPassword(password);
        }
        s.setDefaultEncoding(StandardCharsets.UTF_8.name());
        Properties props = s.getJavaMailProperties();
        props.put("mail.smtp.auth", String.valueOf(username != null && !username.isBlank()));
        props.put("mail.smtp.starttls.enable", String.valueOf(starttls));
        props.put("mail.smtp.ssl.enable", String.valueOf(ssl));
        props.put("mail.smtp.connectiontimeout", "10000");
        props.put("mail.smtp.timeout", "20000");
        props.put("mail.smtp.writetimeout", "20000");
        this.sender = s;
    }

    public boolean isConfigured() {
        return viaBrevo ? brevo.emailEnabled() : sender != null;
    }

    /** L'adresse d'où partent les contrats. */
    public String contractsAddress() {
        return contracts;
    }

    /** L'adresse générale de la société. */
    public String generalAddress() {
        return general;
    }

    /** Un e-mail du service contrats, copie à ce même service pour archive. */
    public void sendContract(String to, String subject, String text, Attachment attachment) {
        if (viaBrevo) {
            if (!brevo.emailEnabled()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "L'envoi d'e-mails n'est pas encore configuré sur VOLTA. "
                        + "Téléchargez le PDF, ou écrivez à " + contracts + ".");
            }
            List<ci.volta.backend.messaging.BrevoService.Attachment> files = attachment == null ? List.of()
                    : List.of(new ci.volta.backend.messaging.BrevoService.Attachment(attachment.filename(), attachment.content()));
            String html = ci.volta.backend.messaging.EmailLayout.Content.titled("Votre contrat VOLTA")
                    .row("Document", attachment == null ? null : attachment.filename())
                    .paragraph("Le contrat est joint à cet e-mail.")
                    .button("Ouvrir mon espace", ci.volta.backend.messaging.EmailLayout.SITE + "/connexion")
                    .html();
            String sujet = subject.startsWith("VOLTA |") ? subject : "VOLTA | " + subject;
            brevo.send(new ci.volta.backend.messaging.BrevoService.Email("contract.framework",
                    List.of(ci.volta.backend.messaging.BrevoService.Recipient.of(to)), sujet, html, text, files));
            // Copie à l'équipe, séparée : le client ne voit pas les adresses internes.
            brevo.send(new ci.volta.backend.messaging.BrevoService.Email("contract.framework.admin",
                    admins.recipients(), sujet + " (copie)", html, text, files));
            return;
        }
        send(contracts, List.of(to), List.of(contracts), subject, text, attachment);
    }

    /**
     * Prévient l'équipe VOLTA d'un événement à traiter (nouvelle demande,
     * nouvelle inscription professionnelle).
     *
     * Jamais bloquant : l'envoi part dans un fil à part et un échec n'est
     * que journalisé — le dépôt d'un visiteur ne doit pas échouer parce que
     * le serveur de messagerie est lent ou refuse. Sans SMTP, rien n'est
     * tenté. Un seul destinataire : l'adresse interne de l'équipe
     * (VOLTA_MAIL_ALERTES, à défaut l'adresse générale), jamais un client.
     */
    public void alertTeam(String subject, String text) {
        if (viaBrevo) {
            // Brevo envoie après le commit et n'échoue jamais vers l'appelant.
            ci.volta.backend.messaging.EmailLayout.Content c =
                    ci.volta.backend.messaging.EmailLayout.Content.titled(subject)
                            .paragraph(text)
                            .button("Ouvrir la console", ci.volta.backend.messaging.EmailLayout.SITE + "/admin");
            brevo.send(new ci.volta.backend.messaging.BrevoService.Email("team.alert", admins.recipients(),
                    "VOLTA | " + subject, c.html(), c.text(), List.of()));
            return;
        }
        if (sender == null || alertes == null || alertes.isBlank()) {
            return;
        }
        alertExecutor.submit(() -> {
            try {
                send(general, List.of(alertes), List.of(), "[VOLTA] " + subject, text, null);
            } catch (RuntimeException e) {
                log.warn("Alerte e-mail non envoyée ({}) : {}", subject, e.getMessage());
            }
        });
    }

    /** Un e-mail depuis l'adresse générale. */
    public void sendGeneral(String to, String subject, String text) {
        send(general, List.of(to), List.of(), subject, text, null);
    }

    private void send(String from, List<String> to, List<String> cc, String subject, String text,
                      Attachment attachment) {
        if (sender == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "L'envoi d'e-mails n'est pas encore configuré sur VOLTA. "
                    + "Téléchargez le PDF, ou écrivez à " + contracts + ".");
        }
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, attachment != null, StandardCharsets.UTF_8.name());
            helper.setFrom(from, "VOLTA");
            helper.setReplyTo(from);
            helper.setTo(to.toArray(String[]::new));
            if (!cc.isEmpty()) {
                helper.setCc(cc.toArray(String[]::new));
            }
            helper.setSubject(subject);
            helper.setText(text, false);
            if (attachment != null) {
                helper.addAttachment(attachment.filename(), new ByteArrayResource(attachment.content()),
                        attachment.contentType());
            }
            sender.send(message);
        } catch (MessagingException | MailException | java.io.UnsupportedEncodingException e) {
            log.warn("Échec de l'envoi d'un e-mail à {} : {}", to, e.getMessage());
            // Pas 502 : l'écran y lirait un serveur VOLTA injoignable, alors que
            // c'est le serveur de messagerie qui a refusé.
            throw new ResponseStatusException(HttpStatus.FAILED_DEPENDENCY,
                    "L'e-mail n'a pas pu être envoyé. Réessayez dans quelques minutes.");
        }
    }
}
