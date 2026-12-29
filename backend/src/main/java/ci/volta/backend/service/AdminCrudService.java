package ci.volta.backend.service;

import ci.volta.backend.domain.EquipmentWorkflow;
import ci.volta.backend.domain.MarketWorkflow;
import ci.volta.backend.model.Category;
import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.Opportunity;
import ci.volta.backend.model.SaleListing;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.CategoryRepository;
import ci.volta.backend.repository.EquipmentRepository;
import ci.volta.backend.repository.OpportunityRepository;
import ci.volta.backend.repository.SaleListingRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.security.CurrentUser;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.text.Normalizer;
import java.util.Locale;
import java.util.UUID;

/**
 * Suppressions, et gestion des catégories.
 *
 * Une seule règle : on ne supprime que ce qui n'a pas d'histoire. Un engin déjà
 * inspecté, un compte qui a commandé, une annonce sur laquelle on a demandé une
 * offre sont cités par d'autres dossiers ; les effacer rendrait ces dossiers
 * illisibles. Le refus (409) dit alors quoi faire à la place : suspendre,
 * dépublier ou retirer.
 */
@Service
@Transactional
public class AdminCrudService {

    public record CategoryInput(String name, String icon) {
    }

    private final EntityManager em;
    private final UserRepository users;
    private final CategoryRepository categories;
    private final EquipmentRepository equipments;
    private final SaleListingRepository listings;
    private final OpportunityRepository opportunities;
    private final AuthService auth;
    private final AuditService audit;
    private final CurrentUser currentUser;

    public AdminCrudService(EntityManager em, UserRepository users, CategoryRepository categories,
                            EquipmentRepository equipments, SaleListingRepository listings,
                            OpportunityRepository opportunities, AuthService auth, AuditService audit,
                            CurrentUser currentUser) {
        this.em = em;
        this.users = users;
        this.categories = categories;
        this.equipments = equipments;
        this.listings = listings;
        this.opportunities = opportunities;
        this.auth = auth;
        this.audit = audit;
        this.currentUser = currentUser;
    }

    /** Vrai si une ligne de l'entité cite cet identifiant dans l'un des champs. */
    private boolean cited(String entity, String id, String... fields) {
        StringBuilder where = new StringBuilder();
        for (String f : fields) {
            where.append(where.isEmpty() ? "" : " or ").append("x.").append(f).append(" = :id");
        }
        return em.createQuery("select count(x) from " + entity + " x where " + where, Long.class)
                .setParameter("id", id).getSingleResult() > 0;
    }

    /** Une commande passée depuis la fiche d'un engin ne le cite que dans ses réponses (JSON). */
    private boolean orderedFromCatalogue(String equipmentId) {
        return ((Number) em.createNativeQuery("select count(*) from public_requests where payload like :id")
                .setParameter("id", "%\"" + equipmentId + "\"%").getSingleResult()).longValue() > 0;
    }

    private void purge(String entity, String field, String id) {
        em.createQuery("delete from " + entity + " x where x." + field + " = :id")
                .setParameter("id", id).executeUpdate();
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    // ---------------------------------------------------------------- comptes

    public void deleteUser(String id) {
        UserAccount me = currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        if (me.id.equals(id)) {
            throw conflict("Vous ne pouvez pas supprimer votre propre compte");
        }
        UserAccount u = users.findById(id).orElseThrow(() -> notFound("Compte introuvable"));
        boolean historique = cited("Equipment", id, "supplierId")
                || cited("SaleListing", id, "sellerId")
                || cited("RentalRequest", id, "clientId", "supplierId")
                || cited("QuoteRequest", id, "clientId", "supplierId")
                || cited("Quote", id, "supplierId")
                || cited("PublicRequest", id, "clientId", "supplierId", "ownerId", "createdUserId")
                || cited("PurchaseRequest", id, "clientId", "sellerId")
                || cited("Inspection", id, "technicalTeamId")
                || cited("Anomaly", id, "reportedBy", "assignedTo")
                || cited("EquipmentReview", id, "clientId")
                || cited("BookingContract", id, "clientUserId")
                || cited("Opportunity", id, "clientId", "ownerId")
                || u.contractAcceptedAt != null;
        if (historique) {
            throw conflict("Ce compte a déjà un historique (demandes, engins, missions ou contrat) : "
                    + "suspendez-le plutôt que de le supprimer.");
        }
        auth.closeSessions(id);
        purge("CompanyDocument", "userId", id);
        purge("AccountCode", "userId", id);
        purge("Notification", "userId", id);
        purge("EquipmentLike", "clientId", id);
        users.deleteById(id);
        audit.record("USER_DELETED", "USER", id, ci.volta.backend.account.EmailMask.mask(u.email), "Rôle : " + u.role);
    }

    // ------------------------------------------------------------- catégories

    private static String slug(String name) {
        return Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
    }

    private String checkedName(CategoryInput in, String exceptId) {
        String name = in == null || in.name() == null ? "" : in.name().trim();
        if (name.length() < 2 || name.length() > 80) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le nom de la catégorie doit faire entre 2 et 80 caractères");
        }
        boolean pris = categories.findAll().stream()
                .anyMatch(c -> !c.id.equals(exceptId) && slug(c.name).equals(slug(name)));
        if (pris) {
            throw conflict("Une catégorie porte déjà ce nom");
        }
        return name;
    }

