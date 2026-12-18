package rw.lexora.common.api;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** A plain landscape table as a PDF, in the firm's colours: the PDF twin of {@link CsvFile}. */
public final class TablePdf {
    private static final Color NAVY = new Color(0x14, 0x2C, 0x43);
    private static final Color SOFT = new Color(0xF5, 0xF6, 0xF8);
    private static final Color GOLD = new Color(0xC3, 0xA3, 0x6A);

    private TablePdf() {}

    public static byte[] build(String title, String note, List<String> headers, List<List<String>> rows) throws IOException {
        try (var out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4.rotate(), 30, 30, 40, 40);
            PdfWriter.getInstance(doc, out);
            doc.addTitle("LEXORA - " + title);
            doc.addCreator("LEXORA");
            doc.open();
            PdfBrand.header(doc, "LEXORA", List.of("Law Firm Management System"), FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12, NAVY),
                    FontFactory.getFont(FontFactory.HELVETICA, 8, Color.GRAY), 34);
            doc.add(new Paragraph(title, FontFactory.getFont(FontFactory.HELVETICA_BOLD, 18, NAVY)));
            Paragraph meta = new Paragraph("Generated " + OffsetDateTime.now().format(DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm"))
                    + (note == null || note.isBlank() ? "" : ". " + note), FontFactory.getFont(FontFactory.HELVETICA, 9, Color.GRAY));
            meta.setSpacingAfter(10);
            doc.add(meta);
            Font head = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, Color.WHITE);
            Font body = FontFactory.getFont(FontFactory.HELVETICA, 8, NAVY);
            PdfPTable table = new PdfPTable(headers.size());
            table.setWidthPercentage(100);
            table.setHeaderRows(1);
            for (String h : headers) table.addCell(cell(h, head, NAVY));
            int n = 0;
            for (var r : rows) {
                Color bg = n++ % 2 == 0 ? Color.WHITE : SOFT;
                for (int i = 0; i < headers.size(); i++) table.addCell(cell(i < r.size() ? r.get(i) : "", body, bg));
            }
            if (rows.isEmpty()) {
                PdfPCell empty = cell("Nothing matches.", body, Color.WHITE);
                empty.setColspan(headers.size());
                table.addCell(empty);
            }
            doc.add(table);
            doc.close();
            return out.toByteArray();
        } catch (DocumentException e) {
            throw new IOException("Could not build the PDF", e);
        }
    }

    private static PdfPCell cell(String text, Font font, Color background) {
        PdfPCell c = new PdfPCell(new Phrase(text == null ? "" : text, font));
        c.setHorizontalAlignment(Element.ALIGN_LEFT);
        c.setBackgroundColor(background);
        c.setPadding(4);
        c.setBorderColor(new Color(0xE2, 0xE5, 0xEA));
        return c;
    }

    public static ResponseEntity<byte[]> download(String filename, byte[] pdf) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }
}
