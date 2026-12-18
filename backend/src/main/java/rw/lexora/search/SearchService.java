package rw.lexora.search;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.billing.InvoiceService;
import rw.lexora.clients.ClientService;
import rw.lexora.documents.DocumentService;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterDtos.MatterSearchCriteria;
import rw.lexora.matters.MatterService;

/**
 * One search box over clients, matters, documents and invoices. It asks each area's own search, so what a person finds is
 * exactly what that area's list would show them: matter and document access rules and confidentiality still apply, and an
 * area the person has no permission for is not searched at all.
 */
@Service
@Transactional(readOnly = true)
public class SearchService {
    static final int PER_GROUP = 5;
    static final int MIN_LENGTH = 2;

    /** One result. The web app turns type and id into a link. */
    public record Hit(String type, UUID id, String title, String subtitle) {}

    /** The results of one area; total is how many matched in all, hits the first few. */
    public record Group(String type, long total, List<Hit> hits) {}

    public record Results(String query, List<Group> groups) {}

    private final ClientService clients;
    private final MatterService matters;
    private final DocumentService documents;
    private final InvoiceService invoices;

    public SearchService(ClientService clients, MatterService matters, DocumentService documents, InvoiceService invoices) {
        this.clients = clients;
        this.matters = matters;
        this.documents = documents;
        this.invoices = invoices;
    }

    public Results search(String q) {
        String query = q == null ? "" : q.trim();
        if (query.length() < MIN_LENGTH) return new Results(query, List.of());
        List<Group> groups = new ArrayList<>();
        if (CurrentUser.has("CLIENT_READ")) {
            var page = clients.search(query, null, null, 0, PER_GROUP);
            add(groups, "CLIENT", page.getTotalElements(), page.getContent().stream()
                    .map(c -> new Hit("CLIENT", c.id(), c.displayName(), join(c.reference(), c.email()))).toList());
        }
        if (CurrentUser.has("MATTER_READ") || CurrentUser.has("MATTER_READ_ALL")) {
            var page = matters.search(new MatterSearchCriteria(query, null, null, null, null, null), 0, PER_GROUP);
            add(groups, "MATTER", page.getTotalElements(), page.getContent().stream()
                    .map(m -> new Hit("MATTER", m.id(), m.title(), join(m.reference(), m.clientName()))).toList());
        }
        if (CurrentUser.has("DOCUMENT_READ")) {
            var page = documents.search(null, null, query, false, 0, PER_GROUP);
            add(groups, "DOCUMENT", page.getTotalElements(), page.getContent().stream()
                    .map(d -> new Hit("DOCUMENT", d.id(), d.title(), join(d.matterReference() == null ? "Client file" : d.matterReference(), d.filename()))).toList());
        }
        if (CurrentUser.has("BILLING_READ")) {
            var page = invoices.page(null, null, query, 0, PER_GROUP);
            add(groups, "INVOICE", page.totalElements(), page.items().stream()
                    .map(i -> new Hit("INVOICE", i.id(), i.invoiceNumber() == null ? "Draft invoice" : i.invoiceNumber(), join(i.clientName(), i.status()))).toList());
        }
        return new Results(query, groups);
    }

    private static void add(List<Group> groups, String type, long total, List<Hit> hits) {
        if (!hits.isEmpty()) groups.add(new Group(type, total, hits));
    }

    private static String join(String a, String b) {
        if (a == null || a.isBlank()) return b == null ? "" : b;
        return b == null || b.isBlank() ? a : a + " - " + b;
    }
}
