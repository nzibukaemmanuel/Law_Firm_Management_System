package rw.lexora.identity.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import rw.lexora.identity.domain.Permission;

public interface PermissionRepository extends JpaRepository<Permission, UUID> {
    List<Permission> findByCodeIn(Collection<String> codes);
}