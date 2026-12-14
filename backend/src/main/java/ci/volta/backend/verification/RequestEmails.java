package ci.volta.backend.verification;

import ci.volta.backend.messaging.EmailLayout;
import ci.volta.backend.messaging.Formats;
import ci.volta.backend.model.PublicRequest;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * E-mails envoyés au déposant. Les liens mènent toujours à
 * {@value #SITE} ; le SMS, lui, n'en porte jamais.
 */
public final class RequestEmails {

    public static final String SITE = "https://www.voltaci.com";
    private static final String BRAND = "#f59e0b";

    private RequestEmails() {
    }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String firstName(PublicRequest r) {
        String n = r.contactName == null ? "" : r.contactName.trim();
        return n.isEmpty() ? "" : n.split("\\s+")[0];
    }

    /** Lien de suivi : la référence et le secret remis au dépôt. */
    public static String trackingLink(String base, PublicRequest r) {
        String b = base == null || base.isBlank() ? SITE : base.trim().replaceAll("/+$", "");
        return b + "/suivi?ref=" + URLEncoder.encode(r.reference, StandardCharsets.UTF_8)
                + "&token=" + URLEncoder.encode(r.trackingToken, StandardCharsets.UTF_8);
    }

    /** Ancien gabarit, désormais rendu par le gabarit commun {@link EmailLayout}. */
    private static String layout(String title, String greeting, String body, String ctaLabel, String ctaUrl, String foot) {
        EmailLayout.Content c = EmailLayout.Content.titled(title).paragraph(body.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim());
        if (ctaUrl != null) c.button(ctaLabel, ctaUrl);
        return c.notice(foot).html();
    }

    static EmailLayout.Content otp(PublicRequest r, String code, int minutes) {
        return EmailLayout.Content.titled("Votre code de vérification")
                .code(code, "Valable " + minutes + " minutes.")
                .row("Demande", r.reference)
                .notice("Si vous n'êtes pas à l'origine de cette demande, ignorez ce message. "
                        + "VOLTA ne vous demandera jamais ce code.");
    }

    static String otpHtml(PublicRequest r, String code, int minutes) {
        return otp(r, code, minutes).html();
    }

    static String otpText(PublicRequest r, String code, int minutes) {
        return otp(r, code, minutes).text();
    }

    /** Accusé de réception d'une demande : référence, objet, statut, lien de suivi. */
    public static EmailLayout.Content received(String base, PublicRequest r) {
        return EmailLayout.Content.titled("Demande reçue")
                .row("Référence", r.reference)
                .row("Objet", r.subject)
                .row("Lieu", r.location)
                .row("Dates", Formats.period(payload(r, "startDate"), payload(r, "endDate")))
                .row("Statut", "Reçue, en cours de qualification")
                .button("Suivre ma demande", trackingLink(base, r));
    }

    static String payload(PublicRequest r, String key) {
        return r.payload == null ? null : r.payload.get(key);
    }

    public static String receivedHtml(String base, PublicRequest r) {
        return received(base, r).html();
    }

    public static String receivedText(String base, PublicRequest r) {
        return received(base, r).text();
    }
}
