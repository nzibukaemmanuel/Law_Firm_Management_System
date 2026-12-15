package rw.lexora.identity.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import rw.lexora.identity.domain.User;

public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    /**
     * The staff directory: client portal accounts (role CLIENT) are managed from the client's own page, not here.
     * {@code q} must be a lower-case LIKE pattern; {@code status} is '' for "any".
     */
    @Query("""
            select u from User u
            where (lower(u.email) like :q or lower(u.fullName) like :q)
              and (:status = '' or cast(u.status as string) = :status)
              and not exists (select r.id from u.roles r where r.code = 'CLIENT')
            """)
    Page<User> search(@Param("q") String q, @Param("status") String status, Pageable pageable);
}