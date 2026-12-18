package rw.lexora.matters;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import rw.lexora.common.api.ApiException;
import rw.lexora.matters.MatterDtos.ConflictRef;
import rw.lexora.matters.MatterDtos.LawyerOption;

/** Read-only SQL lookups the matter service needs from the identity and conflict tables. */
@Component
class MatterLookups {
    private final JdbcTemplate jdbc;

    MatterLookups(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<LawyerOption> assignableLawyers() {
        return jdbc.query("""
                select u.id, u.full_name, u.email,
                       bool_or(p.code = 'MATTER_WRITE') as can_lead
                from users u
                join user_roles ur on ur.user_id = u.id
                join role_permissions rp on rp.role_id = ur.role_id
                join permissions p on p.id = rp.permission_id
                where u.status = 'ACTIVE' and p.code in ('MATTER_WRITE', 'MATTER_READ')
                group by u.id, u.full_name, u.email
                order by u.full_name
                """, (rs, i) -> new LawyerOption(rs.getObject("id", UUID.class), rs.getString("full_name"),
                rs.getString("email"), rs.getBoolean("can_lead")));
    }

    /** The user must be active and hold the permission the role on the matter implies. */
    void requireEligible(UUID userId, String permission, String label) {
        Boolean ok = jdbc.queryForObject("""
                select exists (
                  select 1 from users u
                  join user_roles ur on ur.user_id = u.id
                  join role_permissions rp on rp.role_id = ur.role_id
                  join permissions p on p.id = rp.permission_id
                  where u.id = ? and u.status = 'ACTIVE' and p.code = ?)
                """, Boolean.class, userId, permission);
        if (!Boolean.TRUE.equals(ok)) {
            throw ApiException.badRequest("INVALID_ASSIGNEE", "The selected " + label + " cannot be assigned");
        }
    }

    /** A matter may only reference a conflict check that found nothing, or that a reviewer cleared. */
    void requireClearedConflictCheck(UUID checkId, UUID clientId) {
        Boolean cleared = jdbc.queryForObject("""
                select exists (select 1 from conflict_checks where id = ?
                  and (status = 'NO_MATCHES' or (status = 'REVIEWED' and decision = 'NO_CONFLICT')))
                """, Boolean.class, checkId);
        if (!Boolean.TRUE.equals(cleared)) {
            throw new ApiException(HttpStatus.CONFLICT, "CONFLICT_NOT_CLEARED",
                    "The conflict check has not been cleared. A reviewer must record 'no conflict' first.");
        }
        // A clearance describes the parties known on the day it was made; it does not last for ever.
        Boolean fresh = jdbc.queryForObject("""
                select exists (select 1 from conflict_checks where id = ?
                  and coalesce(reviewed_at, created_at) > now() - make_interval(days => ?))
                """, Boolean.class, checkId, CHECK_VALID_DAYS);
        if (!Boolean.TRUE.equals(fresh)) {
            throw new ApiException(HttpStatus.CONFLICT, "CONFLICT_CHECK_STALE",
                    "This conflict check is more than " + CHECK_VALID_DAYS + " days old. Run a new check before opening the matter.");
        }
        UUID checkedFor = jdbc.queryForObject("select client_id from conflict_checks where id = ?", UUID.class, checkId);
        if (checkedFor != null && !checkedFor.equals(clientId)) {
            throw new ApiException(HttpStatus.CONFLICT, "CONFLICT_CHECK_OTHER_CLIENT",
                    "This conflict check was run for a different client. Run a check for this client.");
        }
    }

    /** How long a cleared conflict check may be used to open a matter. */
    static final int CHECK_VALID_DAYS = 30;

    ConflictRef conflictRef(UUID checkId) {
        if (checkId == null) return null;
        List<ConflictRef> rows = jdbc.query("select reference, decision from conflict_checks where id = ?",
                (rs, i) -> new ConflictRef(checkId, rs.getString(1), rs.getString(2)), checkId);
        return rows.isEmpty() ? null : rows.get(0);
    }
}
