package ci.volta.backend.domain;

import java.text.Normalizer;
import java.util.Set;

/**
 * Le porte-char se loue au kilomètre, pas à l'heure.
 *
 * Prix = tarif au km × kilomètres × quantité. Dès que le départ ou l'arrivée
 * est hors d'Abidjan, chaque porte-char est facturé au moins
 * {@link #MINIMUM_HORS_ABIDJAN}. Même règle à l'écran : src/lib/porteChar.ts.
 */
public final class TarifPorteChar {
    public static final String CATEGORIE = "c-porte-char";
    public static final String UNITE_KM = "KM";
    public static final long MINIMUM_HORS_ABIDJAN = 250_000L;
    public static final int KM_MAX = 5_000;

    private static final Set<String> COMMUNES = Set.of("abobo", "adjame", "attecoube", "cocody", "koumassi",
            "marcory", "plateau", "port bouet", "treichville", "yopougon");

    private TarifPorteChar() {
    }

    public static boolean concerne(String categoryId) {
        return CATEGORIE.equals(categoryId);
    }

    /** « Cocody, Abidjan », « Abidjan, Côte d'Ivoire » ou « Yopougon ». */
    public static boolean dansAbidjan(String lieu) {
        String cle = Normalizer.normalize(lieu == null ? "" : lieu, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ").trim();
        return cle.equals("abidjan") || cle.startsWith("abidjan ") || cle.endsWith(" abidjan") || COMMUNES.contains(cle);
    }

    /** Ce qui manque au prix kilométrique pour atteindre le minimum ; 0 dans Abidjan. */
    public static long complement(long sousTotal, int quantite, String depart, String arrivee) {
        if (dansAbidjan(depart) && dansAbidjan(arrivee)) return 0;
        return Math.max(0, Math.multiplyExact(MINIMUM_HORS_ABIDJAN, (long) quantite) - sousTotal);
    }
}
