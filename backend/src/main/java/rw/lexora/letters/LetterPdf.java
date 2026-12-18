package rw.lexora.letters;

import com.lowagie.text.Document;
import rw.lexora.common.api.PdfBrand;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/** A letter on the firm's letterhead as a PDF: firm lines at the top, then the text, paragraphs split on blank lines. */
public final class LetterPdf {
    private static final Color NAVY = new Color(0x14, 0x2C, 0x43);
    private static final Color GOLD = new Color(0xC3, 0xA3, 0x6A);

    private LetterPdf() {}

    public static byte[] build(String title, List<String> letterhead, String text) throws IOException {
        try (var out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 60, 60, 54, 54);
            PdfWriter.getInstance(doc, out);
            doc.addTitle(title);
            doc.addCreator("LEXORA");
            doc.open();
            Font name = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, NAVY);
            Font small = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.GRAY);
            if (letterhead.isEmpty()) {
                PdfBrand.header(doc, "LEXORA", List.of(), name, small, 44);
            } else {
                PdfBrand.header(doc, letterhead.get(0), letterhead.subList(1, letterhead.size()), name, small, 44);
            }
            Paragraph rule = new Paragraph(" ", FontFactory.getFont(FontFactory.HELVETICA, 4, GOLD));
            rule.setSpacingAfter(14);
            doc.add(rule);
            Font body = FontFactory.getFont(FontFactory.HELVETICA, 11, Color.BLACK);
            for (String block : text.replace("\r\n", "\n").split("\n\\s*\n")) {
                if (block.isBlank()) continue;
                Paragraph p = new Paragraph(block.strip(), body);
                p.setLeading(15);
                p.setSpacingAfter(10);
                doc.add(p);
            }
            doc.close();
            return out.toByteArray();
        }
    }
}
