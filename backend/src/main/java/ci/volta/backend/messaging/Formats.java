package ci.volta.backend.messaging;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Montants et dates tels qu'on les lit : « 1 250 000 FCFA », « lun. 15 déc. 2026 ».
 *
 * Partagé par les e-mails et le contrat PDF, pour qu'un même montant ne
 * s'écrive jamais de deux façons.
 */
public final class Formats {

    /** Heure de la Côte d'Ivoire (UTC, sans heure d'été). */
    public static final ZoneId ZONE = ZoneId.of("Africa/Abidjan");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.FRENCH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH'h'mm", Locale.FRENCH);

    private Formats() {
    }

    /** « 1 250 000 FCFA », espaces simples (lisibles partout, PDF compris). */
    public static String money(Long amount) {
        if (amount == null) return null;
        String digits = Long.toString(Math.abs(amount));
        StringBuilder b = new StringBuilder();
        int lead = digits.length() % 3;
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && (i - lead) % 3 == 0) b.append(' ');
            b.append(digits.charAt(i));
        }
        return (amount < 0 ? "-" : "") + b + " FCFA";
    }

    /** « lun. 15 déc. 2026 » ; la saisie d'origine si elle n'est pas une date. */
    public static String day(String iso) {
        if (iso == null || iso.isBlank()) return null;
        String s = iso.trim();
        try {
            return DAY.format(LocalDate.parse(s.length() >= 10 ? s.substring(0, 10) : s));
        } catch (RuntimeException e) {
            return s;
        }
    }

    public static String day(Instant at) {
        return at == null ? null : DAY.format(at.atZone(ZONE));
    }

    /** « lun. 15 déc. 2026 à 14h05 ». */
    public static String dayTime(Instant at) {
        if (at == null) return null;
        return DAY.format(at.atZone(ZONE)) + " à " + TIME.format(at.atZone(ZONE));
    }

    /** Une date ISO avec heure (Instant, OffsetDateTime ou locale), sinon le jour seul. */
    public static String dayTime(String iso) {
        if (iso == null || iso.isBlank()) return null;
        try {
            return dayTime(Instant.parse(iso));
        } catch (RuntimeException ignored) {
            // essai suivant
        }
        try {
            return dayTime(OffsetDateTime.parse(iso).toInstant());
        } catch (RuntimeException ignored) {
            // essai suivant
        }
        try {
            return dayTime(LocalDateTime.parse(iso).atZone(ZONE).toInstant());
        } catch (RuntimeException ignored) {
            return day(iso);
        }
    }

    /** « du lun. 15 déc. 2026 au ven. 19 déc. 2026 », ou le seul jour connu. */
    public static String period(String start, String end) {
        String a = day(start);
        String b = day(end);
        if (a != null && b != null && !a.equals(b)) return "du " + a + " au " + b;
        return a != null ? a : b;
    }
}
