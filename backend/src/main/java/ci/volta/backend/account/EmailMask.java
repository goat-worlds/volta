package ci.volta.backend.account;

import java.util.Locale;

/**
 * Une adresse montrée à moitié : {@code j•••••r@g•••l.com}.
 *
 * Assez pour que le titulaire reconnaisse la sienne et la complète, trop peu
 * pour qu'un tiers la devine. Pour un identifiant inconnu, {@link #decoy}
 * fabrique un masque plausible et toujours le même pour une même saisie :
 * l'écran ne permet pas de savoir qui est inscrit.
 */
public final class EmailMask {

    private static final String DOTS = "•••••";
    private static final String[] DOMAINS = {"gmail.com", "yahoo.fr", "outlook.com", "hotmail.com", "gmail.com", "yahoo.com"};
    private static final String LETTERS = "abcdefghijklmnoprstuvyz";

    private EmailMask() {
    }

    static String part(String s) {
        if (s.isEmpty()) return DOTS;
        if (s.length() == 1) return s + DOTS;
        return s.charAt(0) + DOTS + s.charAt(s.length() - 1);
    }

    public static String mask(String email) {
        if (email == null || !email.contains("@")) return null;
        String e = email.trim().toLowerCase(Locale.ROOT);
        String local = e.substring(0, e.indexOf('@'));
        String domain = e.substring(e.indexOf('@') + 1);
        int dot = domain.lastIndexOf('.');
        String name = dot > 0 ? domain.substring(0, dot) : domain;
        String tld = dot > 0 ? domain.substring(dot) : "";
        return part(local) + "@" + part(name) + tld;
    }

    /** Masque fictif, dérivé d'une empreinte de la saisie (stable, imprévisible). */
    public static String decoy(byte[] digest) {
        int a = digest[0] & 0xff, b = digest[1] & 0xff, c = digest[2] & 0xff;
        String local = "" + LETTERS.charAt(a % LETTERS.length()) + "x" + LETTERS.charAt(b % LETTERS.length());
        return mask(local + "@" + DOMAINS[c % DOMAINS.length]);
    }
}
