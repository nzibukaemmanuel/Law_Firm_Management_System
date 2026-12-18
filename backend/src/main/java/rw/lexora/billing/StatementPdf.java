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
import java.util.List;
import java.util.Locale;

/** A client's account statement: what was billed, what was paid and what is still owed. Whole Rwandan francs. */
final class StatementPdf {
    private static final Color NAVY = new Color(0x14, 0x2C, 0x43);
    private static final Color GOLD = new Color(0xC3, 0xA3, 0x6A);
    private static final Color SOFT = new Color(0xF5, 0xF6, 0xF8);

    /** paid is the cash the firm kept (received less refunded); credited and withheld settle part of the invoice without cash. */
    record InvoiceLine(String number, String matter, LocalDate issuedOn, LocalDate dueDate, String status, long total, long credited,
                       long paid, long withheld, long balance) {}

    record PaymentLine(LocalDate paidOn, String invoiceNumber, String method, String reference, long amount, long withheld, String certificate) {}

    record RefundLine(LocalDate refundedOn, String invoiceNumber, String method, String reference, long amount) {}

    private StatementPdf() {}

    static byte[] render(rw.lexora.firm.FirmProfile firm, String clientName, String clientReference, LocalDate from, LocalDate to, LocalDate asAt,
                         List<InvoiceLine> invoices, List<PaymentLine> payments, List<RefundLine> refunds) throws IOException {
        NumberFormat n = NumberFormat.getIntegerInstance(Locale.ENGLISH);
        Font brand = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, GOLD);
        Font title = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 20, NAVY);
        Font small = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.GRAY);
        Font head = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
        Font body = FontFactory.getFont(FontFactory.HELVETICA, 9, NAVY);
        Font bold = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, NAVY);
        long billed = invoices.stream().mapToLong(InvoiceLine::total).sum();
        long credits = invoices.stream().mapToLong(InvoiceLine::credited).sum();
        long paid = invoices.stream().mapToLong(InvoiceLine::paid).sum();
        long withheld = invoices.stream().mapToLong(InvoiceLine::withheld).sum();
        long owed = invoices.stream().mapToLong(InvoiceLine::balance).sum();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 40, 40, 48, 48);
            PdfWriter.getInstance(doc, out);
            doc.addTitle("Account statement " + clientReference);
            doc.addCreator(firm.name());
            doc.open();
            doc.add(new Paragraph(firm.name(), brand));
            for (String line : firm.lines()) doc.add(new Paragraph(line, small));
            doc.add(new Paragraph("Account statement", title));
            Paragraph meta = new Paragraph(clientName + " (" + clientReference + ")\nInvoices issued " + from + " to " + to
                    + ". Amounts as at " + asAt + ".", small);
            meta.setSpacingAfter(10);
            doc.add(meta);

            PdfPTable inv = new PdfPTable(new float[] {2f, 1.8f, 1.5f, 1.5f, 1.5f, 1.3f, 1.5f, 1.3f, 1.5f});
            inv.setWidthPercentage(100);
            inv.setHeaderRows(1);
            for (String h : new String[] {"Invoice", "Matter", "Issued", "Due", "Total", "Credits", "Paid", "Tax withheld", "Balance"}) {
                inv.addCell(cell(h, head, h.equals("Invoice") || h.equals("Matter") || h.equals("Issued") || h.equals("Due") ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT, NAVY));
            }
            int row = 0;
            for (InvoiceLine l : invoices) {
                Color bg = row++ % 2 == 0 ? Color.WHITE : SOFT;
                inv.addCell(cell(l.number(), body, Element.ALIGN_LEFT, bg));
                inv.addCell(cell(l.matter(), body, Element.ALIGN_LEFT, bg));
                inv.addCell(cell(String.valueOf(l.issuedOn()), body, Element.ALIGN_LEFT, bg));
                inv.addCell(cell(l.dueDate() == null ? "-" : l.dueDate().toString(), body, Element.ALIGN_LEFT, bg));
                inv.addCell(cell(n.format(l.total()), body, Element.ALIGN_RIGHT, bg));
                inv.addCell(cell(l.credited() == 0 ? "-" : n.format(l.credited()), body, Element.ALIGN_RIGHT, bg));
                inv.addCell(cell(n.format(l.paid()), body, Element.ALIGN_RIGHT, bg));
                inv.addCell(cell(l.withheld() == 0 ? "-" : n.format(l.withheld()), body, Element.ALIGN_RIGHT, bg));
                inv.addCell(cell(n.format(l.balance()), body, Element.ALIGN_RIGHT, bg));
            }
            if (invoices.isEmpty()) {
                PdfPCell none = cell("No invoices were issued in this period.", body, Element.ALIGN_LEFT, Color.WHITE);
                none.setColspan(9);
                inv.addCell(none);
            }
            doc.add(inv);

            PdfPTable totals = new PdfPTable(new float[] {3f, 2f});
            totals.setHorizontalAlignment(Element.ALIGN_RIGHT);
            totals.setWidthPercentage(45);
            totals.setSpacingBefore(12);
            total(totals, "Billed", billed, n, body);
            if (credits > 0) total(totals, "Credit notes", credits, n, body);
            total(totals, "Paid", paid, n, body);
            if (withheld > 0) total(totals, "Tax withheld", withheld, n, body);
            total(totals, "Amount owed", owed, n, bold);
            doc.add(totals);

            if (!payments.isEmpty()) {
                Paragraph h = new Paragraph("Payments received", bold);
                h.setSpacingBefore(14);
                h.setSpacingAfter(4);
                doc.add(h);
                for (PaymentLine p : payments) {
                    doc.add(new Paragraph(p.paidOn() + "  " + p.invoiceNumber() + "  " + p.method().replace('_', ' ')
                            + (p.reference() == null || p.reference().isBlank() ? "" : " " + p.reference()) + "  RWF " + n.format(p.amount())
                            + (p.withheld() > 0 ? "  + RWF " + n.format(p.withheld()) + " tax withheld" + (p.certificate() == null ? "" : " (certificate " + p.certificate() + ")") : ""), body));
                }
            }
            if (!refunds.isEmpty()) {
                Paragraph h = new Paragraph("Refunds paid back to you", bold);
                h.setSpacingBefore(14);
                h.setSpacingAfter(4);
                doc.add(h);
                for (RefundLine r : refunds) {
                    doc.add(new Paragraph(r.refundedOn() + "  " + r.invoiceNumber() + "  " + r.method().replace('_', ' ')
                            + (r.reference() == null || r.reference().isBlank() ? "" : " " + r.reference()) + "  RWF " + n.format(r.amount()), body));
                }
            }
            Paragraph foot = new Paragraph("Amounts are in Rwandan francs (RWF). For each invoice: total, less credit notes, less what you paid (after any refund) and tax withheld, is the balance. "
                    + "If something looks wrong, please contact your lawyer.", small);
            foot.setSpacingBefore(18);
            doc.add(foot);
            doc.close();
            return out.toByteArray();
        }
    }

    private static void total(PdfPTable t, String label, long value, NumberFormat n, Font f) {
        t.addCell(plain(label, f, Element.ALIGN_LEFT));
        t.addCell(plain("RWF " + n.format(value), f, Element.ALIGN_RIGHT));
    }

    private static PdfPCell cell(String text, Font f, int align, Color bg) {
        PdfPCell c = new PdfPCell(new Phrase(text == null ? "" : text, f));
        c.setHorizontalAlignment(align);
        c.setBackgroundColor(bg);
        c.setPadding(4);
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
