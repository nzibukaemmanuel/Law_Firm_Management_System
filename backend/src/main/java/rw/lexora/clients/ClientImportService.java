package rw.lexora.clients;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import rw.lexora.audit.AuditService;
import rw.lexora.clients.ClientDtos.ClientRequest;
import rw.lexora.clients.ClientDtos.DuplicateCandidate;
import rw.lexora.common.api.ApiException;

/**
 * Controlled Excel import of clients. Always run as a dry run first. Existing clients are never overwritten:
 * suspected duplicates (against the database or earlier rows of the same file) are skipped and reported.
 * Cell values are read as plain text only; formulas are never evaluated.
 */
@Service
public class ClientImportService {
    static final int MAX_ROWS = 1000;
    static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final List<String> HEADERS = List.of("Type", "First name", "Last name", "National ID",
            "Company name", "Registration number", "Email", "Phone", "City", "Country");

    public record RowResult(int row, String outcome, String displayName, String reference, String message) {}

    public record ImportReport(boolean dryRun, int total, int imported, int duplicates, int errors,
                               List<RowResult> rows) {}

    private final ClientService clients;
    private final DuplicateDetector duplicates;
    private final AuditService audit;

    public ClientImportService(ClientService clients, DuplicateDetector duplicates, AuditService audit) {
        this.clients = clients;
        this.duplicates = duplicates;
        this.audit = audit;
    }