    public Category createCategory(CategoryInput in) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        Category c = new Category();
        c.name = checkedName(in, null);
        String base = "c-" + slug(c.name);
        c.id = categories.existsById(base) || base.length() < 3
                ? base + "-" + UUID.randomUUID().toString().substring(0, 4) : base;
        c.icon = in.icon() == null || in.icon().isBlank() ? "🧰" : in.icon().trim();
        c = categories.save(c);
        audit.record("CATEGORY_CREATED", "CATEGORY", c.id, c.name, "");
        return c;
    }

    public Category updateCategory(String id, CategoryInput in) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        Category c = categories.findById(id).orElseThrow(() -> notFound("Catégorie introuvable"));
        String avant = c.name;
        c.name = checkedName(in, id);
        if (in.icon() != null && !in.icon().isBlank()) c.icon = in.icon().trim();
        c = categories.save(c);
        audit.record("CATEGORY_UPDATED", "CATEGORY", c.id, c.name, avant + " vers " + c.name);
        return c;
    }

    public void deleteCategory(String id) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        Category c = categories.findById(id).orElseThrow(() -> notFound("Catégorie introuvable"));
        if (cited("Equipment", id, "categoryId") || cited("SaleListing", id, "categoryId")) {
            throw conflict("Des engins ou des annonces utilisent cette catégorie : changez-les de catégorie d'abord.");
        }
        categories.delete(c);
        audit.record("CATEGORY_DELETED", "CATEGORY", id, c.name, "");
    }

    // ----------------------------------------------------------------- engins

    /** L'administration, ou le fournisseur sur son propre brouillon. */
    public void deleteEquipment(String id) {
        Equipment e = equipments.findById(id).orElseThrow(() -> notFound("Engin introuvable"));
        currentUser.requireOwnership(e.supplierId, "cet engin");
        if (!currentUser.isAdmin() && !EquipmentWorkflow.DRAFT.equals(e.status)) {
            throw conflict("Seul un brouillon peut être supprimé. Contactez VOLTA pour un engin déjà soumis.");
        }
        if (EquipmentWorkflow.PUBLISHED.equals(e.status)) {
            throw conflict("Cet engin est au catalogue : dépubliez-le d'abord.");
        }
        boolean historique = cited("Inspection", id, "equipmentId") || cited("Report", id, "equipmentId")
                || cited("RentalRequest", id, "equipmentId") || cited("QuoteRequest", id, "equipmentId")
                || cited("Anomaly", id, "equipmentId") || cited("EquipmentReview", id, "equipmentId")
                || cited("SaleListing", id, "equipmentId")
                || orderedFromCatalogue(id);
        if (historique) {
            throw conflict("Cet engin a déjà un historique (inspection, demande ou annonce) : "
                    + "il reste hors catalogue mais ne se supprime pas.");
        }
        purge("EquipmentLike", "equipmentId", id);
        equipments.delete(e);
        audit.record("EQUIPMENT_DELETED", "EQUIPMENT", id, e.reference, e.name);
    }

    // --------------------------------------------------------------- annonces

    public void deleteListing(String id) {
        SaleListing l = listings.findById(id).orElseThrow(() -> notFound("Annonce introuvable"));
        currentUser.requireOwnership(l.sellerId, "cette annonce");
        if (MarketWorkflow.PUBLISHED.equals(l.status) || MarketWorkflow.SOLD.equals(l.status)) {
            throw conflict(MarketWorkflow.SOLD.equals(l.status)
                    ? "Une annonce vendue reste dans l'historique." : "Retirez l'annonce avant de la supprimer.");
        }
        if (cited("PurchaseRequest", id, "listingId")) {
            throw conflict("Des demandes d'offre portent sur cette annonce : elle reste retirée, sans être supprimée.");
        }
        listings.delete(l);
        audit.record("LISTING_DELETED", "LISTING", id, l.reference, l.title);
    }

    // ------------------------------------------------------------ opportunités

    public void deleteOpportunity(String id) {
        currentUser.requireRole(CurrentUser.ROLE_ADMIN);
        Opportunity o = opportunities.findById(id).orElseThrow(() -> notFound("Opportunité introuvable"));
        opportunities.delete(o);
        audit.record("OPPORTUNITY_DELETED", "OPPORTUNITY", id, o.reference, o.title);
    }
}
