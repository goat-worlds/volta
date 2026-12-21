package ci.volta.backend.contract;

import ci.volta.backend.messaging.Formats;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.TimeZone;

/**
 * Le contrat PDF d'une réservation ou d'une commande, même charte que les
 * e-mails : logo, titre, prix en grand, l'essentiel en tableau, puis les
 * parties, le paiement, les conditions essentielles et les signatures.
 *
 * <p>Polices standard (Helvetica) : rien à embarquer, accents français pris
 * en charge ; un caractère hors de l'encodage est remplacé plutôt que de
 * faire échouer la génération.
 */
public final class BookingContractPdf {

    static final Color NAVY = new Color(0x0b, 0x1f, 0x3a);
    static final Color ORANGE = new Color(0xf9, 0x8a, 0x07);
    static final Color YELLOW = new Color(0xff, 0xd5, 0x00);
    static final Color MUTED = new Color(0x6f, 0x65, 0x58);
    static final Color BORDER = new Color(0xe8, 0xe1, 0xd5);
    static final Color PAPER = new Color(0xfa, 0xf8, 0xf4);

    private static final float MARGIN = 48;
    private static final float W = PDRectangle.A4.getWidth();
    private static final float H = PDRectangle.A4.getHeight();
    private static final float CONTENT_W = W - 2 * MARGIN;
    private static final float BOTTOM = 56;

    private final PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private final PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

    private PDDocument doc;
    private PDPageContentStream cs;
    private float y;
    private final List<PDPage> pages = new ArrayList<>();

    private BookingContractPdf() {
    }

    public static byte[] render(ContractData d) {
        try {
            return new BookingContractPdf().build(d);
        } catch (IOException e) {
            throw new IllegalStateException("Contrat PDF impossible à générer", e);
        }
    }

