package rw.lexora.reports;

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
import java.text.NumberFormat;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import rw.lexora.reports.ReportService.Report;
import rw.lexora.reports.ReportService.Section;

/**
 * Excel and PDF versions of a report, laid out like the on-screen tables: one block per section, the label column on the
 * left, one or two figures on the right. Money is whole francs, staff hours are stored as hours x 100, everything else is a count.
 */
final class ReportExporter {
    private static final Color NAVY = new Color(0x14, 0x2C, 0x43);
    private static final Color SOFT = new Color(0xF5, 0xF6, 0xF8);

    private ReportExporter() {}

    /** How a figure in a given column is shown. */
    enum Kind { COUNT, MONEY, HOURS }

    static Kind kindOf(String report, String column) {
        if ("finance".equals(report)) return "Invoices".equals(column) || "Entries".equals(column) || "Payments".equals(column) ? Kind.COUNT : Kind.MONEY;
        if ("staff".equals(report)) return Kind.HOURS;
        return Kind.COUNT;
    }

    /** Only columns that have a heading are shown; a few tables have a single figure. */
    private static List<Integer> figureColumns(Section s) {
        List<Integer> cols = new ArrayList<>();
        for (int i = 1; i < s.columns().size(); i++) if (s.columns().get(i) != null && !s.columns().get(i).isBlank()) cols.add(i);
        return cols;
    }

    private static long figure(ReportService.Point p, int col) { return col == 1 ? p.a() : p.b(); }

    static byte[] xlsx(String name, Report report) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            DataFormat fmt = wb.createDataFormat();
            var headFont = wb.createFont();
            headFont.setBold(true);
            headFont.setColor(IndexedColors.WHITE.getIndex());
            CellStyle head = wb.createCellStyle();
            head.setFont(headFont);
            head.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            head.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            CellStyle headRight = wb.createCellStyle();
            headRight.cloneStyleFrom(head);
            headRight.setAlignment(HorizontalAlignment.RIGHT);
            var titleFont = wb.createFont();
            titleFont.setBold(true);
            titleFont.setFontHeightInPoints((short) 14);
            CellStyle title = wb.createCellStyle();
            title.setFont(titleFont);
            CellStyle heading = wb.createCellStyle();
            var hf = wb.createFont();
            hf.setBold(true);
            heading.setFont(hf);
            CellStyle count = number(wb, fmt, "#,##0");
            CellStyle money = number(wb, fmt, "#,##0");
            CellStyle hours = number(wb, fmt, "#,##0.00");

            Sheet sheet = wb.createSheet(sheetName(report.title()));
            int r = 0;
            Row t = sheet.createRow(r++);
            Cell tc = t.createCell(0);
            tc.setCellValue("LEXORA - " + report.title());
            tc.setCellStyle(title);
            sheet.createRow(r++).createCell(0).setCellValue("Generated " + stamp());
            if ("finance".equals(name)) sheet.createRow(r++).createCell(0).setCellValue("Amounts are in Rwandan francs (RWF).");
            r++;
            for (Section s : report.sections()) {
                Cell h = sheet.createRow(r++).createCell(0);
                h.setCellValue(s.heading());
                h.setCellStyle(heading);
                List<Integer> cols = figureColumns(s);
                Row hr = sheet.createRow(r++);
                Cell c0 = hr.createCell(0);
                c0.setCellValue(s.columns().get(0));
                c0.setCellStyle(head);
                for (int i = 0; i < cols.size(); i++) {
                    Cell c = hr.createCell(i + 1);
                    c.setCellValue(s.columns().get(cols.get(i)));
                    c.setCellStyle(headRight);
                }
                for (var p : s.rows()) {
                    Row row = sheet.createRow(r++);
                    row.createCell(0).setCellValue(p.label()); // always written as text, never evaluated as a formula
                    for (int i = 0; i < cols.size(); i++) {
                        Kind k = kindOf(name, s.columns().get(cols.get(i)));
                        Cell c = row.createCell(i + 1);
                        long v = figure(p, cols.get(i));
                        c.setCellValue(k == Kind.HOURS ? v / 100.0 : (double) v);
                        c.setCellStyle(k == Kind.MONEY ? money : k == Kind.HOURS ? hours : count);
                    }
                }
                r++;
            }
            sheet.setColumnWidth(0, 46 * 256);
            for (int i = 1; i <= 3; i++) sheet.setColumnWidth(i, 22 * 256);
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static CellStyle number(XSSFWorkbook wb, DataFormat fmt, String pattern) {
        CellStyle s = wb.createCellStyle();
        s.setDataFormat(fmt.getFormat(pattern));
        s.setAlignment(HorizontalAlignment.RIGHT);
        s.setBorderBottom(BorderStyle.HAIR);
        return s;
    }

