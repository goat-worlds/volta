package ci.volta.backend.contract;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Ce que dit un contrat, indépendamment de la façon dont il s'imprime.
 *
 * Rempli par {@link ContractService} à partir d'une demande, d'une réservation
 * ou d'une commande ; rendu par {@link BookingContractPdf}.
 */
public final class ContractData {

    public record Line(String label, String value) {
    }

    /** « Contrat de location », « Contrat de vente »… */
    public String title;
    public String reference;
    public String sourceReference;
    public Instant issuedAt;

    // Le client.
    public String clientName;
    public String clientCompany;
    public String clientPhone;
    public String clientEmail;
    public String clientCity;
    public String clientRccm;

    // VOLTA.
    public String voltaName;
    public String voltaRccm;
    public String voltaNcc;
    public String voltaRepresentative;
    public String voltaPhone;
    public String voltaEmail;

    /** L'objet : engin, service ou pièce. */
    public String subject;
    public final List<Line> details = new ArrayList<>();

    /** Mentions de signature électronique ; nulles = cadre à signer à la main. */
    public String clientSignature;
    public String voltaSignature;

    public Long amount;
    public String amountNote;
    public String paymentTerms;
    public final List<String> conditions = new ArrayList<>();

    public ContractData detail(String label, String value) {
        if (value != null && !value.isBlank()) details.add(new Line(label, value.trim()));
        return this;
    }
}
