package ci.volta.backend.account;

import ci.volta.backend.model.AppDataMark;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.AppDataMarkRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.service.AuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

/**
 * Les comptes créés avant la vérification par e-mail sont tenus pour vérifiés.
 *
 * <p>Une seule fois : au premier démarrage de la version qui introduit
 * {@code emailVerifiedAt}, tous les comptes où il est vide reçoivent la date
 * du jour, puis un repère est posé dans {@code app_data_marks}. Aux
 * démarrages suivants, le repère existe et rien n'est touché : un compte
 * inscrit après le déploiement, qui n'a pas encore saisi son code, n'est
 * jamais marqué vérifié par un redémarrage.
 *
 * <p>Aucune donnée n'est supprimée ni modifiée en dehors de ce champ.
 */
@Component
@Order(0)
public class LegacyAccountsVerifier implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LegacyAccountsVerifier.class);
    public static final String MARK = "2026-12-legacy-accounts-email-verified";

    private final UserRepository users;
    private final AppDataMarkRepository marks;
    private final AuditService audit;
    private final TransactionTemplate tx;

    public LegacyAccountsVerifier(UserRepository users, AppDataMarkRepository marks, AuditService audit,
                                  PlatformTransactionManager txManager) {
        this.users = users;
        this.marks = marks;
        this.audit = audit;
        this.tx = new TransactionTemplate(txManager);
    }

    @Override
    public void run(ApplicationArguments args) {
        Integer marked = tx.execute(status -> markOnce(Instant.now()));
        if (marked != null && marked >= 0) {
            log.info("Comptes existants marqués vérifiés : {}", marked);
        }
    }

    /** @return le nombre de comptes marqués, ou -1 si le repère existait déjà. */
    public int markOnce(Instant now) {
        if (marks.existsById(MARK)) {
            return -1;
        }
        int count = 0;
        for (UserAccount u : users.findAll()) {
            if (u.emailVerifiedAt == null) {
                u.emailVerifiedAt = now;
                users.save(u);
                count++;
            }
        }
        AppDataMark m = new AppDataMark();
        m.id = MARK;
        m.appliedAt = now;
        m.details = "comptes marqués : " + count;
        marks.save(m);
        audit.record("LEGACY_ACCOUNTS_VERIFIED", "USER", "", "", "comptes marqués : " + count);
        return count;
    }
}