    private byte[] build(ContractData d) throws IOException {
        try (PDDocument document = new PDDocument()) {
            this.doc = document;
            PDDocumentInformation info = doc.getDocumentInformation();
            info.setTitle(d.title + " " + d.reference);
            info.setAuthor(d.voltaName);
            info.setSubject(d.subject);
            info.setCreator("VOLTA");
            Calendar cal = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
            cal.setTimeInMillis(d.issuedAt.toEpochMilli());
            info.setCreationDate(cal);

            newPage();
            header(d);
            price(d);
            table(d.details);
            parties(d);
            section("Conditions de paiement");
            paragraph(d.paymentTerms, 10, regular, NAVY);
            section("Conditions essentielles");
            for (String c : d.conditions) bullet(c);
            signatures(d);
            cs.close();
            footers(d);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }

    // ------------------------------------------------------------------ pages

    private void newPage() throws IOException {
        if (cs != null) cs.close();
        PDPage page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        pages.add(page);
        cs = new PDPageContentStream(doc, page);
        y = H - MARGIN;
    }

    private void need(float height) throws IOException {
        if (y - height < BOTTOM) {
            newPage();
        }
    }

    private void footers(ContractData d) throws IOException {
        int n = pages.size();
        for (int i = 0; i < n; i++) {
            try (PDPageContentStream f = new PDPageContentStream(doc, pages.get(i), PDPageContentStream.AppendMode.APPEND, true)) {
                f.setStrokingColor(BORDER);
                f.setLineWidth(0.8f);
                f.moveTo(MARGIN, 44);
                f.lineTo(W - MARGIN, 44);
                f.stroke();
                text(f, regular, 8, MUTED, MARGIN, 32, "05 00 98 13 13  ·  voltaci.com  ·  " + d.reference);
                String p = "Page " + (i + 1) + " / " + n;
                text(f, regular, 8, MUTED, W - MARGIN - width(regular, 8, p), 32, p);
            }
        }
    }

    // ------------------------------------------------------------------ blocs

    private void header(ContractData d) throws IOException {
        float logoH = 0;
        try (InputStream in = BookingContractPdf.class.getResourceAsStream("/contract/logo-volta.jpg")) {
            if (in != null) {
                PDImageXObject logo = PDImageXObject.createFromByteArray(doc, in.readAllBytes(), "logo-volta.jpg");
                float lw = 92;
                logoH = lw * logo.getHeight() / logo.getWidth();
                cs.drawImage(logo, MARGIN, y - logoH, lw, logoH);
            }
        }
        if (logoH == 0) {
            text(cs, bold, 22, NAVY, MARGIN, y - 22, "VOLTA");
            logoH = 26;
        }
        float rx = W - MARGIN;
        String ref = "Réf. " + d.reference;
        String date = Formats.day(d.issuedAt);
        text(cs, bold, 10, NAVY, rx - width(bold, 10, ref), y - 14, ref);
        text(cs, regular, 9, MUTED, rx - width(regular, 9, date), y - 28, date);
        if (d.sourceReference != null) {
            String src = "Dossier " + d.sourceReference;
            text(cs, regular, 9, MUTED, rx - width(regular, 9, src), y - 41, src);
        }
        y -= logoH + 10;
        // Filet orange et jaune.
        cs.setNonStrokingColor(ORANGE);
        cs.addRect(MARGIN, y - 4, CONTENT_W, 4);
        cs.fill();
        cs.setNonStrokingColor(YELLOW);
        cs.addRect(MARGIN, y - 6, CONTENT_W, 2);
        cs.fill();
        y -= 27;
        text(cs, bold, 20, NAVY, MARGIN, y, d.title);
        y -= 8;
    }

    private void price(ContractData d) throws IOException {
        if (d.amount == null) return;
        float boxH = 54;
        y -= 8;
        cs.setNonStrokingColor(PAPER);
        cs.addRect(MARGIN, y - boxH, CONTENT_W, boxH);
        cs.fill();
        cs.setNonStrokingColor(ORANGE);
        cs.addRect(MARGIN, y - boxH, 4, boxH);
        cs.fill();
        String amount = Formats.money(d.amount);
        text(cs, regular, 9, MUTED, MARGIN + 16, y - 16, "PRIX TOTAL");
        text(cs, bold, 22, ORANGE, MARGIN + 16, y - 40, amount);
        if (d.amountNote != null) {
            float nx = MARGIN + 16 + width(bold, 22, amount) + 14;
            float ny = y - 30;
            for (String l : wrap(d.amountNote, regular, 9, W - MARGIN - 12 - nx)) {
                text(cs, regular, 9, MUTED, nx, ny, l);
                ny -= 11;
            }
        }
        y -= boxH + 10;
    }

    private void table(List<ContractData.Line> rows) throws IOException {
        float labelW = 150;
        for (ContractData.Line r : rows) {
            List<String> lines = wrap(r.value(), bold, 10, CONTENT_W - labelW - 8);
            float rowH = 6 + lines.size() * 12.5f + 3;
            need(rowH);
            float top = y;
            text(cs, regular, 9.5f, MUTED, MARGIN, top - 13, r.label());
            float ly = top - 13;
            for (String l : lines) {
                text(cs, bold, 10, NAVY, MARGIN + labelW, ly, l);
                ly -= 12.5f;
            }
            y = top - rowH;
            cs.setStrokingColor(BORDER);
            cs.setLineWidth(0.6f);
            cs.moveTo(MARGIN, y);
            cs.lineTo(W - MARGIN, y);
            cs.stroke();
        }
        y -= 6;
    }

    private void parties(ContractData d) throws IOException {
        float colW = (CONTENT_W - 16) / 2;
        List<String> client = new ArrayList<>();
        add(client, d.clientCompany);
        add(client, d.clientName);
        add(client, blank(d.clientRccm) ? null : "RCCM " + d.clientRccm);
        add(client, d.clientPhone);
        add(client, d.clientEmail);
        add(client, d.clientCity);
        List<String> volta = new ArrayList<>();
        add(volta, d.voltaName);
        add(volta, blank(d.voltaRccm) ? null : "RCCM " + d.voltaRccm);
        add(volta, blank(d.voltaNcc) ? null : "NCC " + d.voltaNcc);
        add(volta, blank(d.voltaRepresentative) ? null : "Représentée par " + d.voltaRepresentative);
        add(volta, d.voltaPhone);
        add(volta, d.voltaEmail);

        List<String> cl = wrapAll(client, colW - 20);
        List<String> vl = wrapAll(volta, colW - 20);
        float boxH = 28 + Math.max(cl.size(), vl.size()) * 12f + 4;
        need(boxH + 34);
        section("Parties");
        box(MARGIN, colW, boxH, "LE CLIENT", cl);
        box(MARGIN + colW + 16, colW, boxH, "VOLTA", vl);
        y -= boxH + 4;
    }

    private void box(float x, float w, float h, String title, List<String> lines) throws IOException {
        cs.setStrokingColor(BORDER);
        cs.setLineWidth(0.8f);
        cs.addRect(x, y - h, w, h);
        cs.stroke();
        text(cs, bold, 8.5f, ORANGE, x + 10, y - 16, title);
        float ly = y - 32;
        boolean first = true;
        for (String l : lines) {
            text(cs, first ? bold : regular, 10, NAVY, x + 10, ly, l);
            ly -= 12f;
            first = false;
        }
    }

    private void signatures(ContractData d) throws IOException {
        // Les cadres portent leur propre titre : pas d'intertitre en plus.
        float h = 62;
        need(h + 14);
        y -= 12;
        float colW = (CONTENT_W - 16) / 2;
        String[][] cols = {
                {"Le Client", blank(d.clientCompany) ? d.clientName : d.clientCompany, d.clientSignature},
                {"Pour VOLTA", d.voltaName, d.voltaSignature}};
        for (int i = 0; i < 2; i++) {
            float x = MARGIN + i * (colW + 16);
            cs.setStrokingColor(BORDER);
            cs.setLineWidth(0.8f);
            cs.addRect(x, y - h, colW, h);
            cs.stroke();
            text(cs, bold, 9, NAVY, x + 10, y - 16, cols[i][0]);
            if (cols[i][1] != null) text(cs, regular, 9, MUTED, x + 10, y - 29, clip(cols[i][1], colW - 20));
            if (cols[i][2] != null) {
                // Signature électronique : la mention tient sur deux lignes.
                String sig = cols[i][2];
                int cut = sig.indexOf(" — ");
                String l1 = cut > 0 ? sig.substring(0, cut) : sig;
                String l2 = cut > 0 ? sig.substring(cut + 3) : null;
                text(cs, bold, 8, NAVY, x + 10, y - h + 22, clip(l1, colW - 20));
                if (l2 != null) text(cs, regular, 7, MUTED, x + 10, y - h + 11, clip(l2, colW - 20));
            } else {
                text(cs, regular, 8, MUTED, x + 10, y - h + 12, "Date, nom et signature");
            }
        }
        y -= h + 8;
    }

    // ------------------------------------------------------------------ texte

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private void section(String title) throws IOException {
        need(40);
        y -= 13;
        text(cs, bold, 12, NAVY, MARGIN, y, title);
        y -= 7;
    }

    private void paragraph(String s, float size, PDFont font, Color color) throws IOException {
        if (blank(s)) return;
        for (String l : wrap(s, font, size, CONTENT_W)) {
            need(size + 4);
            y -= size + 3;
            text(cs, font, size, color, MARGIN, y, l);
        }
        y -= 4;
    }

    private void bullet(String s) throws IOException {
        List<String> lines = wrap(s, regular, 9.5f, CONTENT_W - 14);
        need(lines.size() * 12.5f + 4);
        boolean first = true;
        for (String l : lines) {
            y -= 12.5f;
            if (first) {
                cs.setNonStrokingColor(ORANGE);
                cs.addRect(MARGIN + 2, y + 2.5f, 3.5f, 3.5f);
                cs.fill();
            }
            text(cs, regular, 9.5f, NAVY, MARGIN + 14, y, l);
            first = false;
        }
        y -= 3;
    }

    private static void add(List<String> out, String v) {
        if (!blank(v)) out.add(v.trim());
    }

    private List<String> wrapAll(List<String> in, float w) throws IOException {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < in.size(); i++) out.addAll(wrap(in.get(i), i == 0 ? bold : regular, 10, w));
        return out;
    }

