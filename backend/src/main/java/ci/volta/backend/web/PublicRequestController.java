package ci.volta.backend.web;

import ci.volta.backend.service.PublicRequestService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Demandes des parcours publics : location, achat libre, technicien, offre
 * d'engin, catalogue, GOLD, accompagnement, candidature technique.
 *
 * Trois publics, trois familles de routes, comme Volta Market :
 *   - le dépôt et le suivi (/public/requests) sont ouverts à tous — on
 *     candidate ou on demande sans compte ;
 *   - la console (/admin/requests) est réservée à l'équipe VOLTA, qui
 *     qualifie et fait avancer chaque dossier.
 *
 * Les règles de rôle sont dans SecurityConfig ; le contrôle d'accès (secret de
 * suivi, rôle ADMIN) est vérifié dans PublicRequestService.
 */
@RestController
@RequestMapping("/api")
public class PublicRequestController {

    private final PublicRequestService service;

    public PublicRequestController(PublicRequestService service) {
        this.service = service;
    }

    // --- Dépôt et suivi publics ---

    @PostMapping("/public/requests")
    @ResponseStatus(HttpStatus.CREATED)
    public PublicRequestService.CreateRequestReceipt create(@RequestBody PublicRequestService.CreateRequestInput body) {
        return service.createRequest(body);
    }

    @GetMapping("/public/requests/track/{reference}")
    public PublicRequestService.PublicRequestTracking track(@PathVariable String reference,
                                                            @RequestParam(required = false) String token) {
        return service.track(reference, token);
    }

    /** Les demandes du compte connecté — son espace, pas la console. */
    @GetMapping("/requests/mine")
    public List<PublicRequestService.MyRequestView> mine() {
        return service.listMine();
    }

    // --- Les trois décisions de VOLTA, et leurs suites ---

    public record TransmitBody(String supplierId, String note) {
    }

    public record NoteBody(String note) {
    }

    /** Écarter n'est pas refermer : la raison est portée par l'appelant. */
    public record CloseBody(String note, Boolean refus) {
    }

    public record ProposeBody(Long amount, String note, String detail) {
    }

    public record RespondBody(boolean accepted, String motif) {
    }

    @PostMapping("/admin/requests/{id}/transmit")
    public PublicRequestService.AdminView transmit(@PathVariable String id,
                                                   @RequestBody TransmitBody body) {
        return service.transmit(id, body == null ? null : body.supplierId(),
                body == null ? null : body.note());
    }

    @PostMapping("/admin/requests/{id}/handle")
    public PublicRequestService.AdminView handle(@PathVariable String id,
                                                 @RequestBody(required = false) NoteBody body) {
        return service.handle(id, body == null ? null : body.note());
    }

    /** Commande au prix catalogue : VOLTA l'accepte telle quelle, sans toucher au prix. */
    @PostMapping("/admin/requests/{id}/accept-order")
    public PublicRequestService.AdminView acceptOrder(@PathVariable String id,
                                                      @RequestBody(required = false) NoteBody body) {
        return service.acceptOrder(id, body == null ? null : body.note(), false);
    }

    /** VOLTA reprend une commande transmise au fournisseur qui n'a pas encore répondu. */
    @PostMapping("/admin/requests/{id}/take-back")
    public PublicRequestService.AdminView takeBack(@PathVariable String id,
                                                   @RequestBody(required = false) NoteBody body) {
        return service.acceptOrder(id, body == null ? null : body.note(), true);
    }

    public record SignBody(boolean accepte) {
    }

    /** Le client signe son bon de commande : la case « J'accepte » cochée vaut signature. */
    @PostMapping("/requests/{id}/sign-order")
    public PublicRequestService.MyRequestView signOrder(@PathVariable String id, @RequestBody SignBody body,
                                                        jakarta.servlet.http.HttpServletRequest http) {
        return service.signOrder(id, body != null && body.accepte(),
                ci.volta.backend.security.PublicRateLimitFilter.clientIp(http));
    }

    /** Commande au prix catalogue transmise au fournisseur propriétaire de l'engin. */
    @PostMapping("/admin/requests/{id}/transmit-order")
    public PublicRequestService.AdminView transmitOrder(@PathVariable String id,
                                                        @RequestBody(required = false) NoteBody body) {
        return service.transmitOrder(id, body == null ? null : body.note());
    }

    /** Le fournisseur confirme ou refuse la commande transmise ; le prix ne change pas. */
    @PostMapping("/supplier/requests/{id}/order-response")
    public PublicRequestService.AdminView supplierRespond(@PathVariable String id, @RequestBody RespondBody body) {
        return service.supplierRespond(id, body.accepted(), body.motif());
    }

    public record ModeBody(String mode) {
    }

    @PostMapping("/admin/equipment/{id}/management-mode")
    public ci.volta.backend.model.Equipment setManagementMode(@PathVariable String id, @RequestBody ModeBody body) {
        return service.setManagementMode(id, body == null ? null : body.mode());
    }

    @PostMapping("/admin/requests/{id}/close")
    public PublicRequestService.AdminView close(@PathVariable String id,
                                                @RequestBody(required = false) CloseBody body) {
        return service.close(id, body == null ? null : body.note(), body != null && Boolean.TRUE.equals(body.refus()));
    }

    /**
     * Chiffrer : l'administration qui a pris en charge, ou le fournisseur à
     * qui la demande a été transmise. Le service tranche entre les deux.
     */
    @PostMapping("/requests/{id}/propose")
    public PublicRequestService.AdminView propose(@PathVariable String id,
                                                  @RequestBody ProposeBody body) {
        return service.propose(id, body == null ? null : body.amount(),
                body == null ? null : body.note(), body == null ? null : body.detail());
    }

