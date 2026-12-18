package rw.lexora.reports;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import rw.lexora.audit.AuditService;
import rw.lexora.billing.InvoiceService;
import rw.lexora.clients.ClientService;
import rw.lexora.common.api.CsvFile;
import rw.lexora.common.api.TablePdf;
import rw.lexora.matters.MatterDtos.MatterSearchCriteria;
import rw.lexora.matters.MatterService;

/**
 * Spreadsheet (CSV) and PDF downloads of the lists staff already see, with the same filters and the same access rules
 * as the list itself (a lawyer still only gets the matters they are assigned to). The newest 5000 rows at most
 * (2000 for a PDF, which is meant to be read). Each download is recorded with a count, never with the content.
 */
@RestController
@RequestMapping("/api/v1/exports")
public class ListExportController {
    static final int MAX_ROWS = 5000;
    static final int MAX_PDF_ROWS = 2000;
    private static final int STEP = 100;

    private record Table(String entity, String file, String title, String note, List<String> head, List<List<String>> rows) {}

    private final ClientService clients;
    private final MatterService matters;
    private final InvoiceService invoices;
    private final AuditService audit;

    public ListExportController(ClientService clients, MatterService matters, InvoiceService invoices, AuditService audit) {
        this.clients = clients;
        this.matters = matters;
        this.invoices = invoices;
        this.audit = audit;
    }

    private static String s(Object o) { return o == null ? "" : o.toString(); }

    private ResponseEntity<byte[]> csv(Table t) {
        audit.record("LIST_EXPORTED", t.entity(), null, Map.of("rows", t.rows().size(), "format", "csv"));
        return CsvFile.download(t.file() + ".csv", CsvFile.build(t.head(), t.rows()));
    }

    private ResponseEntity<byte[]> pdf(Table t) throws IOException {
        audit.record("LIST_EXPORTED", t.entity(), null, Map.of("rows", t.rows().size(), "format", "pdf"));
        return TablePdf.download(t.file() + ".pdf", TablePdf.build(t.title(), t.note(), t.head(), t.rows()));
    }

    private static String note(List<List<String>> rows, int cap) {
        return rows.size() >= cap ? "Showing the newest " + cap + " matching rows." : rows.size() + " row(s).";
    }

    // ---- clients -------------------------------------------------------------------------------------------

    private Table clientTable(String q, String type, String status, int cap) {
        var rows = new ArrayList<List<String>>();
        for (int p = 0; rows.size() < cap; p++) {
            var page = clients.search(q, type, status, p, STEP);
            page.forEach(c -> rows.add(List.of(s(c.reference()), s(c.displayName()), s(c.type()), s(c.status()), s(c.email()), s(c.phone()), s(c.city()), s(c.createdAt()))));
            if (!page.hasNext()) break;
        }
        var capped = cap(rows, cap);
        return new Table("CLIENT", "clients", "Clients", note(capped, cap),
                List.of("Reference", "Name", "Type", "Status", "Email", "Phone", "City", "Created (UTC)"), capped);
    }

    @GetMapping("/clients.csv")
    @PreAuthorize("hasAuthority('CLIENT_READ')")
    public ResponseEntity<byte[]> clientsCsv(@RequestParam(required = false) String q, @RequestParam(required = false) String type,
                                             @RequestParam(required = false) String status) {
        return csv(clientTable(q, type, status, MAX_ROWS));
    }

    @GetMapping("/clients.pdf")
    @PreAuthorize("hasAuthority('CLIENT_READ')")
    public ResponseEntity<byte[]> clientsPdf(@RequestParam(required = false) String q, @RequestParam(required = false) String type,
                                             @RequestParam(required = false) String status) throws IOException {
        return pdf(clientTable(q, type, status, MAX_PDF_ROWS));
    }

    // ---- matters -------------------------------------------------------------------------------------------

