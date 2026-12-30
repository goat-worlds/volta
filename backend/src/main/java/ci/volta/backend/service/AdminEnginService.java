package ci.volta.backend.service;

import ci.volta.backend.domain.EquipmentWorkflow;
import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.SaleListing;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * L'administration ajoute un engin à louer, à vendre, ou les deux, et lui
 * donne son niveau. Une seule transaction : si l'annonce de vente est refusée,
 * l'engin à louer n'est pas créé non plus.
 */
@Service
@Transactional
public class AdminEnginService {

    /** {@code proprietaireId} vide : l'engin est à VOLTA. */
    public record EnginInput(Equipment fiche, String proprietaireId, String niveau,
                             boolean aLouer, Long prixMinimum,
                             boolean aVendre, Long prixVente, String etat, Boolean negociable) {
    }

    public record EnginCree(Equipment engin, SaleListing annonce) {
    }

    private final VoltaService volta;
    private final MarketService market;
    private final UserRepository users;
    private final CurrentUser currentUser;

    public AdminEnginService(VoltaService volta, MarketService market, UserRepository users, CurrentUser currentUser) {
        this.volta = volta;
        this.market = market;
        this.users = users;
        this.currentUser = currentUser;
    }

    public EnginCree creer(EnginInput in) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        if (in == null || in.fiche() == null) {
            throw refus("La fiche de l'engin est requise");
        }
        if (!in.aLouer() && !in.aVendre()) {
            throw refus("Choisissez : à louer, à vendre, ou les deux");
        }
        EquipmentWorkflow.checkLevel(in.niveau());
        String proprietaire = in.proprietaireId() == null || in.proprietaireId().isBlank()
                ? currentUser.requireId() : in.proprietaireId();
        if (!proprietaire.equals(currentUser.requireId())) {
            UserAccount u = users.findById(proprietaire).orElseThrow(() -> refus("Propriétaire introuvable"));
            if (!CurrentUser.ROLE_SUPPLIER.equals(u.role)) {
                throw refus("Le propriétaire doit être un fournisseur, ou VOLTA");
            }
        }
        Equipment f = in.fiche();
        Equipment engin = null;
        if (in.aLouer()) {
            f.supplierId = proprietaire;
            engin = volta.createPublishedByAdmin(f, in.prixMinimum(), in.niveau());
        }
        SaleListing annonce = null;
        if (in.aVendre()) {
            annonce = market.createPublished(new MarketService.ListingInput(
                    f.name, f.categoryId, f.brand, f.model, f.year, f.hours, f.location,
                    in.etat() == null || in.etat().isBlank() ? "OCCASION" : in.etat(),
                    in.prixVente(), Boolean.TRUE.equals(in.negociable()),
                    f.description == null ? "" : f.description, f.photos, f.documents,
                    engin == null ? null : engin.id, in.niveau()), proprietaire);
        }
        return new EnginCree(engin, annonce);
    }

    private static ResponseStatusException refus(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
