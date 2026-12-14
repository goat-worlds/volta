package ci.volta.backend.messaging;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Les adresses de l'équipe VOLTA qui reçoivent les alertes, les contrats et
 * les copies des e-mails envoyés aux clients ({@code ADMIN_NOTIFICATION_EMAILS},
 * séparées par des virgules).
 *
 * Liste vide : l'adresse d'expédition Brevo (contact@voltaci.com) la remplace,
 * pour qu'aucun contrat ne parte sans que l'équipe en ait copie.
 */
@Component
public class AdminRecipients {

    private final List<String> emails;

    public AdminRecipients(@Value("${volta.mail.admins:}") String configured,
                           @Value("${volta.brevo.sender-email:}") String sender) {
        Set<String> out = new LinkedHashSet<>();
        for (String raw : (configured == null ? "" : configured).split("[,;\\s]+")) {
            String e = raw.trim().toLowerCase(Locale.ROOT);
            if (e.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) out.add(e);
        }
        if (out.isEmpty() && sender != null && sender.contains("@")) {
            out.add(sender.trim().toLowerCase(Locale.ROOT));
        }
        this.emails = List.copyOf(out);
    }

    public List<String> emails() {
        return emails;
    }

    public List<BrevoService.Recipient> recipients() {
        List<BrevoService.Recipient> r = new ArrayList<>();
        for (String e : emails) r.add(new BrevoService.Recipient(e, "Équipe VOLTA"));
        return r;
    }
}
