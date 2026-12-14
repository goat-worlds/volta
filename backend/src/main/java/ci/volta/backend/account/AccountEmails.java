package ci.volta.backend.account;

import ci.volta.backend.messaging.EmailLayout;
import ci.volta.backend.messaging.Formats;
import ci.volta.backend.model.UserAccount;

import java.time.Instant;

/** Les e-mails des comptes : codes, bienvenue, mot de passe modifié. */
public final class AccountEmails {

    static final String IGNORE = "Si vous n'êtes pas à l'origine de cette demande, ignorez ce message. "
            + "VOLTA ne vous demandera jamais ce code.";

    private AccountEmails() {
    }

    public static EmailLayout.Content signupCode(String code, int minutes) {
        return EmailLayout.Content.titled("Confirmez votre adresse")
                .code(code, "Saisissez ce code sur VOLTA. Valable " + minutes + " minutes.")
                .notice(IGNORE);
    }

    public static EmailLayout.Content resetCode(String code, int minutes) {
        return EmailLayout.Content.titled("Réinitialisation du mot de passe")
                .code(code, "Saisissez ce code sur VOLTA. Valable " + minutes + " minutes.")
                .notice(IGNORE);
    }

    static String roleLabel(UserAccount u) {
        return switch (u.role == null ? "" : u.role) {
            case "SUPPLIER" -> "Fournisseur";
            case "TECHNICAL" -> "Équipe technique";
            case "ADMIN" -> "Administration";
            default -> "ENTREPRISE".equals(u.clientType) ? "Client entreprise" : "Client";
        };
    }

    static String spacePath(UserAccount u) {
        return switch (u.role == null ? "" : u.role) {
            case "SUPPLIER" -> "/supplier";
            case "TECHNICAL" -> "/technical";
            case "ADMIN" -> "/admin";
            default -> "/client";
        };
    }

    public static EmailLayout.Content welcome(UserAccount u) {
        return EmailLayout.Content.titled("Bienvenue sur VOLTA")
                .row("Nom", u.name)
                .row("Société", u.company)
                .row("Profil", roleLabel(u))
                .row("Identifiant", u.email)
                .button("Ouvrir mon espace", EmailLayout.SITE + spacePath(u));
    }

    public static EmailLayout.Content passwordChanged(UserAccount u, Instant at, String device) {
        return EmailLayout.Content.titled("Votre mot de passe a été modifié")
                .row("Compte", u.email)
                .row("Date", Formats.dayTime(at))
                .row("Appareil", device)
                .paragraph("Vos autres sessions ont été fermées.")
                .button("Ouvrir mon espace", EmailLayout.SITE + spacePath(u))
                .notice("Ce n'est pas vous ? Appelez le " + EmailLayout.PHONE + ".");
    }

    /** « Chrome sur Android », à partir de l'en-tête User-Agent. */
    public static String device(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) return "Appareil inconnu";
        String ua = userAgent;
        String browser = ua.contains("Edg/") ? "Edge"
                : ua.contains("OPR/") || ua.contains("Opera") ? "Opera"
                : ua.contains("SamsungBrowser") ? "Samsung Internet"
                : ua.contains("Firefox/") ? "Firefox"
                : ua.contains("Chrome/") ? "Chrome"
                : ua.contains("Safari/") ? "Safari" : "Navigateur";
        String os = ua.contains("Android") ? "Android"
                : ua.contains("iPhone") || ua.contains("iPad") ? "iOS"
                : ua.contains("Windows") ? "Windows"
                : ua.contains("Mac OS X") ? "macOS"
                : ua.contains("Linux") ? "Linux" : null;
        return os == null ? browser : browser + " sur " + os;
    }
}
