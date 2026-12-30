package ci.volta.backend.previews;

import ci.volta.backend.contract.BookingContractPdf;
import ci.volta.backend.contract.ContractData;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.File;

import static org.assertj.core.api.Assertions.assertThat;

class ContratSignatureTest {

    @Test
    @DisplayName("Le contrat se signe « VOLTA by Génie Select », et son pied de page porte « Cel : » devant le numéro")
    void signatureEtPiedDePage() throws Exception {
        ContractData d = PreviewsGenerator.exemple();
        d.aSigner = true;
        try (var pdf = Loader.loadPDF(BookingContractPdf.render(d))) {
            String texte = new PDFTextStripper().getText(pdf);
            assertThat(texte.substring(texte.indexOf("Pour VOLTA")))
                    .contains("VOLTA by Génie Select");
            assertThat(texte).contains("Cel : 05 00 98 13 13").doesNotContain("Génie Select Digital");
            ImageIO.write(new PDFRenderer(pdf).renderImageWithDPI(pdf.getNumberOfPages() - 1, 80), "png",
                    new File("target/contrat-signature.png"));
        }
    }
}
