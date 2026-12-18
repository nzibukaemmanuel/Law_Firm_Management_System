package rw.lexora.trust;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.TablePdf;

/** Printable trust records: balances, one client's ledger, and the reconciliation history. Amounts are in RWF. */
@RestController
@RequestMapping("/api/v1/trust")
public class TrustExportController {
    private static final String RWF = "Amounts are in Rwandan francs (RWF).";

    private final TrustService service;
    private final AuditService audit;

    public TrustExportController(TrustService service, AuditService audit) {
        this.service = service;
        this.audit = audit;
    }

    private static String s(Object o) { return o == null ? "" : o.toString(); }

    private ResponseEntity<byte[]> done(String file, String what, String title, String note, List<String> head, List<List<String>> rows) throws IOException {
        audit.record("TRUST_REPORT_EXPORTED", "TRUST", null, Map.of("report", what, "rows", rows.size()));
        return TablePdf.download(file + ".pdf", TablePdf.build(title, note, head, rows));
    }

    @GetMapping("/accounts.pdf")
    @PreAuthorize("hasAuthority('TRUST_READ')")
    public ResponseEntity<byte[]> accounts() throws IOException {
        var rows = service.accounts().stream().map(a -> List.of(s(a.clientName()), s(a.balance()), s(a.lastEntry()))).toList();
        return done("trust-balances", "balances", "Trust account balances", RWF, List.of("Client", "Balance (RWF)", "Last entry"), rows);
    }

    @GetMapping("/accounts/{clientId}/ledger.pdf")
    @PreAuthorize("hasAuthority('TRUST_READ')")
    public ResponseEntity<byte[]> ledger(@PathVariable UUID clientId) throws IOException {
        var entries = service.entries(clientId);
        var rows = entries.stream().map(e -> List.of(s(e.entryDate()), s(e.kind()) + (e.reversed() ? " (reversed)" : ""), s(e.method()), s(e.reference()), s(e.description()),
                s(e.invoiceNumber()), s(e.signedAmount()), s(e.recordedBy()))).toList();
        String who = entries.isEmpty() ? "client" : entries.get(0).clientName();
        return done("trust-ledger", "ledger", "Trust ledger" + (entries.isEmpty() ? "" : " - " + who), RWF,
                List.of("Date", "Type", "Method", "Reference", "Description", "Invoice", "Amount (RWF)", "Recorded by"), rows);
    }

    @GetMapping("/reconciliations.pdf")
    @PreAuthorize("hasAuthority('TRUST_READ')")
    public ResponseEntity<byte[]> reconciliations() throws IOException {
        var rows = service.reconciliations().stream().map(r -> List.of(s(r.periodEnd()), s(r.bankBalance()), s(r.ledgerTotal()), s(r.difference()), s(r.notes()), s(r.recordedBy()))).toList();
        return done("trust-reconciliations", "reconciliations", "Trust reconciliations", RWF,
                List.of("Period end", "Bank balance (RWF)", "Ledger total (RWF)", "Difference (RWF)", "Notes", "Recorded by"), rows);
    }
}