    static byte[] pdf(String name, Report report) throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 40, 40, 48, 48);
            PdfWriter.getInstance(doc, out);
            doc.addTitle("LEXORA - " + report.title());
            doc.addCreator("LEXORA");
            doc.open();
            Font title = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 18, NAVY);
            Font small = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.GRAY);
            Font head = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
            Font heading = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12, NAVY);
            Font body = FontFactory.getFont(FontFactory.HELVETICA, 10, NAVY);
            doc.add(new Paragraph("LEXORA", FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, new Color(0xC3, 0xA3, 0x6A))));
            doc.add(new Paragraph(report.title(), title));
            String note = "Generated " + stamp() + ("finance".equals(name) ? ". Amounts are in Rwandan francs (RWF)." : ".");
            Paragraph meta = new Paragraph(note, small);
            meta.setSpacingAfter(12);
            doc.add(meta);
            NumberFormat grouped = NumberFormat.getIntegerInstance(Locale.ENGLISH);
            for (Section s : report.sections()) {
                Paragraph h = new Paragraph(s.heading(), heading);
                h.setSpacingBefore(10);
                h.setSpacingAfter(4);
                h.setKeepTogether(true);
                doc.add(h);
                List<Integer> cols = figureColumns(s);
                float[] widths = new float[cols.size() + 1];
                widths[0] = 3f;
                for (int i = 1; i < widths.length; i++) widths[i] = 1.2f;
                PdfPTable table = new PdfPTable(widths);
                table.setWidthPercentage(100);
                table.setHeaderRows(1);
                table.addCell(cell(s.columns().get(0), head, Element.ALIGN_LEFT, NAVY));
                for (int c : cols) table.addCell(cell(s.columns().get(c), head, Element.ALIGN_RIGHT, NAVY));
                int n = 0;
                for (var p : s.rows()) {
                    Color bg = n++ % 2 == 0 ? Color.WHITE : SOFT;
                    table.addCell(cell(p.label(), body, Element.ALIGN_LEFT, bg));
                    for (int c : cols) {
                        Kind k = kindOf(name, s.columns().get(c));
                        long v = figure(p, c);
                        String text = k == Kind.HOURS ? String.format(Locale.ENGLISH, "%.2f", v / 100.0) : grouped.format(v);
                        table.addCell(cell(text, body, Element.ALIGN_RIGHT, bg));
                    }
                }
                if (s.rows().isEmpty()) {
                    PdfPCell empty = cell("No data yet.", small, Element.ALIGN_LEFT, Color.WHITE);
                    empty.setColspan(cols.size() + 1);
                    table.addCell(empty);
                }
                doc.add(table);
            }
            doc.close();
            return out.toByteArray();
        } catch (DocumentException e) {
            throw new IOException("Could not build the PDF", e);
        }
    }

    private static PdfPCell cell(String text, Font font, int align, Color background) {
        PdfPCell c = new PdfPCell(new Phrase(text == null ? "" : text, font));
        c.setHorizontalAlignment(align);
        c.setBackgroundColor(background);
        c.setPadding(5);
        c.setBorderColor(new Color(0xE2, 0xE5, 0xEA));
        return c;
    }

    private static String stamp() {
        return OffsetDateTime.now().format(DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm"));
    }

    /** Sheet names are limited to 31 characters and cannot contain a few punctuation marks. */
    private static String sheetName(String title) {
        String s = title.replaceAll("[\\\\/?*\\[\\]:]", " ").trim();
        return s.length() > 31 ? s.substring(0, 31) : s;
    }
}
