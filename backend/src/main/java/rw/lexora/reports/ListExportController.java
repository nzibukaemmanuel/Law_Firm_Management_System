package rw.lexora.reports;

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
import rw.lexora.matters.MatterDtos.MatterSearchCriteria;
import rw.lexora.matters.MatterService;

/**
 * Spreadsheet downloads of the lists staff already see, with the same filters and the same access rules as the
 * list itself (a lawyer still only gets the matters they are assigned to). The newest 5000 rows at most.
 * Each download is recorded with a count, never with the content.
 */
@RestController
@RequestMapping("/api/v1/exports")
public class ListExportController {
    static final int MAX_ROWS = 5000;
    private static final int STEP = 100;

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

    private ResponseEntity<byte[]> done(String name, String entity, List<String> head, List<List<String>> rows) {
        audit.record("LIST_EXPORTED", entity, null, Map.of("rows", rows.size()));
        return CsvFile.download(name + ".csv", CsvFile.build(head, rows));
    }

    @GetMapping("/clients.csv")
    @PreAuthorize("hasAuthority('CLIENT_READ')")
    public ResponseEntity<byte[]> clients(@RequestParam(required = false) String q, @RequestParam(required = false) String type,
                                          @RequestParam(required = false) String status) {
        var rows = new ArrayList<List<String>>();
        for (int p = 0; rows.size() < MAX_ROWS; p++) {
            var page = clients.search(q, type, status, p, STEP);
            page.forEach(c -> rows.add(List.of(s(c.reference()), s(c.displayName()), s(c.type()), s(c.status()), s(c.email()), s(c.phone()), s(c.city()), s(c.createdAt()))));
            if (!page.hasNext()) break;
        }
        return done("clients", "CLIENT", List.of("Reference", "Name", "Type", "Status", "Email", "Phone", "City", "Created (UTC)"), cap(rows));
    }

    @GetMapping("/matters.csv")
    @PreAuthorize("hasAnyAuthority('MATTER_READ','MATTER_READ_ALL')")
    public ResponseEntity<byte[]> matters(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
                                          @RequestParam(required = false) String category, @RequestParam(required = false) String priority,
                                          @RequestParam(required = false) String client, @RequestParam(required = false) String lead) {
        var crit = new MatterSearchCriteria(q, status, category, priority, client, lead);
        var rows = new ArrayList<List<String>>();
        for (int p = 0; rows.size() < MAX_ROWS; p++) {
            var page = matters.search(crit, p, STEP);
            page.forEach(m -> rows.add(List.of(s(m.reference()), s(m.title()), s(m.clientName()), s(m.category() == null ? null : m.category().name()),
                    s(m.leadLawyer()), s(m.status()), s(m.priority()), s(m.court()), s(m.openedOn()), s(m.updatedAt()))));
            if (!page.hasNext()) break;
        }
        return done("matters", "MATTER", List.of("Reference", "Title", "Client", "Category", "Lead lawyer", "Status", "Priority", "Court", "Opened", "Updated (UTC)"), cap(rows));
    }

    @GetMapping("/invoices.csv")
    @PreAuthorize("hasAuthority('BILLING_READ')")
    public ResponseEntity<byte[]> invoices(@RequestParam(required = false) String status, @RequestParam(required = false) UUID matterId,
                                           @RequestParam(required = false) String q) {
        String st = status == null || status.isBlank() ? null : status.toUpperCase();
        var rows = new ArrayList<List<String>>();
        for (int p = 0; rows.size() < MAX_ROWS; p++) {
            var page = invoices.page(st, matterId, q, p, STEP);
            page.items().forEach(i -> rows.add(List.of(s(i.invoiceNumber()), s(i.clientName()), s(i.matterReference()), s(i.status()),
                    s(i.total()), s(i.paidAmount()), s(i.balance()), s(i.issuedOn()), s(i.dueDate()), i.overdue() ? "Yes" : "No")));
            if (page.items().size() < STEP || (long) (p + 1) * STEP >= page.totalElements()) break;
        }
        return done("invoices", "INVOICE", List.of("Invoice", "Client", "Matter", "Status", "Total (RWF)", "Paid (RWF)", "Balance (RWF)", "Issued", "Due", "Overdue"), cap(rows));
    }

    private static List<List<String>> cap(List<List<String>> rows) {
        return rows.size() > MAX_ROWS ? rows.subList(0, MAX_ROWS) : rows;
    }
}
