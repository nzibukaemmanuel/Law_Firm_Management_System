package rw.lexora.matters;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.clients.ClientDtos.MatterRef;
import rw.lexora.clients.ClientMatterProvider;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterRepositories.MatterRepository;

/** Lets the clients module show a client's matters without bypassing record-level access. */
@Component
public class MatterClientBridge implements ClientMatterProvider {
    private final MatterRepository matters;
    private final MatterAccessService access;

    public MatterClientBridge(MatterRepository matters, MatterAccessService access) {
        this.matters = matters;
        this.access = access;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MatterRef> visibleMattersOf(UUID clientId) {
        if (!CurrentUser.has("MATTER_READ") && !access.canReadAll()) return List.of();
        return matters.visibleByClient(clientId, access.canReadAll(), CurrentUser.require().id()).stream()
                .map(m -> new MatterRef(m.getId(), m.getReference(), m.getTitle(), m.getStatus().name())).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long openMatterCount(UUID clientId) {
        return matters.countOpenByClient(clientId);
    }
}
