package ci.volta.backend.verification;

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

    private static String layout(String title, String greeting, String body, String ctaLabel, String ctaUrl, String foot) {
        StringBuilder h = new StringBuilder();
        h.append("<!doctype html><html lang=\"fr\"><body style=\"margin:0;background:#f4f4f5;font-family:Arial,sans-serif;color:#18181b\">")
         .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\"><tr><td align=\"center\" style=\"padding:24px 12px\">")
         .append("<table role=\"presentation\" width=\"100%\" style=\"max-width:560px;background:#ffffff;border-radius:8px\" cellpadding=\"0\" cellspacing=\"0\">")
         .append("<tr><td style=\"background:#0f172a;color:#ffffff;padding:16px 24px;font-weight:bold;font-size:18px;border-radius:8px 8px 0 0\">VOLTA</td></tr>")
         .append("<tr><td style=\"padding:24px\"><h1 style=\"font-size:20px;margin:0 0 16px\">").append(esc(title)).append("</h1>");
        if (!greeting.isEmpty()) h.append("<p>Bonjour ").append(esc(greeting)).append(",</p>");
        h.append(body);
        if (ctaUrl != null) {
            h.append("<p style=\"margin:24px 0\"><a href=\"").append(esc(ctaUrl))
             .append("\" style=\"background:").append(BRAND).append(";color:#0f172a;text-decoration:none;padding:12px 20px;border-radius:6px;font-weight:bold\">")
             .append(esc(ctaLabel)).append("</a></p>");
        }
        h.append("<p style=\"font-size:12px;color:#71717a\">").append(esc(foot)).append("</p>")
         .append("</td></tr></table></td></tr></table></body></html>");
        return h.toString();
    }

    static String otpHtml(PublicRequest r, String code, int minutes) {
        return layout("Votre code de vérification", firstName(r),
                "<p>Pour confirmer votre demande " + esc(r.reference) + ", saisissez ce code sur VOLTA :</p>"
                        + "<p style=\"font-size:28px;font-weight:bold;letter-spacing:6px\">" + esc(code) + "</p>"
                        + "<p>Il est valable " + minutes + " minutes et ne sert qu'une fois.</p>",
                null, null,
                "Ne communiquez jamais ce code : l'équipe VOLTA ne vous le demandera pas. "
                        + "Si vous n'êtes pas à l'origine de cette demande, ignorez cet e-mail.");
    }

    static String otpText(PublicRequest r, String code, int minutes) {
        return "Bonjour " + firstName(r) + ",\n\nVotre code de vérification VOLTA pour la demande " + r.reference
                + " est " + code + " (valable " + minutes + " minutes).\n\nNe le communiquez à personne.";
    }

    public static String receivedHtml(String base, PublicRequest r) {
        return layout("Demande " + r.reference + " enregistrée", firstName(r),
                "<p>Votre demande « " + esc(r.subject) + " » est vérifiée et transmise à l'équipe VOLTA, "
                        + "qui la qualifie avant toute mise en relation.</p>"
                        + "<p>Gardez cet e-mail : le bouton ci-dessous vous permet de suivre son avancement.</p>",
                "Suivre ma demande", trackingLink(base, r),
                "Nos liens mènent toujours à www.voltaci.com. VOLTA ne vous demandera jamais de code ni de mot de passe par e-mail.");
    }

    public static String receivedText(String base, PublicRequest r) {
        return "Bonjour " + firstName(r) + ",\n\nVotre demande " + r.reference + " est vérifiée et transmise à l'équipe VOLTA.\n"
                + "Suivre ma demande : " + trackingLink(base, r) + "\n";
    }
}
