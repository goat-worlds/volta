package ci.volta.backend.security;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Freine la devinette de mots de passe.
 *
 * La connexion acceptait un nombre illimité d'essais : un numéro de téléphone
 * ivoirien se devine, et un mot de passe de six caractères aussi, à qui peut
 * en essayer des milliers. Au-delà de {@link #MAX_ECHECS} échecs en
 * {@link #FENETRE_MS} pour un même identifiant, la connexion est refusée
 * jusqu'à ce que la fenêtre glisse — y compris avec le bon mot de passe, sans
 * quoi le refus dirait lequel était juste.
 *
 * En mémoire, par instance : VOLTA tourne sur un seul conteneur. Un
 * redémarrage remet les compteurs à zéro, ce qui est acceptable pour un frein.
 */
public final class LoginThrottle {

    public static final int MAX_ECHECS = 10;
    public static final long FENETRE_MS = 15 * 60 * 1000L;
    /** Au-delà, la table est purgée de ses entrées périmées. */
    private static final int TAILLE_MAX = 10_000;

    private final Map<String, Deque<Long>> echecs = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginThrottle() {
        this(Clock.systemUTC());
    }

    public LoginThrottle(Clock clock) {
        this.clock = clock;
    }

    private static String cle(String identifiant) {
        return identifiant == null ? "" : identifiant.trim().toLowerCase();
    }

    /** Vrai si l'identifiant a épuisé ses essais dans la fenêtre courante. */
    public boolean bloque(String identifiant) {
        Deque<Long> d = echecs.get(cle(identifiant));
        if (d == null) {
            return false;
        }
        synchronized (d) {
            purger(d, clock.millis());
            return d.size() >= MAX_ECHECS;
        }
    }

    public void echec(String identifiant) {
        long now = clock.millis();
        if (echecs.size() > TAILLE_MAX) {
            echecs.entrySet().removeIf(e -> {
                synchronized (e.getValue()) {
                    purger(e.getValue(), now);
                    return e.getValue().isEmpty();
                }
            });
        }
        Deque<Long> d = echecs.computeIfAbsent(cle(identifiant), k -> new ArrayDeque<>());
        synchronized (d) {
            purger(d, now);
            d.addLast(now);
        }
    }

    public void succes(String identifiant) {
        echecs.remove(cle(identifiant));
    }

    private static void purger(Deque<Long> d, long now) {
        while (!d.isEmpty() && now - d.peekFirst() > FENETRE_MS) {
            d.pollFirst();
        }
    }
}
