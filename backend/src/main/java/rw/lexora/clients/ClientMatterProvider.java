package rw.lexora.clients;

import java.util.List;
import java.util.UUID;
import rw.lexora.clients.ClientDtos.MatterRef;

/** Implemented by the matters module: only the matters the current user is allowed to see. */
public interface ClientMatterProvider {
    List<MatterRef> visibleMattersOf(UUID clientId);

    long openMatterCount(UUID clientId);
}