    /** Démarrer la prestation, puis la clore. */
    @PostMapping("/requests/{id}/start")
    public PublicRequestService.AdminView start(@PathVariable String id) {
        return service.setMission(id, false);
    }

    @PostMapping("/requests/{id}/complete")
    public PublicRequestService.AdminView complete(@PathVariable String id) {
        return service.setMission(id, true);
    }

    /** La réponse du client à la proposition : il accepte ou il refuse. */
    @PostMapping("/requests/{id}/response")
    public PublicRequestService.MyRequestView respond(@PathVariable String id,
                                                      @RequestBody RespondBody body) {
        return service.respond(id, body != null && body.accepted(),
                body == null ? null : body.motif());
    }

    /** Le client passe commande sur la proposition qu'il a acceptée. */
    @PostMapping("/requests/{id}/order")
    public PublicRequestService.MyRequestView order(@PathVariable String id) {
        return service.order(id);
    }

    /** Le bon de commande en PDF : le client de la demande ou l'administration. */
    @GetMapping("/requests/{id}/bon-de-commande")
    public org.springframework.http.ResponseEntity<byte[]> orderForm(@PathVariable String id) {
        ci.volta.backend.contract.ContractService.Pdf pdf = service.orderForm(id);
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        org.springframework.http.ContentDisposition.attachment()
                                .filename(pdf.fileName(), java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .header(org.springframework.http.HttpHeaders.CACHE_CONTROL, "no-store")
                .body(pdf.bytes());
    }

    /** Ce que le fournisseur connecté s'est vu transmettre. */
    @GetMapping("/supplier/requests")
    public List<PublicRequestService.AdminView> forSupplier() {
        return service.listForSupplier();
    }

    // --- Preuves de réalisation ---

    /**
     * L'état des pièces d'un dossier : ce qui est versé, ce qui manque.
     *
     * Lu par l'administration, le prestataire désigné et le client du dossier.
     * Le service tranche ensuite ; la règle d'accès ne peut pas le faire, elle
     * ne sait pas à qui appartient le dossier.
     */
    @GetMapping("/requests/{id}/proofs")
    public PublicRequestService.ProofStatus proofs(@PathVariable String id) {
        return service.proofsOf(id);
    }

    @PostMapping("/requests/{id}/proofs")
    public PublicRequestService.ProofStatus addProof(@PathVariable String id,
                                                     @RequestBody PublicRequestService.ProofInput body) {
        return service.addProof(id, body);
    }

    /** Le fichier, servi en pièce jointe pour être ouvert, pas deviné. */
    @GetMapping("/requests/proofs/{proofId}/file")
    public ResponseEntity<ByteArrayResource> proofFile(@PathVariable String proofId) {
        PublicRequestService.DownloadedFile f = service.downloadProof(proofId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(f.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + f.originalName().replace("\"", "") + "\"")
                .body(new ByteArrayResource(f.bytes()));
    }

    // --- Console d'administration ---

    @GetMapping("/admin/requests")
    public List<PublicRequestService.AdminView> list() {
        return service.listAll();
    }

    @GetMapping("/admin/requests/{id}")
    public PublicRequestService.RequestDetail detail(@PathVariable String id) {
        return service.get(id);
    }

    public record StatusInput(String status, String notes) {
    }

    public record MeetingInput(String meetingAt, String meetingNote) {
    }

    public record OrientationInput(String orientation, String note) {
    }

    public record SelectInput(String note) {
    }

    /**
     * VOLTA retient le dossier : un geste, et il atteint l'étape où le travail
     * commence vraiment. Les mêmes transitions que « statut », enchaînées.
     */
    @PostMapping("/admin/requests/{id}/select")
    public PublicRequestService.AdvanceResult select(@PathVariable String id,
                                                      @RequestBody(required = false) SelectInput body) {
        return service.select(id, body == null ? null : body.note());
    }

    /**
     * Décision du responsable académie après les rencontres : équipe
     * technique, stage, ou réseau de consultants externes.
     */
    @PostMapping("/admin/requests/{id}/orientation")
    public PublicRequestService.AdminView setOrientation(@PathVariable String id,
                                                         @RequestBody OrientationInput body) {
        return service.setOrientation(id, body.orientation(), body.note());
    }

    /**
     * VOLTA fixe la rencontre. Le candidat la lit ensuite avec sa référence,
     * sur la page de suivi : c'est la seule information qu'il attend.
     */
    @PostMapping("/admin/requests/{id}/meeting")
    public PublicRequestService.AdminView scheduleMeeting(@PathVariable String id,
                                                          @RequestBody MeetingInput body) {
        return service.scheduleMeeting(id, body.meetingAt(), body.meetingNote());
    }

    @PostMapping("/admin/requests/{id}/status")
    public PublicRequestService.AdvanceResult advance(@PathVariable String id, @RequestBody StatusInput body) {
        return service.advance(id, body == null ? null : body.status(), body == null ? null : body.notes());
    }

    @GetMapping("/admin/requests/{id}/attachments/{attachmentId}")
    public ResponseEntity<ByteArrayResource> download(@PathVariable String id, @PathVariable String attachmentId) {
        PublicRequestService.DownloadedFile file = service.downloadAttachment(id, attachmentId);
        String contentType = file.contentType() == null || file.contentType().isBlank()
                ? "application/octet-stream" : file.contentType();
        String safeName = file.originalName() == null ? "piece-jointe" : file.originalName().replace("\"", "");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeName + "\"")
                .body(new ByteArrayResource(file.bytes()));
    }
}
