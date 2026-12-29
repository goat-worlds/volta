package ci.volta.backend.web;

import ci.volta.backend.model.Category;
import ci.volta.backend.model.ChecklistItem;
import ci.volta.backend.model.Equipment;
import ci.volta.backend.model.Inspection;
import ci.volta.backend.model.Notification;
import ci.volta.backend.model.Quote;
import ci.volta.backend.model.QuoteRequest;
import ci.volta.backend.model.RentalRequest;
import ci.volta.backend.model.Report;
import ci.volta.backend.model.UserAccount;
import ci.volta.backend.repository.CategoryRepository;
import ci.volta.backend.repository.EquipmentRepository;
import ci.volta.backend.repository.InspectionRepository;
import ci.volta.backend.repository.NotificationRepository;
import ci.volta.backend.repository.QuoteRepository;
import ci.volta.backend.repository.QuoteRequestRepository;
import ci.volta.backend.repository.RentalRequestRepository;
import ci.volta.backend.repository.ReportRepository;
import ci.volta.backend.repository.UserRepository;
import ci.volta.backend.service.AuthService;
import ci.volta.backend.service.ReservationService;
import ci.volta.backend.service.VoltaService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ApiController {

    public record AssignInspectionRequest(String equipmentId, String technicalTeamId) {
    }

    public record ReferenceRequest(String level) {
    }

    public record ReportRequest(String summary, List<ChecklistItem> checklist) {
    }

    public record CreateQuoteRequestBody(String equipmentId, String clientId, String message, int quantity, String startDate, String endDate, String clientName, String clientPhone, String clientEmail) {
    }

    public record CreateQuoteBody(String quoteRequestId, String supplierId, long price, int deliveryTime, String conditions, String validUntil) {
    }

    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final EquipmentRepository equipmentRepository;
    private final InspectionRepository inspectionRepository;
    private final ReportRepository reportRepository;
    private final RentalRequestRepository rentalRequestRepository;
    private final NotificationRepository notificationRepository;
    private final QuoteRequestRepository quoteRequestRepository;
    private final QuoteRepository quoteRepository;
    private final VoltaService service;
    private final ReservationService reservations;
    private final AuthService authService;

    public ApiController(
            UserRepository userRepository,
            CategoryRepository categoryRepository,
            EquipmentRepository equipmentRepository,
            InspectionRepository inspectionRepository,
            ReportRepository reportRepository,
            RentalRequestRepository rentalRequestRepository,
            NotificationRepository notificationRepository,
            QuoteRequestRepository quoteRequestRepository,
            QuoteRepository quoteRepository,
            VoltaService service,
            ReservationService reservations,
            AuthService authService) {
        this.reservations = reservations;
        this.userRepository = userRepository;
        this.categoryRepository = categoryRepository;
        this.equipmentRepository = equipmentRepository;
        this.inspectionRepository = inspectionRepository;
        this.reportRepository = reportRepository;
        this.rentalRequestRepository = rentalRequestRepository;
        this.notificationRepository = notificationRepository;
        this.quoteRequestRepository = quoteRequestRepository;
        this.quoteRepository = quoteRepository;
        this.service = service;
        this.authService = authService;
    }

    /**
     * Annuaire. Les coordonnées n'y figurent que pour l'administration —
     * voir VoltaService.listVisibleUsers.
     */
    @GetMapping("/users")
    public List<VoltaService.UserView> users() {
        return service.listVisibleUsers();
    }

    @GetMapping("/users/{id}")
    public VoltaService.UserView user(@PathVariable String id) {
        return service.getVisibleUser(id);
    }

    /** Création d'un compte par l'administration, rôle ADMIN compris. */
    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    public VoltaService.UserView createUser(@RequestBody VoltaService.UserInput body) {
        return service.createUser(body, authService);
    }

    @PutMapping("/users/{id}")
    public VoltaService.UserView updateUser(@PathVariable String id,
                                            @RequestBody VoltaService.UserInput body) {
        return service.updateUser(id, body);
    }

    @PutMapping("/equipment/{id}")
    public Equipment updateEquipment(@PathVariable String id, @RequestBody Equipment body) {
        return service.updateEquipment(id, body);
    }

    public record CategoryImageBody(String image) {
    }

    /**
     * La photo d'une catégorie.
     *
     * Le pictogramme suffit dans un filtre, pas sur une carte : « Niveleuse »
     * et « Compacteur » se distinguent à l'image avant de se lire. L'adresse
     * posée ici est celle d'une photo déjà téléversée — la catégorie ne porte
     * pas le fichier, seulement son chemin.
     *
     * Réservée à l'administration par la règle « /api/admin/** » : une
     * catégorie est une rubrique du catalogue, pas le bien d'un fournisseur —
     * qui la changerait changerait la vitrine de tous les autres.
     */
    @PostMapping("/admin/categories/{id}/image")
    public Category setCategoryImage(@PathVariable String id, @RequestBody CategoryImageBody body) {
        Category c = categoryRepository.findById(id)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Catégorie introuvable : " + id));
        String image = body == null || body.image() == null || body.image().isBlank()
                ? null : body.image().trim();
        c.image = image;
        return categoryRepository.save(c);
    }

    @GetMapping("/categories")
    public List<Category> categories() {
        return categoryRepository.findAll();
    }

    /** Catalogue filtré selon l'appelant : voir VoltaService.listVisibleEquipment. */
    @GetMapping("/equipment")
    public List<Equipment> equipment() {
        return service.listVisibleEquipment();
    }

    @GetMapping("/inspections")
    public List<Inspection> inspections() {
        return service.listVisibleInspections();
    }

    @GetMapping("/reports")
    public List<Report> reports() {
        return service.listVisibleReports();
    }

    @GetMapping("/rental-requests")
    public List<RentalRequest> rentalRequests() {
        return service.listVisibleRentalRequests();
    }

    @GetMapping("/notifications")
    public List<Notification> notifications() {
        return service.listVisibleNotifications();
    }

    @PostMapping("/equipment")
    @ResponseStatus(HttpStatus.CREATED)
    public Equipment addEquipment(@RequestBody Equipment equipment) {
        return service.addEquipment(equipment);
    }

    public record PriceFloorBody(Long amount) {
    }

    public record MotifBody(String motif) {
    }

    /**
     * VOLTA constate qu'un engin annoncé disponible ne l'était pas.
     *
     * Au troisième manquement, l'engin quitte le catalogue — le chiffre est dit
     * au fournisseur dans le contrat qu'il signe.
     */
    @PostMapping("/admin/equipment/{id}/unavailability")
    public Equipment reportUnavailability(@PathVariable String id,
                                          @RequestBody(required = false) MotifBody body) {
        return service.reportUnavailability(id, body == null ? null : body.motif());
    }

    /**
     * Le prix plancher : son fournisseur et l'administration, personne d'autre.
     *
     * Il ne part avec aucune fiche ni aucun catalogue — le demander est le seul
     * moyen de l'obtenir, et le service vérifie qu'on en a le droit.
     */
    @GetMapping("/equipment/{id}/price-floor")
    public Map<String, Long> priceFloor(@PathVariable String id) {
        Long montant = service.getPriceFloor(id);
        return montant == null ? java.util.Collections.emptyMap() : Map.of("amount", montant);
    }

    @PostMapping("/equipment/{id}/price-floor")
    public Equipment setPriceFloor(@PathVariable String id, @RequestBody PriceFloorBody body) {
        return service.setPriceFloor(id, body == null ? null : body.amount());
    }

    public record ForRentBody(boolean forRent) {
    }

    /** « À louer » : l'offre de location que le fournisseur bascule sur son engin. */
    @PostMapping("/equipment/{id}/for-rent")
    public Equipment setForRent(@PathVariable String id, @RequestBody ForRentBody body) {
        return service.setForRent(id, body.forRent());
    }

    @PostMapping("/equipment/{id}/submit")
    public Equipment submitEquipment(@PathVariable String id) {
        return service.submitEquipment(id);
    }

    @PostMapping("/equipment/{id}/reject")
    public Equipment rejectEquipment(@PathVariable String id) {
        return service.rejectEquipment(id);
    }

    @PostMapping("/equipment/{id}/request-correction")
    public Equipment requestCorrection(@PathVariable String id) {
        return service.requestCorrection(id);
    }

    @PostMapping("/equipment/{id}/reference")
    public Equipment referenceEquipment(@PathVariable String id, @RequestBody ReferenceRequest body) {
        return service.referenceEquipment(id, body.level());
    }

    /** Niveau maximal que le dossier autorise, à titre indicatif avant décision. */
    @GetMapping("/equipment/{id}/qualification")
    public VoltaService.QualificationView qualification(@PathVariable String id) {
        return service.qualificationOf(id);
    }

    @PostMapping("/equipment/{id}/publish")
    public Equipment publishEquipment(@PathVariable String id) {
        return service.publishEquipment(id);
    }

    @PostMapping("/equipment/{id}/unpublish")
    public Equipment unpublishEquipment(@PathVariable String id) {
        return service.unpublishEquipment(id);
    }

    @PostMapping("/inspections")
    @ResponseStatus(HttpStatus.CREATED)
    public Inspection assignInspection(@RequestBody AssignInspectionRequest body) {
        return service.assignInspection(body.equipmentId(), body.technicalTeamId());
    }

    public record ReassignBody(String technicalTeamId) {
    }

    /** L'administration confie une mission ouverte à un autre technicien. */
    @PostMapping("/inspections/{id}/reassign")
    public Inspection reassignInspection(@PathVariable String id, @RequestBody ReassignBody body) {
        return service.reassignInspection(id, body.technicalTeamId());
    }

    @PostMapping("/inspections/{id}/start")
    public Inspection startInspection(@PathVariable String id) {
        return service.startInspection(id);
    }

    @PutMapping("/inspections/{id}/checklist")
    public Inspection updateChecklist(@PathVariable String id, @RequestBody List<ChecklistItem> checklist) {
        return service.updateChecklist(id, checklist);
    }

    public record FindingsBody(List<String> photos, List<String> customsDocuments,
                               List<String> anomalies, String teamMobility,
                               String availabilityLeadTime) {
    }

    /** Photos, papiers de douane, anomalies, mobilité de l'équipe et délai de mise à disposition. */
    @PutMapping("/inspections/{id}/findings")
    public Inspection updateFindings(@PathVariable String id, @RequestBody FindingsBody body) {
        return service.updateFindings(id, body.photos(), body.customsDocuments(), body.anomalies(),
                body.teamMobility(), body.availabilityLeadTime());
    }

    @PostMapping("/inspections/{id}/report")
    @ResponseStatus(HttpStatus.CREATED)
    public Report submitReport(@PathVariable String id, @RequestBody ReportRequest body) {
        return service.submitReport(id, body.summary(), body.checklist());
    }

    /** Complète un rapport transmis, tant que l'administration n'a pas décidé. */
    @PutMapping("/inspections/{id}/report")
    public Report updateReport(@PathVariable String id, @RequestBody ReportRequest body) {
        return service.updateReport(id, body.summary(), body.checklist());
    }

    @PostMapping("/rental-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public RentalRequest createRentalRequest(@RequestBody RentalRequest request) {
        return service.createRentalRequest(request);
    }

    public record NoteBody(String note) {
    }

    @PostMapping("/rental-requests/{id}/accept")
    public RentalRequest acceptRentalRequest(@PathVariable String id) {
        return reservations.respond(id, true);
    }

    @PostMapping("/rental-requests/{id}/decline")
    public RentalRequest declineRentalRequest(@PathVariable String id) {
        return reservations.respond(id, false);
    }

    @PostMapping("/rental-requests/{id}/qualify")
    public RentalRequest qualifyRentalRequest(@PathVariable String id,
                                              @RequestBody(required = false) NoteBody body) {
        return reservations.qualify(id, body == null ? null : body.note());
    }

    @PostMapping("/rental-requests/{id}/confirm")
    public RentalRequest confirmRentalRequest(@PathVariable String id,
                                              @RequestBody(required = false) NoteBody body) {
        return reservations.confirm(id, body == null ? null : body.note());
    }

    @PostMapping("/rental-requests/{id}/start")
    public RentalRequest startRentalRequest(@PathVariable String id) {
        return reservations.start(id);
    }

    @PostMapping("/rental-requests/{id}/complete")
    public RentalRequest completeRentalRequest(@PathVariable String id,
                                               @RequestBody(required = false) NoteBody body) {
        return reservations.complete(id, body == null ? null : body.note());
    }

    @PostMapping("/rental-requests/{id}/cancel")
    public RentalRequest cancelRentalRequest(@PathVariable String id, @RequestBody NoteBody body) {
        return reservations.cancel(id, body.note());
    }

    @GetMapping("/quote-requests")
    public List<QuoteRequest> listQuoteRequests() {
        return service.listVisibleQuoteRequests();
    }

    @PostMapping("/quote-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public QuoteRequest createQuoteRequest(@RequestBody CreateQuoteRequestBody body) {
        return service.createQuoteRequest(
                body.equipmentId(),
                body.clientId(),
                body.message(),
                body.quantity(),
                body.startDate(),
                body.endDate(),
                body.clientName(),
                body.clientPhone(),
                body.clientEmail());
    }

    /** Détail d'une demande, réservé à ses deux parties. */
    @GetMapping("/quote-requests/{id}")
    public QuoteRequest quoteRequest(@PathVariable String id) {
        return service.getQuoteRequest(id);
    }

    public record RejectQuoteRequestBody(String reason) {
    }

    /**
     * Validation par VOLTA : la demande devient visible au fournisseur, qui
     * peut alors y répondre. Jusque-là elle n'existait que pour l'administration
     * et le client. Réservé au rôle ADMIN (SecurityConfig).
     */
    @PostMapping("/quote-requests/{id}/approve")
    public QuoteRequest approveQuoteRequest(@PathVariable String id) {
        return service.approveQuoteRequest(id);
    }

    /**
     * VOLTA s'en charge : elle chiffrera elle-même, sans fournisseur. Réservé au
     * rôle ADMIN (SecurityConfig).
     */
    public record HiddenBody(boolean hidden) {
    }

    /**
     * Le client range une demande terminée, ou la ressort. Rien n'est effacé :
     * l'administration continue de voir le dossier.
     */
    @PostMapping("/quote-requests/{id}/hidden")
    public QuoteRequest setQuoteRequestHidden(@PathVariable String id, @RequestBody HiddenBody body) {
        return service.setQuoteRequestHidden(id, body.hidden());
    }

    @PostMapping("/quote-requests/{id}/handle")
    public QuoteRequest handleQuoteRequest(@PathVariable String id) {
        return service.handleQuoteRequest(id);
    }

    public record CloseRequestBody(String motif) {
    }

    /** Clôture sans suite : la demande reste dans l'espace du client. */
    @PostMapping("/quote-requests/{id}/close")
    public QuoteRequest closeQuoteRequest(@PathVariable String id,
                                          @RequestBody(required = false) CloseRequestBody body) {
        return service.closeQuoteRequest(id, body == null ? null : body.motif());
    }

    @PostMapping("/quote-requests/{id}/reject")
    public QuoteRequest rejectQuoteRequest(@PathVariable String id, @RequestBody(required = false) RejectQuoteRequestBody body) {
        return service.rejectQuoteRequest(id, body == null ? null : body.reason());
    }

    /** Devis reçus pour une demande : c'est la vue de comparaison du client. */
    @GetMapping("/quotes/request/{requestId}")
    public List<Quote> quotesByRequest(@PathVariable String requestId) {
        return service.listQuotesByRequest(requestId);
    }

    @GetMapping("/quote-requests/client/{clientId}")
    public List<QuoteRequest> listQuoteRequestsByClient(@PathVariable String clientId) {
        return service.listQuoteRequestsByClient(clientId);
    }

    @GetMapping("/quote-requests/supplier/{supplierId}")
    public List<QuoteRequest> listQuoteRequestsBySupplier(@PathVariable String supplierId) {
        return service.listQuoteRequestsBySupplier(supplierId);
    }

    @GetMapping("/quotes")
    public List<Quote> listQuotes() {
        return service.listVisibleQuotes();
    }

    @GetMapping("/quotes/{id}")
    public Quote getQuote(@PathVariable String id) {
        return service.getQuote(id);
    }

    @PostMapping("/quotes")
    @ResponseStatus(HttpStatus.CREATED)
    public Quote createQuote(@RequestBody CreateQuoteBody body) {
        return service.createQuote(
                body.quoteRequestId(),
                body.supplierId(),
                body.price(),
                body.deliveryTime(),
                body.conditions(),
                body.validUntil());
    }

    @GetMapping("/quotes/supplier/{supplierId}")
    public List<Quote> listQuotesBySupplier(@PathVariable String supplierId) {
        return service.listQuotesBySupplier(supplierId);
    }

    @PostMapping("/quotes/{id}/accept")
    public Quote acceptQuote(@PathVariable String id) {
        return service.acceptQuote(id);
    }

    @PostMapping("/quotes/{id}/reject")
    public Quote rejectQuote(@PathVariable String id) {
        return service.rejectQuote(id);
    }
}
