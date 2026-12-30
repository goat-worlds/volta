package ci.volta.backend.web;

import ci.volta.backend.contract.ContractService;
import ci.volta.backend.model.BookingContract;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** Contrats PDF des marchés conclus : liste et téléchargement, côté client et côté console. */
@RestController
@RequestMapping("/api")
public class ContractController {

    private final ContractService contracts;

    public ContractController(ContractService contracts) {
        this.contracts = contracts;
    }

    @GetMapping("/me/contracts")
    public List<BookingContract> mine() {
        return contracts.mine();
    }

    @GetMapping("/contracts/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable String id) {
        return fichier(contracts.download(id));
    }

    /** L'expression du besoin d'un achat Volta Market : son acheteur ou l'administration. */
    @GetMapping("/market/requests/{id}/expression-du-besoin")
    public ResponseEntity<byte[]> besoinMarket(@PathVariable String id) {
        return fichier(contracts.downloadPurchaseNeed(id));
    }

    private static ResponseEntity<byte[]> fichier(ContractService.Pdf pdf) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(pdf.fileName(), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(pdf.bytes());
    }

    @GetMapping("/admin/contracts")
    public List<BookingContract> all() {
        return contracts.all();
    }

    /** Crée le contrat s'il manque (et l'envoie) ; avec {@code resend=true}, le renvoie par e-mail. */
    @PostMapping("/admin/contracts/{type}/{sourceId}")
    public BookingContract ensure(@PathVariable String type, @PathVariable String sourceId,
                                  @RequestParam(defaultValue = "false") boolean resend) {
        return contracts.ensure(type, sourceId, resend);
    }
}
