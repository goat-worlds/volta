package ci.volta.backend.messaging;

import java.util.Optional;

/**
 * Numéros ivoiriens : 10 chiffres depuis 2021, mobiles en 01, 05, 07.
 * Seuls ceux-là reçoivent un SMS ; les autres passent par l'e-mail.
 */
public final class PhoneNumbers {

    private PhoneNumbers() {
    }

    /** Forme internationale (+225XXXXXXXXXX) d'un mobile ivoirien, sinon vide. */
    public static Optional<String> ivorianMobile(String raw) {
        if (raw == null) return Optional.empty();
        String d = raw.replaceAll("[\\s.\\-()/]", "");
        if (d.startsWith("+225")) d = d.substring(4);
        else if (d.startsWith("00225")) d = d.substring(5);
        else if (d.startsWith("225") && d.length() == 13) d = d.substring(3);
        if (!d.matches("0[157][0-9]{8}")) return Optional.empty();
        return Optional.of("+225" + d);
    }

    public static String maskPhone(String e164) {
        if (e164 == null || e164.length() < 6) return "***";
        return e164.substring(0, 4) + "*".repeat(e164.length() - 6) + e164.substring(e164.length() - 2);
    }

    public static String maskEmail(String email) {
        if (email == null || !email.contains("@")) return "***";
        String[] p = email.trim().split("@", 2);
        String dom = p[1];
        int dot = dom.lastIndexOf('.');
        String tld = dot > 0 ? dom.substring(dot) : "";
        return p[0].charAt(0) + "***@" + (dom.isEmpty() ? "" : dom.charAt(0)) + "***" + tld;
    }
}
