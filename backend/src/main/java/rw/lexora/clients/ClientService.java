package rw.lexora.clients;

import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.clients.ClientDtos.*;
import rw.lexora.common.api.ApiException;
import rw.lexora.common.persistence.ReferenceGenerator;
import rw.lexora.identity.security.CurrentUser;

@Service
@Transactional
public class ClientService {
    private final ClientRepository clients;
    private final DuplicateDetector duplicates;
    private final ReferenceGenerator references;
    private final ClientMatterProvider matters;
    private final AuditService audit;
    private final JdbcTemplate jdbc;

    public ClientService(ClientRepository clients, DuplicateDetector duplicates, ReferenceGenerator references,
                         ClientMatterProvider matters, AuditService audit, JdbcTemplate jdbc) {
        this.clients = clients;
        this.duplicates = duplicates;
        this.references = references;
        this.matters = matters;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Page<ClientSummary> search(String q, String type, String status, int page, int size) {
        String pattern = "%" + (q == null ? "" : q.trim().toLowerCase().replace("%", "").replace("_", "")) + "%";
        String t = type == null ? "" : type.trim().toUpperCase();
        String s = status == null ? "" : status.trim().toUpperCase();
        try {
            if (!t.isEmpty()) ClientType.valueOf(t);
            if (!s.isEmpty()) ClientStatus.valueOf(s);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("INVALID_FILTER", "Unknown type or status filter");
        }
        var pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)), Sort.by("displayName"));
        return clients.search(pattern, t, s, pageable).map(ClientSummary::from);
    }

    @Transactional(readOnly = true)
    public ClientDetail get(UUID id) {
        Client c = find(id);
        return ClientDetail.from(c, matters.visibleMattersOf(id));
    }

    public ClientDetail create(ClientRequest req, boolean confirmDuplicate) {
        Client c = new Client();
        c.setType(req.type());
        c.setReference(references.client());
        c.setCreatedBy(CurrentUser.require().id());
        apply(c, req);
        if (c.getStatus() == ClientStatus.ARCHIVED) {
            throw ApiException.badRequest("INVALID_STATUS", "Use the archive action to archive a client");
        }
        guardDuplicates(c, null, confirmDuplicate);
        clients.save(c);
        audit.record("CLIENT_CREATED", "CLIENT", c.getId().toString(), Map.of("reference", c.getReference(), "type", c.getType().name()));
        return ClientDetail.from(c, List.of());
    }

    public ClientDetail update(UUID id, ClientRequest req, boolean confirmDuplicate) {
        Client c = find(id);
        if (c.getType() != req.type()) {
            throw ApiException.badRequest("TYPE_IMMUTABLE", "A client cannot change between individual and corporate");
        }
        if (c.getStatus() == ClientStatus.ARCHIVED) {
            throw ApiException.conflict("Restore the client before editing");
        }
        Map<String, String> before = snapshot(c);
        apply(c, req);
        if (c.getStatus() == ClientStatus.ARCHIVED) {
            throw ApiException.badRequest("INVALID_STATUS", "Use the archive action to archive a client");
        }
        guardDuplicates(c, id, confirmDuplicate);
        List<String> changed = snapshot(c).entrySet().stream()
                .filter(e -> !Objects.equals(e.getValue(), before.get(e.getKey()))).map(Map.Entry::getKey).sorted().toList();
        audit.record("CLIENT_UPDATED", "CLIENT", id.toString(), Map.of("changedFields", changed)); // names only, never values
        return ClientDetail.from(c, matters.visibleMattersOf(id));
    }

    @Transactional(readOnly = true)
    public List<DuplicateCandidate> checkDuplicates(DuplicateCheckRequest r) {
        return duplicates.find(r.name(), r.nationalId(), r.registrationNumber(), r.email(), r.phone(), r.excludeId());
    }

    public ClientDetail archive(UUID id) {
        Client c = find(id);
        if (c.getStatus() == ClientStatus.ARCHIVED) return ClientDetail.from(c, List.of());
        long open = matters.openMatterCount(id);
        if (open > 0) {
            throw ApiException.conflict("This client still has " + open + " open matter(s). Close them before archiving.");
        }
        c.setStatus(ClientStatus.ARCHIVED);
        c.setArchivedAt(Instant.now());
        audit.record("CLIENT_ARCHIVED", "CLIENT", id.toString(), null);
        return ClientDetail.from(c, matters.visibleMattersOf(id));
    }

    public ClientDetail restore(UUID id) {
        Client c = find(id);
        if (c.getStatus() != ClientStatus.ARCHIVED) throw ApiException.conflict("Client is not archived");
        c.setStatus(ClientStatus.ACTIVE);
        c.setArchivedAt(null);
        audit.record("CLIENT_RESTORED", "CLIENT", id.toString(), null);
        return ClientDetail.from(c, matters.visibleMattersOf(id));
    }

    @Transactional(readOnly = true)
    public List<HistoryEntry> history(UUID id) {
        find(id);
        return jdbc.query("""
                select action, actor_email, occurred_at, details::text as details from audit_log
                where entity_type = 'CLIENT' and entity_id = ? order by occurred_at desc limit 100
                """, (rs, i) -> new HistoryEntry(rs.getString("action"), rs.getString("actor_email"),
                rs.getTimestamp("occurred_at").toInstant(), rs.getString("details")), id.toString());
    }

    private Client find(UUID id) {
        return clients.findById(id).orElseThrow(() -> ApiException.notFound("Client"));
    }

    /** Copies request fields onto the entity, enforcing type-specific rules. */
    private void apply(Client c, ClientRequest r) {
        if (r.type() == ClientType.INDIVIDUAL) {
            if (isBlank(r.firstName()) || isBlank(r.lastName())) {
                throw ApiException.badRequest("VALIDATION_FAILED", "First and last name are required for an individual");
            }
            if (r.contacts() != null && !r.contacts().isEmpty()) {
                throw ApiException.badRequest("VALIDATION_FAILED", "Contact persons apply to corporate clients only");
            }
            c.setFirstName(r.firstName().trim());
            c.setLastName(r.lastName().trim());
            c.setDisplayName(c.getFirstName() + " " + c.getLastName());
            c.setNationalId(clean(r.nationalId()));
            c.setDateOfBirth(r.dateOfBirth());
            c.setCompanyName(null);
            c.setRegistrationNumber(null);
        } else {
            if (isBlank(r.companyName())) {
                throw ApiException.badRequest("VALIDATION_FAILED", "Company name is required for a corporate client");
            }
            c.setCompanyName(r.companyName().trim());
            c.setDisplayName(c.getCompanyName());
            c.setRegistrationNumber(clean(r.registrationNumber()));
            c.setFirstName(null);
            c.setLastName(null);
            c.setNationalId(null);
            c.setDateOfBirth(null);
            replaceContacts(c, r.contacts());
        }
        c.setEmail(clean(r.email()) == null ? null : r.email().trim().toLowerCase());
        c.setPhone(DuplicateDetector.normalizePhone(r.phone()));
        c.setAddress(clean(r.address()));
        c.setCity(clean(r.city()));
        c.setCountry(isBlank(r.country()) ? "Rwanda" : r.country().trim());
        c.setStatus(r.status() == null ? (c.getStatus() == null ? ClientStatus.ACTIVE : c.getStatus()) : r.status());
    }

    private void replaceContacts(Client c, List<ContactRequest> reqs) {
        c.getContacts().clear();
        if (reqs == null) return;
        long primaries = reqs.stream().filter(ContactRequest::primary).count();
        if (primaries > 1) throw ApiException.badRequest("VALIDATION_FAILED", "Only one contact can be primary");
        for (ContactRequest cr : reqs) {
            ClientContact cc = new ClientContact();
            cc.setFullName(cr.fullName().trim());
            cc.setPosition(clean(cr.position()));
            cc.setEmail(clean(cr.email()) == null ? null : cr.email().trim().toLowerCase());
            cc.setPhone(DuplicateDetector.normalizePhone(cr.phone()));
            cc.setPrimary(cr.primary());
            c.getContacts().add(cc);
        }
    }

    private void guardDuplicates(Client c, UUID selfId, boolean confirmed) {
        List<DuplicateCandidate> found = duplicates.find(c.getDisplayName(), c.getNationalId(),
                c.getRegistrationNumber(), c.getEmail(), c.getPhone(), selfId);
        if (!found.isEmpty() && !confirmed) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_SUSPECTED",
                    "This client may already exist. Review the matches and confirm to continue.", found);
        }
    }

    private static Map<String, String> snapshot(Client c) {
        Map<String, String> m = new TreeMap<>();
        m.put("displayName", c.getDisplayName());
        m.put("nationalId", c.getNationalId());
        m.put("dateOfBirth", String.valueOf(c.getDateOfBirth()));
        m.put("registrationNumber", c.getRegistrationNumber());
        m.put("email", c.getEmail());
        m.put("phone", c.getPhone());
        m.put("address", c.getAddress());
        m.put("city", c.getCity());
        m.put("country", c.getCountry());
        m.put("status", String.valueOf(c.getStatus()));
        m.put("contacts", String.valueOf(c.getContacts().stream().map(x -> x.getFullName() + "|" + x.getEmail() + "|" + x.getPhone() + "|" + x.isPrimary()).toList()));
        return m;
    }

    private static boolean isBlank(String s) { return s == null || s.isBlank(); }
    private static String clean(String s) { return isBlank(s) ? null : s.trim(); }
}