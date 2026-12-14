package rw.lexora.reports;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.reports.ReportService.Report;
import rw.lexora.reports.ReportService.Section;

@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {
    private final ReportService service;
    private final AuditService audit;

    public ReportController(ReportService service, AuditService audit) {
        this.service = service;
        this.audit = audit;
    }

    @GetMapping("/operations")
    @PreAuthorize("hasAuthority('REPORT_OPERATIONS')")
    public ApiResponse<Report> operations() { return ApiResponse.ok(service.operations()); }

    @GetMapping("/finance")
    @PreAuthorize("hasAuthority('REPORT_FINANCE')")
    public ApiResponse<Report> finance() { return ApiResponse.ok(service.finance()); }

    @GetMapping("/staff")
    @PreAuthorize("hasAuthority('REPORT_STAFF')")
    public ApiResponse<Report> staff() { return ApiResponse.ok(service.staff()); }

    @GetMapping("/operations.csv")
    @PreAuthorize("hasAuthority('REPORT_OPERATIONS')")
    public ResponseEntity<byte[]> operationsCsv() { return csv("operations", service.operations()); }

    @GetMapping("/finance.csv")
    @PreAuthorize("hasAuthority('REPORT_FINANCE')")
    public ResponseEntity<byte[]> financeCsv() { return csv("finance", service.finance()); }

    @GetMapping("/staff.csv")
    @PreAuthorize("hasAuthority('REPORT_STAFF')")
    public ResponseEntity<byte[]> staffCsv() { return csv("staff", service.staff()); }

    private ResponseEntity<byte[]> csv(String name, Report r) {
        audit.record("REPORT_EXPORTED", "REPORT", name, null);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name + "-report.csv").build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(toCsv(r).getBytes(StandardCharsets.UTF_8));
    }

    static String toCsv(Report r) {
        StringBuilder sb = new StringBuilder();
        for (Section s : r.sections()) {
            sb.append(cell(s.heading())).append("\r\n").append(String.join(",", s.columns().stream().map(ReportController::cell).toList())).append("\r\n");
            for (var p : s.rows()) sb.append(cell(p.label())).append(',').append(p.a()).append(',').append(p.b()).append("\r\n");
            sb.append("\r\n");
        }
        return sb.toString();
    }

    /** Quotes the value and neutralises spreadsheet formulas (CSV injection) by prefixing a quote character. */
    static String cell(String v) {
        String s = v == null ? "" : v;
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return '"' + s.replace("\"", "\"\"") + '"';
    }
}
