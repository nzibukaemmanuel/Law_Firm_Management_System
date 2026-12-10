package rw.lexora.matters;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repositories for the matters module, grouped for readability. */
public final class MatterRepositories {
    private MatterRepositories() {}

    public interface MatterRepository extends JpaRepository<Matter, UUID> {
        /**
         * Record-level filter: unless {@code all} is true the matter must have an assignment for {@code uid}.
         * String parameters use '' for "no filter"; {@code q} is a lower-case LIKE pattern.
         */
        @Query("""
                select m from Matter m
                where (:all = true or exists (select 1 from MatterAssignment a where a.matterId = m.id and a.userId = :uid))
                  and (lower(m.title) like :q or lower(m.reference) like :q or lower(coalesce(m.caseNumber, '')) like :q
                       or m.clientId in (select c.id from Client c where lower(c.displayName) like :q))
                  and (:status = '' or cast(m.status as string) = :status)
                  and (:status <> '' or m.status <> rw.lexora.matters.MatterStatus.ARCHIVED)
                  and (:category = '' or cast(m.categoryId as string) = :category)
                  and (:priority = '' or cast(m.priority as string) = :priority)
                  and (:client = '' or cast(m.clientId as string) = :client)
                  and (:lead = '' or exists (select 1 from MatterAssignment l where l.matterId = m.id
                         and l.role = rw.lexora.matters.AssignmentRole.LEAD and cast(l.userId as string) = :lead))
                """)
        Page<Matter> search(@Param("all") boolean all, @Param("uid") UUID uid, @Param("q") String q,
                            @Param("status") String status, @Param("category") String category,
                            @Param("priority") String priority, @Param("client") String client,
                            @Param("lead") String lead, Pageable pageable);

        @Query("""
                select m from Matter m where m.clientId = :client
                  and (:all = true or exists (select 1 from MatterAssignment a where a.matterId = m.id and a.userId = :uid))
                order by m.openedOn desc
                """)
        List<Matter> visibleByClient(@Param("client") UUID client, @Param("all") boolean all, @Param("uid") UUID uid);

        @Query("select count(m) from Matter m where m.clientId = :client and m.status not in "
                + "(rw.lexora.matters.MatterStatus.CLOSED, rw.lexora.matters.MatterStatus.ARCHIVED)")
        long countOpenByClient(@Param("client") UUID client);
    }

    public interface MatterAssignmentRepository extends JpaRepository<MatterAssignment, UUID> {
        List<MatterAssignment> findByMatterId(UUID matterId);

        List<MatterAssignment> findByMatterIdIn(Collection<UUID> matterIds);

        boolean existsByMatterIdAndUserId(UUID matterId, UUID userId);

        boolean existsByMatterIdAndUserIdAndRole(UUID matterId, UUID userId, AssignmentRole role);

        void deleteByMatterId(UUID matterId);
    }

    public interface MatterPartyRepository extends JpaRepository<MatterParty, UUID> {
        List<MatterParty> findByMatterIdOrderByCreatedAt(UUID matterId);
    }

    public interface MatterStatusHistoryRepository extends JpaRepository<MatterStatusHistory, UUID> {
        List<MatterStatusHistory> findByMatterIdOrderByChangedAtDesc(UUID matterId);
    }

    public interface MatterEventRepository extends JpaRepository<MatterEvent, UUID> {
        List<MatterEvent> findByMatterIdOrderByEventDateDescCreatedAtDesc(UUID matterId);
    }

    public interface MatterCategoryRepository extends JpaRepository<MatterCategory, UUID> {
        List<MatterCategory> findByActiveTrueOrderBySortOrderAscNameAsc();

        boolean existsByCodeIgnoreCase(String code);
    }

    public interface DepartmentRepository extends JpaRepository<Department, UUID> {
        List<Department> findByActiveTrueOrderByName();

        boolean existsByCodeIgnoreCase(String code);
    }
}