    public byte[] template() {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Clients");
            Row head = sheet.createRow(0);
            CellStyle bold = wb.createCellStyle();
            Font font = wb.createFont();
            font.setBold(true);
            bold.setFont(font);
            for (int i = 0; i < HEADERS.size(); i++) {
                Cell c = head.createCell(i);
                c.setCellValue(HEADERS.get(i));
                c.setCellStyle(bold);
                sheet.setColumnWidth(i, 6000);
            }
            Row ex1 = sheet.createRow(1);
            String[] sample1 = {"INDIVIDUAL", "Example", "Person", "", "", "", "example@example.rw", "+250780000000", "Kigali", "Rwanda"};
            Row ex2 = sheet.createRow(2);
            String[] sample2 = {"CORPORATE", "", "", "", "Example Company Ltd", "REG-000000", "info@example.rw", "+250780000001", "Kigali", "Rwanda"};
            for (int i = 0; i < sample1.length; i++) {
                ex1.createCell(i).setCellValue(sample1[i]);
                ex2.createCell(i).setCellValue(sample2[i]);
            }
            Sheet help = wb.createSheet("Instructions");
            String[] lines = {
                    "Delete the two example rows before importing.",
                    "Type must be INDIVIDUAL or CORPORATE.",
                    "INDIVIDUAL needs First name and Last name; CORPORATE needs Company name.",
                    "Maximum " + MAX_ROWS + " rows per file. Existing clients are never overwritten.",
                    "Always run the dry run first and review the report."};
            for (int i = 0; i < lines.length; i++) help.createRow(i).createCell(0).setCellValue(lines[i]);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "TEMPLATE_ERROR", "Could not build the template");
        }
    }

    public ImportReport run(MultipartFile file, boolean dryRun) {
        byte[] bytes = read(file);
        List<RowResult> results = new ArrayList<>();
        Set<String> seenInFile = new HashSet<>();
        int imported = 0;
        int dup = 0;
        int err = 0;
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = wb.getSheetAt(0);
            checkHeader(sheet.getRow(0));
            DataFormatter fmt = new DataFormatter();
            int last = sheet.getLastRowNum();
            if (last > MAX_ROWS) {
                throw ApiException.badRequest("TOO_MANY_ROWS", "At most " + MAX_ROWS + " rows can be imported at once");
            }
            for (int r = 1; r <= last; r++) {
                Row row = sheet.getRow(r);
                if (row == null || isEmpty(row, fmt)) continue;
                RowResult res = processRow(r + 1, row, fmt, dryRun, seenInFile);
                results.add(res);
                switch (res.outcome()) {
                    case "IMPORTED", "WOULD_IMPORT" -> imported++;
                    case "DUPLICATE" -> dup++;
                    default -> err++;
                }
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof ApiException ae) throw ae;
            throw ApiException.badRequest("INVALID_WORKBOOK", "The file could not be read as an Excel workbook");
        }
        audit.record(dryRun ? "CLIENT_IMPORT_DRY_RUN" : "CLIENT_IMPORT", "CLIENT", "import",
                Map.of("rows", results.size(), "imported", imported, "duplicates", dup, "errors", err));
        return new ImportReport(dryRun, results.size(), imported, dup, err, results);
    }

    private RowResult processRow(int rowNo, Row row, DataFormatter fmt, boolean dryRun, Set<String> seen) {
        String type = cell(row, 0, fmt).toUpperCase();
        ClientType ct;
        try {
            ct = ClientType.valueOf(type);
        } catch (IllegalArgumentException e) {
            return new RowResult(rowNo, "ERROR", null, null, "Type must be INDIVIDUAL or CORPORATE");
        }
        String first = cell(row, 1, fmt);
        String last = cell(row, 2, fmt);
        String company = cell(row, 4, fmt);
        String display = ct == ClientType.INDIVIDUAL ? (first + " " + last).trim() : company;
        if (ct == ClientType.INDIVIDUAL && (first.isEmpty() || last.isEmpty())) {
            return new RowResult(rowNo, "ERROR", display, null, "First and last name are required for an individual");
        }
        if (ct == ClientType.CORPORATE && company.isEmpty()) {
            return new RowResult(rowNo, "ERROR", display, null, "Company name is required for a corporate client");
        }
        String email = cell(row, 6, fmt);
        if (!email.isEmpty() && !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            return new RowResult(rowNo, "ERROR", display, null, "Email is not valid");
        }
        String phone = cell(row, 7, fmt);
        if (!phone.isEmpty() && !phone.matches("^[+0-9 ()\\-]{7,30}$")) {
            return new RowResult(rowNo, "ERROR", display, null, "Phone number is not valid");
        }
        String nid = cell(row, 3, fmt);
        String reg = cell(row, 5, fmt);

        String fileKey = String.join("|", Arrays.asList(nid.toLowerCase(), reg.toLowerCase(), email.toLowerCase(),
                display.toLowerCase()));
        String idKey = !nid.isEmpty() ? "n:" + nid.toLowerCase() : !reg.isEmpty() ? "r:" + reg.toLowerCase() : null;
        if (!seen.add(fileKey) || (idKey != null && !seen.add(idKey))) {
            return new RowResult(rowNo, "DUPLICATE", display, null, "Duplicate of an earlier row in this file");
        }
        List<DuplicateCandidate> existing = duplicates.find(display, blank(nid), blank(reg), blank(email),
                blank(phone), null);
        if (!existing.isEmpty()) {
            DuplicateCandidate d = existing.get(0);
            return new RowResult(rowNo, "DUPLICATE", display, d.reference(),
                    "Skipped: possible duplicate of " + d.reference() + " (" + String.join(", ", d.reasons()) + ")");
        }
        if (dryRun) return new RowResult(rowNo, "WOULD_IMPORT", display, null, "Valid");

        ClientRequest req = new ClientRequest(ct, blank(first), blank(last), blank(nid), null, blank(company),
                blank(reg), blank(email), blank(phone), null, blank(cell(row, 8, fmt)), blank(cell(row, 9, fmt)),
                ClientStatus.ACTIVE, null);
        try {
            var created = clients.create(req, false);
            return new RowResult(rowNo, "IMPORTED", created.displayName(), created.reference(), "Imported");
        } catch (ApiException e) {
            String outcome = "DUPLICATE_SUSPECTED".equals(e.code()) ? "DUPLICATE" : "ERROR";
            return new RowResult(rowNo, outcome, display, null, e.getMessage());
        }
    }

    private byte[] read(MultipartFile file) {
        if (file == null || file.isEmpty()) throw ApiException.badRequest("FILE_REQUIRED", "An Excel file is required");
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".xlsx")) throw ApiException.badRequest("FILE_TYPE_NOT_ALLOWED", "Only .xlsx files are accepted");
        if (file.getSize() > MAX_BYTES) {
            throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE", "The file may be at most 5 MB");
        }
        try {
            byte[] b = file.getBytes();
            if (b.length < 4 || b[0] != 'P' || b[1] != 'K') {
                throw ApiException.badRequest("FILE_CONTENT_MISMATCH", "The file is not a valid .xlsx workbook");
            }
            return b;
        } catch (IOException e) {
            throw ApiException.badRequest("FILE_UNREADABLE", "The file could not be read");
        }
    }

    private static void checkHeader(Row head) {
        if (head == null) throw ApiException.badRequest("INVALID_TEMPLATE", "The first row must contain the column headers");
        DataFormatter fmt = new DataFormatter();
        for (int i = 0; i < HEADERS.size(); i++) {
            if (!HEADERS.get(i).equalsIgnoreCase(cell(head, i, fmt))) {
                throw ApiException.badRequest("INVALID_TEMPLATE",
                        "Column " + (i + 1) + " must be '" + HEADERS.get(i) + "'. Download the template and use it as is.");
            }
        }
    }

    private static boolean isEmpty(Row row, DataFormatter fmt) {
        for (int i = 0; i < HEADERS.size(); i++) if (!cell(row, i, fmt).isEmpty()) return false;
        return true;
    }

    /** Text value of a cell, never evaluating formulas. */
    private static String cell(Row row, int idx, DataFormatter fmt) {
        Cell c = row.getCell(idx);
        if (c == null) return "";
        if (c.getCellType() == CellType.FORMULA) return "";
        return fmt.formatCellValue(c).trim();
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
