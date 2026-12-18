package rw.lexora.matters;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.matters.MatterDtos.PartyDto;
import rw.lexora.matters.MatterDtos.PartyRequest;
import rw.lexora.matters.MatterRepositories.MatterPartyRepository;

/** Parties to a matter (opposing parties, witnesses, related organisations ...). */
@Service
@Transactional
public class MatterPartyService {
    private static final String ENTITY = "MATTER";
    private final MatterPartyRepository parties;
    private final MatterAccessService access;
    private final AuditService audit;
    private final rw.lexora.conflicts.ConflictService conflicts;

    public MatterPartyService(MatterPartyRepository parties, MatterAccessService access, AuditService audit,
                              rw.lexora.conflicts.ConflictService conflicts) {
        this.parties = parties;
        this.access = access;
        this.audit = audit;
        this.conflicts = conflicts;
    }

    @Transactional(readOnly = true)
    public List<PartyDto> list(UUID matterId) {
        return parties.findByMatterIdOrderByCreatedAt(matterId).stream().map(PartyDto::from).toList();
    }

    public PartyDto add(UUID matterId, PartyRequest req) {
        access.requireWritable(matterId);
        MatterParty p = new MatterParty();
        p.setMatterId(matterId);
        fill(p, req);
        p = parties.save(p);
        audit.record("MATTER_PARTY_ADDED", ENTITY, matterId.toString(), Map.of("type", req.type().name()));
        conflicts.watchParty(matterId, p.getName());
        return PartyDto.from(p);
    }

    public PartyDto update(UUID matterId, UUID partyId, PartyRequest req) {
        access.requireWritable(matterId);
        MatterParty p = find(matterId, partyId);
        boolean renamed = !p.getName().equalsIgnoreCase(req.name().trim());
        fill(p, req);
        PartyDto saved = PartyDto.from(parties.save(p));
        if (renamed) conflicts.watchParty(matterId, p.getName());
        return saved;
    }

    public void remove(UUID matterId, UUID partyId) {
        access.requireWritable(matterId);
        parties.delete(find(matterId, partyId));
        audit.record("MATTER_PARTY_REMOVED", ENTITY, matterId.toString(), Map.of("partyId", partyId.toString()));
    }

    private MatterParty find(UUID matterId, UUID partyId) {
        MatterParty p = parties.findById(partyId).orElseThrow(() -> ApiException.notFound("Party"));
        if (!p.getMatterId().equals(matterId)) throw ApiException.notFound("Party");
        return p;
    }

    private static void fill(MatterParty p, PartyRequest r) {
        p.setType(r.type());
        p.setName(r.name().trim());
        p.setDescription(blankToNull(r.description()));
        p.setEmail(blankToNull(r.email()));
        p.setPhone(blankToNull(r.phone()));
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
