package rw.lexora.clients;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClientRepository extends JpaRepository<Client, UUID> {
    /**
     * {@code q} is a lower-case LIKE pattern; {@code type} / {@code status} are '' for "any".
     * Archived clients are hidden unless explicitly requested.
     */
    @Query("""
            select c from Client c
            where (lower(c.displayName) like :q or lower(c.reference) like :q
                   or lower(coalesce(c.email, '')) like :q or coalesce(c.phone, '') like :q
                   or lower(coalesce(c.nationalId, '')) like :q or lower(coalesce(c.registrationNumber, '')) like :q)
              and (:type = '' or cast(c.type as string) = :type)
              and ((:status = '' and c.status <> rw.lexora.clients.ClientStatus.ARCHIVED)
                   or cast(c.status as string) = :status)
            """)
    Page<Client> search(@Param("q") String q, @Param("type") String type, @Param("status") String status,
                        Pageable pageable);
}