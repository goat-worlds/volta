package ci.volta.backend.account;

import org.springframework.http.HttpStatus;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Règle des nouveaux mots de passe (inscription et réinitialisation).
 *
 * <ul>
 *   <li>8 caractères minimum ;</li>
 *   <li>pas un mot de passe courant ({@code security/common-passwords.txt}) ;</li>
 *   <li>ne contient ni le nom (chaque mot de 3 lettres ou plus), ni l'adresse
 *       e-mail, ni sa partie avant @.</li>
 * </ul>
 *
 * Les mots de passe déjà enregistrés ne sont pas concernés : la règle ne
 * s'applique qu'au moment où l'on en choisit un.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    private static final Set<String> COMMON = load();

    private PasswordPolicy() {
    }

    private static Set<String> load() {
        Set<String> out = new HashSet<>();
        try (InputStream in = PasswordPolicy.class.getResourceAsStream("/security/common-passwords.txt")) {
            if (in == null) return out;
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) {
                String l = line.trim();
                if (!l.isEmpty() && !l.startsWith("#")) out.add(l.toLowerCase(Locale.ROOT));
            }
        } catch (Exception e) {
            // Liste illisible : la longueur et le nom restent vérifiés.
        }
        return out;
    }

    /** Minuscules sans accents : « Kouassi » et « kouassi » sont le même nom. */
    static String fold(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    /** La raison du refus, ou {@code null} si le mot de passe convient. */
    public static String problem(String password, String name, String email) {
        if (password == null || password.length() < MIN_LENGTH) {
            return "Le mot de passe doit contenir au moins " + MIN_LENGTH + " caractères.";
        }
        String p = fold(password);
        if (COMMON.contains(p) || p.chars().distinct().count() <= 2) {
            return "Ce mot de passe est trop courant. Choisissez-en un autre.";
        }
        for (String part : fold(name).split("[^a-z0-9]+")) {
            if (part.length() >= 3 && p.contains(part)) {
                return "Le mot de passe ne doit pas contenir votre nom.";
            }
        }
        String mail = fold(email).trim();
        if (!mail.isEmpty()) {
            String local = mail.contains("@") ? mail.substring(0, mail.indexOf('@')) : mail;
            if (p.contains(mail) || (local.length() >= 3 && p.contains(local))) {
                return "Le mot de passe ne doit pas contenir votre adresse e-mail.";
            }
        }
        return null;
    }

    public static void require(String password, String name, String email) {
        String problem = problem(password, name, email);
        if (problem != null) {
            throw new AuthRefusal(HttpStatus.BAD_REQUEST, "WEAK_PASSWORD", problem);
        }
    }
}
