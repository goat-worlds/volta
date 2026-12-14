package ci.volta.backend.messaging;

import java.util.ArrayList;
import java.util.List;

/**
 * Le gabarit unique des e-mails VOLTA.
 *
 * <p>L'ordre est fixe, pour que l'essentiel tienne sans défiler, sur mobile
 * comme sur ordinateur : logo, titre court, prix en grand, code éventuel,
 * tableau de l'essentiel, un seul bouton, pied de page minimal.
 *
 * <p>Tables et CSS en ligne : Gmail, Outlook et Zoho ignorent les feuilles de
 * style et les mises en page modernes. Largeur 600 px, qui se resserre sur
 * mobile ({@code max-width}). Chaque e-mail a sa version texte, tirée du même
 * contenu : les deux ne peuvent pas dire des choses différentes.
 */
public final class EmailLayout {

    public static final String SITE = "https://www.voltaci.com";
    /** Adresse professionnelle, affichée dans le pied de chaque e-mail. */
    public static final String EMAIL = "contact@voltaci.com";
    public static final String PHONE = "05 00 98 13 13";
    public static final String LOGO_URL = SITE + "/images/logo-volta-pdf.jpg";

    /** Couleurs du site (src/index.css). */
    static final String NAVY = "#0b1f3a";
    static final String ORANGE = "#f98a07";
    static final String YELLOW = "#ffd500";
    static final String PAPER = "#faf8f4";
    static final String BORDER = "#e8e1d5";
    static final String MUTED = "#6f6558";

    private EmailLayout() {
    }

    public record Row(String label, String value) {
    }

    /** Le contenu d'un e-mail. Les champs nuls sont simplement omis. */
    public static final class Content {
        String title;
        String price;
        String priceNote;
        String code;
        String codeNote;
        final List<Row> rows = new ArrayList<>();
        String paragraph;
        String ctaLabel;
        String ctaUrl;
        String notice;

        public static Content titled(String title) {
            Content c = new Content();
            c.title = title;
            return c;
        }

        public Content price(String price, String note) {
            this.price = price;
            this.priceNote = note;
            return this;
        }

        public Content code(String code, String note) {
            this.code = code;
            this.codeNote = note;
            return this;
        }

        public Content row(String label, String value) {
            if (value != null && !value.isBlank()) rows.add(new Row(label, value));
            return this;
        }

        public Content paragraph(String p) {
            this.paragraph = p;
            return this;
        }

        public Content button(String label, String url) {
            this.ctaLabel = label;
            this.ctaUrl = url;
            return this;
        }

        public Content notice(String n) {
            this.notice = n;
            return this;
        }

        public String html() {
            return EmailLayout.html(this);
        }

        public String text() {
            return EmailLayout.text(this);
        }
    }

    public static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    /** Texte libre : échappé, retours à la ligne conservés. */
    private static String escLines(String s) {
        return esc(s).replace("\n", "<br>");
    }

