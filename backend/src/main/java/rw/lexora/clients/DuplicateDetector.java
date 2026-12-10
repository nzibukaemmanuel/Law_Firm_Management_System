package rw.lexora.clients;

import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import rw.lexora.clients.ClientDtos.DuplicateCandidate;

/** Flags probable duplicate clients (same ID / registration / email / phone, or a very similar name). */
@Component
public class DuplicateDetector {
    private static final UUID NONE = new UUID(0, 0);
    private final NamedParameterJdbcTemplate jdbc;

    public DuplicateDetector(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<DuplicateCandidate> find(String name, String nationalId, String registrationNumber, String email,
                                         String phone, UUID excludeId) {
        var p = new MapSqlParameterSource()
                .addValue("name", blank(name), Types.VARCHAR)
                .addValue("nid", blank(nationalId), Types.VARCHAR)
                .addValue("reg", blank(registrationNumber), Types.VARCHAR)
                .addValue("email", blank(email), Types.VARCHAR)
                .addValue("phone", normalizePhone(phone), Types.VARCHAR)
                .addValue("self", excludeId == null ? NONE : excludeId);
        String sql = """
                select * from (
                  select c.id, c.reference, c.display_name, c.status,
                    (cast(:nid as varchar) is not null and lower(c.national_id) = lower(cast(:nid as varchar))) as m_nid,
                    (cast(:reg as varchar) is not null and lower(c.registration_number) = lower(cast(:reg as varchar))) as m_reg,
                    (cast(:email as varchar) is not null and lower(c.email) = lower(cast(:email as varchar))) as m_email,
                    (cast(:phone as varchar) is not null and c.phone = cast(:phone as varchar)) as m_phone,
                    (cast(:name as varchar) is not null
                       and similarity(lower(c.display_name), lower(cast(:name as varchar))) >= 0.8) as m_name
                  from clients c where c.id <> :self
                ) x where m_nid or m_reg or m_email or m_phone or m_name
                order by display_name limit 10
                """;
        return jdbc.query(sql, p, (rs, i) -> {
            List<String> reasons = new ArrayList<>();
            if (rs.getBoolean("m_nid")) reasons.add("Same national ID");
            if (rs.getBoolean("m_reg")) reasons.add("Same registration number");
            if (rs.getBoolean("m_email")) reasons.add("Same email");
            if (rs.getBoolean("m_phone")) reasons.add("Same phone number");
            if (rs.getBoolean("m_name")) reasons.add("Very similar name");
            return new DuplicateCandidate(rs.getObject("id", UUID.class), rs.getString("reference"),
                    rs.getString("display_name"), rs.getString("status"), reasons);
        });
    }

    public static String normalizePhone(String phone) {
        return phone == null || phone.isBlank() ? null : phone.replaceAll("[\\s\\-()]", "");
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}