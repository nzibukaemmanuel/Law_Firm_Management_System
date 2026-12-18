package rw.lexora.billing;

import com.lowagie.text.Document;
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
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.Locale;
import rw.lexora.firm.FirmProfile;

/** Proof that the firm received a payment. Money is whole Rwandan francs. */
final class ReceiptPdf {
    private static final Color NAVY = new Color(0x14, 0x2C, 0x43);
    private static final Color GOLD = new Color(0xC3, 0xA3, 0x6A);

    /** What the receipt says. balanceNow is what the invoice still owes today, not at the time of payment. */
    record Receipt(String number, LocalDate paidOn, String method, String reference, long amount, long withheld, String certificate,
                   String invoiceNumber, long invoiceTotal, long balanceNow, String clientName, String clientReference, String recordedBy) {}

    private ReceiptPdf() {}

    static byte[] render(Receipt r, FirmProfile firm) throws IOException {
        NumberFormat n = NumberFormat.getIntegerInstance(Locale.ENGLISH);
        Font brand = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, GOLD);
        Font title = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 20, NAVY);
        Font small = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.GRAY);
        Font body = FontFactory.getFont(FontFactory.HELVETICA, 10, NAVY);
        Font bold = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, NAVY);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 40, 40, 48, 48);
            PdfWriter.getInstance(doc, out);
            doc.addTitle("Receipt " + r.number());
            doc.addCreator(firm.name());
            doc.open();
            doc.add(new Paragraph(firm.name(), brand));
            for (String line : firm.lines()) doc.add(new Paragraph(line, small));
            Paragraph head = new Paragraph("Payment receipt", title);
            head.setSpacingBefore(8);
            doc.add(head);
            Paragraph meta = new Paragraph("Receipt " + r.number() + "  -  received " + r.paidOn(), bold);
            meta.setSpacingAfter(10);
            doc.add(meta);

            PdfPTable t = new PdfPTable(new float[] {2f, 4f});
            t.setWidthPercentage(100);
            row(t, "Received from", r.clientName() + " (" + r.clientReference() + ")", body, bold);
            row(t, "For invoice", r.invoiceNumber() + " (total RWF " + n.format(r.invoiceTotal()) + ")", body, bold);
            row(t, "Method", r.method().replace('_', ' '), body, bold);
            if (r.reference() != null && !r.reference().isBlank()) row(t, "Reference", r.reference(), body, bold);
            row(t, "Amount received", "RWF " + n.format(r.amount()), body, bold);
            if (r.withheld() > 0) {
                row(t, "Tax withheld", "RWF " + n.format(r.withheld()) + (r.certificate() == null ? "" : " (certificate " + r.certificate() + ")"), body, bold);
            }
            row(t, "Still to pay on the invoice today", "RWF " + n.format(r.balanceNow()), body, bold);
            row(t, "Recorded by", r.recordedBy(), body, bold);
            doc.add(t);

            Paragraph foot = new Paragraph("Thank you. This receipt confirms the payment above was recorded by " + firm.name()
                    + ". If something looks wrong, please contact your lawyer.", small);
            foot.setSpacingBefore(18);
            doc.add(foot);
            doc.close();
            return out.toByteArray();
        }
    }

    private static void row(PdfPTable t, String label, String value, Font body, Font bold) {
        t.addCell(cell(label, body));
        t.addCell(cell(value, bold));
    }

    private static PdfPCell cell(String text, Font f) {
        PdfPCell c = new PdfPCell(new Phrase(text == null ? "" : text, f));
        c.setHorizontalAlignment(Element.ALIGN_LEFT);
        c.setPadding(6);
        c.setBorderColor(new Color(0xE5, 0xE7, 0xEB));
        return c;
    }
}