    private String clip(String s, float w) throws IOException {
        String t = safe(s, regular);
        while (t.length() > 2 && width(regular, 9, t) > w) t = t.substring(0, t.length() - 2) + "…";
        return t;
    }

    private List<String> wrap(String s, PDFont font, float size, float maxW) throws IOException {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        for (String para : safe(s, font).split("\n")) {
            StringBuilder line = new StringBuilder();
            for (String word : para.split(" ")) {
                String candidate = line.isEmpty() ? word : line + " " + word;
                if (width(font, size, candidate) <= maxW) {
                    line.setLength(0);
                    line.append(candidate);
                    continue;
                }
                if (!line.isEmpty()) out.add(line.toString());
                // Mot plus long que la ligne : coupé.
                String w = word;
                while (w.length() > 1 && width(font, size, w) > maxW) {
                    int cut = w.length() - 1;
                    while (cut > 1 && width(font, size, w.substring(0, cut)) > maxW) cut--;
                    out.add(w.substring(0, cut));
                    w = w.substring(cut);
                }
                line.setLength(0);
                line.append(w);
            }
            out.add(line.toString());
        }
        return out;
    }

    private float width(PDFont font, float size, String s) throws IOException {
        return font.getStringWidth(safe(s, font)) / 1000 * size;
    }

    /** Remplace ce que l'encodage de la police ne sait pas écrire. */
    static String safe(String s, PDFont font) {
        if (s == null) return "";
        String t = s.replace(' ', ' ').replace(' ', ' ').replace(' ', ' ')
                .replace('‑', '-').replace('–', '-').replace('→', '>');
        StringBuilder b = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); ) {
            int cp = t.codePointAt(i);
            String ch = new String(Character.toChars(cp));
            try {
                font.encode(ch);
                b.append(ch);
            } catch (Exception e) {
                b.append('?');
            }
            i += Character.charCount(cp);
        }
        return b.toString();
    }

    private void text(PDPageContentStream s, PDFont font, float size, Color color, float x, float yy, String txt)
            throws IOException {
        s.beginText();
        s.setFont(font, size);
        s.setNonStrokingColor(color);
        s.newLineAtOffset(x, yy);
        s.showText(safe(txt, font));
        s.endText();
    }
}