    static String html(Content c) {
        StringBuilder h = new StringBuilder(4096);
        h.append("<!doctype html><html lang=\"fr\"><head><meta charset=\"utf-8\">")
         .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
         .append("<meta name=\"color-scheme\" content=\"light\"><title>").append(esc(c.title)).append("</title></head>")
         .append("<body style=\"margin:0;padding:0;background:").append(PAPER).append(";\">")
         .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"background:")
         .append(PAPER).append(";\"><tr><td align=\"center\" style=\"padding:16px 8px;\">")
         .append("<table role=\"presentation\" width=\"600\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" ")
         .append("style=\"width:100%;max-width:600px;background:#ffffff;border:1px solid ").append(BORDER)
         .append(";border-radius:10px;font-family:Arial,Helvetica,sans-serif;color:").append(NAVY).append(";\">");

        // 1. Logo (texte noir : sur fond blanc), puis le filet orange et jaune du site.
        h.append("<tr><td style=\"background:#ffffff;padding:16px 24px 12px 24px;border-radius:10px 10px 0 0;\">")
         .append("<img src=\"").append(LOGO_URL).append("\" width=\"120\" height=\"68\" alt=\"VOLTA\" ")
         .append("style=\"display:block;width:120px;max-width:120px;height:auto;border:0;color:").append(NAVY)
         .append(";font-size:22px;font-weight:bold;\">")
         .append("</td></tr>")
         .append("<tr><td style=\"height:4px;line-height:4px;font-size:0;background:").append(ORANGE)
         .append(";border-bottom:2px solid ").append(YELLOW).append(";\">&nbsp;</td></tr>");

        h.append("<tr><td style=\"padding:24px 24px 8px 24px;\">");
        // 2. Titre court.
        h.append("<h1 style=\"margin:0;font-size:22px;line-height:28px;font-weight:bold;color:").append(NAVY).append(";\">")
         .append(esc(c.title)).append("</h1>");
        // 3. Prix en grand.
        if (c.price != null) {
            h.append("<p style=\"margin:16px 0 0 0;font-size:30px;line-height:36px;font-weight:bold;color:").append(ORANGE).append(";\">")
             .append(esc(c.price)).append("</p>");
            if (c.priceNote != null) {
                h.append("<p style=\"margin:2px 0 0 0;font-size:13px;color:").append(MUTED).append(";\">").append(esc(c.priceNote)).append("</p>");
            }
        }
        // Code, très visible.
        if (c.code != null) {
            h.append("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:20px 0 0 0;\"><tr>")
             .append("<td style=\"background:").append(PAPER).append(";border:2px solid ").append(ORANGE)
             .append(";border-radius:8px;padding:12px 20px;font-family:'Courier New',Courier,monospace;font-size:34px;line-height:40px;")
             .append("font-weight:bold;letter-spacing:8px;color:").append(NAVY).append(";\">").append(esc(c.code)).append("</td></tr></table>");
            if (c.codeNote != null) {
                h.append("<p style=\"margin:8px 0 0 0;font-size:14px;color:").append(NAVY).append(";\">").append(esc(c.codeNote)).append("</p>");
            }
        }
        h.append("</td></tr>");

        // 4. L'essentiel en tableau.
        if (!c.rows.isEmpty()) {
            h.append("<tr><td style=\"padding:8px 24px;\"><table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" ")
             .append("style=\"border-collapse:collapse;font-size:14px;line-height:20px;\">");
            for (Row r : c.rows) {
                h.append("<tr><td style=\"padding:8px 12px 8px 0;border-bottom:1px solid ").append(BORDER)
                 .append(";color:").append(MUTED).append(";vertical-align:top;width:35%;\">").append(esc(r.label()))
                 .append("</td><td style=\"padding:8px 0;border-bottom:1px solid ").append(BORDER)
                 .append(";color:").append(NAVY).append(";font-weight:bold;vertical-align:top;\">").append(escLines(r.value()))
                 .append("</td></tr>");
            }
            h.append("</table></td></tr>");
        }
        if (c.paragraph != null) {
            h.append("<tr><td style=\"padding:8px 24px 0 24px;font-size:14px;line-height:21px;color:").append(NAVY).append(";\">")
             .append(escLines(c.paragraph)).append("</td></tr>");
        }

        // 5. Un seul bouton.
        if (c.ctaUrl != null) {
            h.append("<tr><td style=\"padding:20px 24px 4px 24px;\"><table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr>")
             .append("<td style=\"border-radius:8px;background:").append(ORANGE).append(";\">")
             .append("<a href=\"").append(esc(c.ctaUrl)).append("\" style=\"display:inline-block;padding:13px 24px;font-size:15px;font-weight:bold;")
             .append("color:#ffffff;text-decoration:none;border-radius:8px;\">").append(esc(c.ctaLabel)).append("</a></td></tr></table></td></tr>");
        }
        if (c.notice != null) {
            h.append("<tr><td style=\"padding:16px 24px 0 24px;font-size:12px;line-height:18px;color:").append(MUTED).append(";\">")
             .append(escLines(c.notice)).append("</td></tr>");
        }

        // 6. Pied de page minimal.
        h.append("<tr><td style=\"padding:20px 24px 20px 24px;\"><p style=\"margin:0;padding-top:12px;border-top:1px solid ").append(BORDER)
         .append(";font-size:12px;color:").append(MUTED).append(";\">")
         .append("<a href=\"tel:+2250500981313\" style=\"color:").append(MUTED).append(";text-decoration:none;\">").append(PHONE).append("</a>")
         .append(" &middot; <a href=\"mailto:").append(EMAIL).append("\" style=\"color:").append(NAVY).append(";font-weight:bold;text-decoration:none;\">").append(EMAIL).append("</a>")
         .append(" &middot; <a href=\"").append(SITE).append("\" style=\"color:").append(MUTED).append(";text-decoration:none;\">voltaci.com</a>")
         .append("</p></td></tr>");
        h.append("</table></td></tr></table></body></html>");
        return h.toString();
    }

    static String text(Content c) {
        StringBuilder t = new StringBuilder(1024);
        t.append("VOLTA\n\n").append(c.title).append('\n');
        if (c.price != null) {
            t.append('\n').append(c.price);
            if (c.priceNote != null) t.append(" (").append(c.priceNote).append(')');
            t.append('\n');
        }
        if (c.code != null) {
            t.append("\nCode : ").append(c.code).append('\n');
            if (c.codeNote != null) t.append(c.codeNote).append('\n');
        }
        if (!c.rows.isEmpty()) {
            t.append('\n');
            for (Row r : c.rows) t.append(r.label()).append(" : ").append(r.value()).append('\n');
        }
        if (c.paragraph != null) t.append('\n').append(c.paragraph).append('\n');
        if (c.ctaUrl != null) t.append('\n').append(c.ctaLabel).append(" : ").append(c.ctaUrl).append('\n');
        if (c.notice != null) t.append('\n').append(c.notice).append('\n');
        t.append("\n--\n").append(PHONE).append(" · ").append(EMAIL).append(" · voltaci.com\n");
        return t.toString();
    }
}
