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
import java.util.Locale;
import rw.lexora.billing.BillingDtos.InvoiceDetail;
import rw.lexora.firm.FirmProfile;
import rw.lexora.billing.BillingDtos.Item;
import rw.lexora.billing.BillingDtos.Payment;

/** A printable copy of an issued invoice. Money is whole Rwandan francs. */
final class InvoicePdf {
    private static final Color NAVY = new Color(0x14, 0x2C, 0x43);
    private static final Color GOLD = new Color(0xC3, 0xA3, 0x6A);
    private static final Color SOFT = new Color(0xF5, 0xF6, 0xF8);

    private InvoicePdf() {}

    static byte[] render(InvoiceDetail d, FirmProfile firm) throws IOException {
        var s = d.summary();
        NumberFormat n = NumberFormat.getIntegerInstance(Locale.ENGLISH);
        Font brand = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, GOLD);
        Font title = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 20, NAVY);
        Font small = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.GRAY);
        Font head = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
        Font body = FontFactory.getFont(FontFactory.HELVETICA, 10, NAVY);
        Font bold = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, NAVY);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 40, 40, 48, 48);
            PdfWriter.getInstance(doc, out);
            doc.addTitle("Invoice " + s.invoiceNumber());
            doc.addCreator(firm.name());
            doc.open();
            doc.add(new Paragraph(firm.name(), brand));
            for (String line : firm.lines()) doc.add(new Paragraph(line, small));
            doc.add(new Paragraph("Invoice " + s.invoiceNumber(), title));
            String status = "VOID".equals(s.status()) ? "VOID" : s.status().replace('_', ' ');
            Paragraph meta = new Paragraph("Status: " + status, small);
            meta.setSpacingAfter(10);
            doc.add(meta);
            doc.add(new Paragraph("Billed to: " + s.clientName(), bold));
            if (s.matterReference() != null) doc.add(new Paragraph("Matter: " + s.matterReference(), body));
            doc.add(new Paragraph("Issued: " + (s.issuedOn() == null ? "-" : s.issuedOn()) + "    Due: " + (s.dueDate() == null ? "-" : s.dueDate()), body));
            if ("VOID".equals(s.status()) && d.voidReason() != null) doc.add(new Paragraph("Voided: " + d.voidReason(), body));

            PdfPTable items = new PdfPTable(new float[] {5f, 1f, 1.8f, 1.8f});
            items.setWidthPercentage(100);
            items.setSpacingBefore(14);
            items.setHeaderRows(1);
            items.addCell(cell("Description", head, Element.ALIGN_LEFT, NAVY));
            items.addCell(cell("Qty", head, Element.ALIGN_RIGHT, NAVY));
            items.addCell(cell("Unit price", head, Element.ALIGN_RIGHT, NAVY));
            items.addCell(cell("Amount", head, Element.ALIGN_RIGHT, NAVY));
            int row = 0;
            for (Item it : d.items()) {
                Color bg = row++ % 2 == 0 ? Color.WHITE : SOFT;
                items.addCell(cell(it.description(), body, Element.ALIGN_LEFT, bg));
                items.addCell(cell(it.quantity().stripTrailingZeros().toPlainString(), body, Element.ALIGN_RIGHT, bg));
                items.addCell(cell(n.format(it.unitAmount()), body, Element.ALIGN_RIGHT, bg));
                items.addCell(cell(n.format(it.amount()), body, Element.ALIGN_RIGHT, bg));
            }
            doc.add(items);

            PdfPTable totals = new PdfPTable(new float[] {3f, 2f});
            totals.setHorizontalAlignment(Element.ALIGN_RIGHT);
            totals.setWidthPercentage(45);
            totals.setSpacingBefore(12);
            total(totals, "Subtotal", d.subtotal(), n, body);
            total(totals, "Tax (" + d.taxRate().stripTrailingZeros().toPlainString() + "%)", d.taxAmount(), n, body);
            total(totals, "Total", s.total(), n, bold);
            if (d.creditedAmount() > 0) total(totals, "Credit notes", -d.creditedAmount(), n, body);
            total(totals, "Paid", s.paidAmount(), n, body);
            if (d.withheldAmount() > 0) total(totals, "Tax withheld", d.withheldAmount(), n, body);
            if (d.refundedAmount() > 0) total(totals, "Refunded", -d.refundedAmount(), n, body);
            total(totals, "Balance due", s.balance(), n, bold);
            doc.add(totals);

            if (!d.payments().isEmpty()) {
                Paragraph h = new Paragraph("Payments received", bold);
                h.setSpacingBefore(14);
                h.setSpacingAfter(4);
                doc.add(h);
                for (Payment p : d.payments()) {
                    doc.add(new Paragraph(p.paidOn() + "  " + p.method().replace('_', ' ') + (p.reference() == null || p.reference().isBlank() ? "" : " " + p.reference())
                            + "  RWF " + n.format(p.amount()), body));
                }
            }
            Paragraph foot = new Paragraph("Amounts are in Rwandan francs (RWF).", small);
            foot.setSpacingBefore(18);
            doc.add(foot);
            doc.close();
            return out.toByteArray();
        }
    }

    private static void total(PdfPTable t, String label, long value, NumberFormat n, Font f) {
        t.addCell(plain(label, f, Element.ALIGN_LEFT));
        t.addCell(plain((value < 0 ? "- " : "") + "RWF " + n.format(Math.abs(value)), f, Element.ALIGN_RIGHT));
    }

    private static PdfPCell cell(String text, Font f, int align, Color bg) {
        PdfPCell c = new PdfPCell(new Phrase(text == null ? "" : text, f));
        c.setHorizontalAlignment(align);
        c.setBackgroundColor(bg);
        c.setPadding(5);
        c.setBorderColor(new Color(0xE5, 0xE7, 0xEB));
        return c;
    }

    private static PdfPCell plain(String text, Font f, int align) {
        PdfPCell c = new PdfPCell(new Phrase(text, f));
        c.setHorizontalAlignment(align);
        c.setBorder(0);
        c.setPadding(3);
        return c;
    }
}
