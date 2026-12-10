package rw.lexora.common.persistence;

import java.time.Year;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Human-friendly unique references such as CL-2026-00042, backed by database sequences (race-free). */
@Component
public class ReferenceGenerator {
    private final JdbcTemplate jdbc;

    public ReferenceGenerator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String client() { return next("CL", "client_ref_seq"); }
    public String matter() { return next("MT", "matter_ref_seq"); }
    public String conflict() { return next("CC", "conflict_ref_seq"); }

    private String next(String prefix, String sequence) {
        Long n = jdbc.queryForObject("select nextval('" + sequence + "')", Long.class);
        return "%s-%d-%05d".formatted(prefix, Year.now(ZoneOffset.UTC).getValue(), n);
    }
}