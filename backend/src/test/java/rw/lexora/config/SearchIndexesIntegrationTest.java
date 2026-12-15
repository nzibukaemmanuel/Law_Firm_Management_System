package rw.lexora.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import rw.lexora.support.ApiTestBase;

/** V25 adds trigram and ordering indexes; guard against them being dropped and against the migration failing. */
class SearchIndexesIntegrationTest extends ApiTestBase {
    private static final List<String> EXPECTED = List.of(
            "ix_matters_title_trgm", "ix_matters_reference_trgm", "ix_matters_case_number_trgm",
            "ix_clients_reference_trgm", "ix_clients_email_trgm", "ix_users_full_name_trgm", "ix_users_email_trgm",
            "ix_documents_title_trgm", "ix_documents_updated", "ix_matters_created", "ix_clients_created",
            "ix_invoices_created", "ix_time_entries_created", "ix_expenses_created", "ix_tasks_open_due");

    @Test
    void searchAndListIndexesExist() {
        List<String> present = jdbc.queryForList(
                "select indexname from pg_indexes where schemaname = current_schema()", String.class);
        assertThat(present).containsAll(EXPECTED);
    }

    @Test
    void trigramIndexesAreUsedForSubstringSearch() {
        // One connection for both statements; with sequential scans off the planner must use an index if one fits.
        String plan = jdbc.execute((java.sql.Connection c) -> {
            try (var st = c.createStatement()) {
                st.execute("set enable_seqscan = off");
                var sb = new StringBuilder();
                try (var rs = st.executeQuery("explain select id from matters where lower(title) like '%divorce%'")) {
                    while (rs.next()) sb.append(rs.getString(1)).append('\n');
                }
                st.execute("reset enable_seqscan");
                return sb.toString();
            }
        });
        assertThat(plan).contains("ix_matters_title_trgm");
    }
}
