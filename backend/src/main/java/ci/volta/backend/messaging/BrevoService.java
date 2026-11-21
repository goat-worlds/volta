package ci.volta.backend.messaging;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * E-mails et SMS transactionnels de VOLTA par l'API Brevo.
 *
 * <ul>
 *   <li><b>Clé propre à VOLTA</b> ({@code BREVO_API_KEY} du {@code .env} de
 *       /opt/volta), jamais celle d'une autre plateforme.</li>
 *   <li><b>Mode test</b> : sans clé (ou sans expéditeur), rien ne part ; le
 *       journal le dit, avec le destinataire masqué.</li>
 *   <li><b>Après le commit</b>, sur un fil à part et une file bornée : une
 *       transaction annulée n'envoie rien, une panne Brevo ne bloque personne.</li>
 *   <li><b>Journaux sans donnée personnelle</b> : modèle, destinataire masqué,
 *       code HTTP. Jamais la clé, le contenu ni un code de vérification.</li>
 * </ul>
 */
@Service
public class BrevoService {

    private static final Logger log = LoggerFactory.getLogger(BrevoService.class);

    private final BrevoTransport transport;
    private final ObjectMapper json = new ObjectMapper();
    private final String apiKey;
    private final String baseUrl;
    private final String senderEmail;
    private final String senderName;
    private final String smsSender;
    private final boolean async;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1000), r -> {
                Thread t = new Thread(r, "volta-brevo");
                t.setDaemon(true);
                return t;
            }, new ThreadPoolExecutor.DiscardPolicy());

    public BrevoService(BrevoTransport transport,
                        @Value("${volta.brevo.api-key:}") String apiKey,
                        @Value("${volta.brevo.base-url:https://api.brevo.com/v3}") String baseUrl,
                        @Value("${volta.brevo.sender-email:}") String senderEmail,
                        @Value("${volta.brevo.sender-name:VOLTA}") String senderName,
                        @Value("${volta.brevo.sms-sender:}") String smsSender,
                        @Value("${volta.brevo.async:true}") boolean async) {
        this.transport = transport;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.senderEmail = senderEmail == null ? "" : senderEmail.trim();
        this.senderName = senderName == null || senderName.isBlank() ? "VOLTA" : senderName.trim();
        this.smsSender = smsSender == null ? "" : smsSender.trim();
        this.async = async;
        log.info("Brevo e-mail : {} ; SMS : {}", emailEnabled() ? "activé" : "mode test (aucun envoi)",
                smsEnabled() ? "activé" : "mode test (aucun envoi)");
    }

    public boolean emailEnabled() {
        return !apiKey.isEmpty() && senderEmail.contains("@");
    }

    public boolean smsEnabled() {
        return !apiKey.isEmpty() && !smsSender.isEmpty();
    }

    public void sendEmail(String template, String toEmail, String toName, String subject, String html, String text) {
        String masked = PhoneNumbers.maskEmail(toEmail);
        if (!emailEnabled()) {
            log.info("Brevo e-mail [{}] mode test, non envoyé à {}", template, masked);
            return;
        }
        ObjectNode body = json.createObjectNode();
        body.putObject("sender").put("email", senderEmail).put("name", senderName);
        ObjectNode to = body.putArray("to").addObject().put("email", toEmail.trim());
        if (toName != null && !toName.isBlank()) to.put("name", toName.trim());
        body.put("subject", subject);
        body.put("htmlContent", html);
        body.put("textContent", text);
        body.putArray("tags").add(template);
        dispatch("e-mail", template, masked, baseUrl + "/smtp/email", body.toString());
    }

    public void sendSms(String template, String e164, String content) {
        String masked = PhoneNumbers.maskPhone(e164);
        if (!smsEnabled()) {
            log.info("Brevo SMS [{}] mode test, non envoyé à {}", template, masked);
            return;
        }
        ObjectNode body = json.createObjectNode();
        body.put("sender", smsSender);
        body.put("recipient", e164.replace("+", ""));
        body.put("content", content);
        body.put("type", "transactional");
        body.put("tag", template);
        dispatch("SMS", template, masked, baseUrl + "/transactionalSMS/sms", body.toString());
    }

    private void dispatch(String kind, String template, String masked, String url, String payload) {
        Runnable call = () -> {
            try {
                BrevoTransport.Response r = transport.post(url, apiKey, payload);
                if (r.status() >= 200 && r.status() < 300) {
                    log.info("Brevo {} [{}] envoyé à {}", kind, template, masked);
                } else {
                    log.warn("Brevo {} [{}] refusé pour {} : HTTP {} {}", kind, template, masked, r.status(),
                            errorCode(r.body()));
                }
            } catch (Exception e) {
                log.warn("Brevo {} [{}] échec pour {} : {}", kind, template, masked, e.getClass().getSimpleName());
            }
        };
        Runnable later = async ? () -> executor.execute(call) : call;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    later.run();
                }
            });
        } else {
            later.run();
        }
    }

    /** Le code d'erreur Brevo seulement : son message peut citer l'adresse. */
    private String errorCode(String body) {
        try {
            return json.readTree(body).path("code").asText("");
        } catch (Exception e) {
            return "";
        }
    }
}
