package rw.lexora.common.api;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** The LEXORA shield and the header block (shield beside the firm's name and address lines) shared by every PDF. */
public final class PdfBrand {
    private static final String LOGO = "/brand/lexora-shield.png";
    private static final byte[] LOGO_BYTES = load();

    private PdfBrand() {}

    private static byte[] load() {
        try (InputStream in = PdfBrand.class.getResourceAsStream(LOGO)) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            return null;
        }
    }

    /** The shield scaled to the given height in points, or null when the picture is not on the class path. */
    public static Image logo(float height) {
        if (LOGO_BYTES == null) return null;
        try {
            Image image = Image.getInstance(LOGO_BYTES);
            image.scaleToFit(height * 10, height);
            return image;
        } catch (IOException | DocumentException e) {
            return null;
        }
    }

    /**
     * Adds the header: the shield on the left, then the name in {@code nameFont} and each line in {@code lineFont}.
     * Without the picture the text is written on its own, as before.
     */
    public static void header(Document doc, String name, List<String> lines, Font nameFont, Font lineFont, float logoHeight)
            throws DocumentException {
        Image logo = logo(logoHeight);
        Paragraph text = new Paragraph(name, nameFont);
        for (String line : lines) text.add(new Paragraph(line, lineFont));
        if (logo == null) {
            doc.add(text);
            return;
        }
        float logoWidth = logo.getScaledWidth();
        PdfPTable table = new PdfPTable(new float[] {logoWidth + 12, 100});
        table.setWidthPercentage(100);
        PdfPCell shield = new PdfPCell(logo, false);
        shield.setBorder(Rectangle.NO_BORDER);
        shield.setPaddingRight(12);
        PdfPCell words = new PdfPCell();
        words.setBorder(Rectangle.NO_BORDER);
        words.setVerticalAlignment(Element.ALIGN_MIDDLE);
        words.addElement(text);
        table.addCell(shield);
        table.addCell(words);
        table.setSpacingAfter(4);
        doc.add(table);
    }
}