    private Table matterTable(MatterSearchCriteria crit, int cap) {
        var rows = new ArrayList<List<String>>();
        for (int p = 0; rows.size() < cap; p++) {
            var page = matters.search(crit, p, STEP);
            page.forEach(m -> rows.add(List.of(s(m.reference()), s(m.title()), s(m.clientName()), s(m.category() == null ? null : m.category().name()),
                    s(m.leadLawyer()), s(m.status()), s(m.priority()), s(m.court()), s(m.openedOn()), s(m.updatedAt()))));
            if (!page.hasNext()) break;
        }
        var capped = cap(rows, cap);
        return new Table("MATTER", "matters", "Matters", note(capped, cap),
                List.of("Reference", "Title", "Client", "Category", "Lead lawyer", "Status", "Priority", "Court", "Opened", "Updated (UTC)"), capped);
    }

    @GetMapping("/matters.csv")
    @PreAuthorize("hasAnyAuthority('MATTER_READ','MATTER_READ_ALL')")
    public ResponseEntity<byte[]> mattersCsv(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
                                             @RequestParam(required = false) String category, @RequestParam(required = false) String priority,
                                             @RequestParam(required = false) String client, @RequestParam(required = false) String lead) {
        return csv(matterTable(new MatterSearchCriteria(q, status, category, priority, client, lead), MAX_ROWS));
    }

    @GetMapping("/matters.pdf")
    @PreAuthorize("hasAnyAuthority('MATTER_READ','MATTER_READ_ALL')")
    public ResponseEntity<byte[]> mattersPdf(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
                                             @RequestParam(required = false) String category, @RequestParam(required = false) String priority,
                                             @RequestParam(required = false) String client, @RequestParam(required = false) String lead) throws IOException {
        return pdf(matterTable(new MatterSearchCriteria(q, status, category, priority, client, lead), MAX_PDF_ROWS));
    }

    // ---- invoices ------------------------------------------------------------------------------------------

    private Table invoiceTable(String status, UUID matterId, String q, int cap) {
        String st = status == null || status.isBlank() ? null : status.toUpperCase();
        var rows = new ArrayList<List<String>>();
        for (int p = 0; rows.size() < cap; p++) {
            var page = invoices.page(st, matterId, q, p, STEP);
            page.items().forEach(i -> rows.add(List.of(s(i.invoiceNumber()), s(i.clientName()), s(i.matterReference()), s(i.status()),
                    s(i.total()), s(i.paidAmount()), s(i.balance()), s(i.issuedOn()), s(i.dueDate()), i.overdue() ? "Yes" : "No")));
            if (page.items().size() < STEP || (long) (p + 1) * STEP >= page.totalElements()) break;
        }
        var capped = cap(rows, cap);
        return new Table("INVOICE", "invoices", "Invoices", "Amounts are in Rwandan francs (RWF). " + note(capped, cap),
                List.of("Invoice", "Client", "Matter", "Status", "Total (RWF)", "Paid (RWF)", "Balance (RWF)", "Issued", "Due", "Overdue"), capped);
    }

    @GetMapping("/invoices.csv")
    @PreAuthorize("hasAuthority('BILLING_READ')")
    public ResponseEntity<byte[]> invoicesCsv(@RequestParam(required = false) String status, @RequestParam(required = false) UUID matterId,
                                              @RequestParam(required = false) String q) {
        return csv(invoiceTable(status, matterId, q, MAX_ROWS));
    }

    @GetMapping("/invoices.pdf")
    @PreAuthorize("hasAuthority('BILLING_READ')")
    public ResponseEntity<byte[]> invoicesPdf(@RequestParam(required = false) String status, @RequestParam(required = false) UUID matterId,
                                              @RequestParam(required = false) String q) throws IOException {
        return pdf(invoiceTable(status, matterId, q, MAX_PDF_ROWS));
    }

    private static List<List<String>> cap(List<List<String>> rows, int cap) {
        return rows.size() > cap ? new ArrayList<>(rows.subList(0, cap)) : rows;
    }
}
