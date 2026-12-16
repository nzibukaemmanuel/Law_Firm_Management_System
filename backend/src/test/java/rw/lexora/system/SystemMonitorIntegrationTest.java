package rw.lexora.system;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import rw.lexora.audit.AuditService;
import rw.lexora.identity.auth.CapturingMessageSender;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;
import rw.lexora.system.SystemStatusService.Check;
import rw.lexora.system.SystemStatusService.State;

/** The status page is for administrators; the monitor emails them once per problem, once on recovery, and repeats a long-lasting one. */
class SystemMonitorIntegrationTest extends ApiTestBase {
    @Autowired AuditService audit;

    /** A status service whose answers the test controls. */
    static class Fake extends SystemStatusService {
        final List<Check> now = new ArrayList<>();
        Fake() { super(null, null, null, null, null, null, "local", "target"); }
        @Override public List<Check> checks() { return now; }
    }

    private static Check scanner(State s) { return new Check("scanner", "Virus scanner", s, "detail text"); }

    @Test
    void administratorsSeeTheStatusAndOthersDoNot() throws Exception {
        mvc.perform(as(get("/api/v1/admin/status"), token(user("ADMINISTRATOR")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checks[?(@.key=='database')].state").value("OK"))
                .andExpect(jsonPath("$.data.overall").exists());
        mvc.perform(as(get("/api/v1/admin/status"), token(user("LAWYER")))).andExpect(status().isForbidden());
    }

    @Test
    void aProblemIsEmailedOnceThenOnRecoveryAndRepeatedAfterSixHours() {
        User admin = user("ADMINISTRATOR");
        CapturingMessageSender mail = new CapturingMessageSender();
        Fake fake = new Fake();
        SystemMonitor monitor = new SystemMonitor(fake, jdbc, mail, audit, true, "https://lexora.example");
        Instant t0 = Instant.parse("2026-12-16T08:00:00Z");

        fake.now.add(scanner(State.OK));
        assertThat(monitor.runOnce(t0)).isZero();

        fake.now.set(0, scanner(State.DOWN));
        assertThat(monitor.runOnce(t0.plusSeconds(300))).isGreaterThanOrEqualTo(1);
        var alert = mail.to(admin.getEmail());
        assertThat(alert).hasSize(1);
        assertThat(alert.get(0).subject()).contains("Virus scanner needs attention");
        assertThat(alert.get(0).body()).contains("detail text").contains("https://lexora.example/admin/status");

        assertThat(monitor.runOnce(t0.plusSeconds(600))).isZero();            // same problem, no new email
        assertThat(mail.to(admin.getEmail())).hasSize(1);

        assertThat(monitor.runOnce(t0.plusSeconds(7 * 3600))).isGreaterThanOrEqualTo(1);  // still bad after 6 hours
        assertThat(mail.to(admin.getEmail())).hasSize(2);

        fake.now.set(0, scanner(State.OK));
        assertThat(monitor.runOnce(t0.plusSeconds(7 * 3600 + 300))).isGreaterThanOrEqualTo(1);
        assertThat(mail.to(admin.getEmail()).get(2).subject()).contains("back to normal");
        assertThat(monitor.runOnce(t0.plusSeconds(7 * 3600 + 600))).isZero();

        Integer audited = jdbc.queryForObject(
                "select count(*) from audit_log where action in ('SYSTEM_ALERT','SYSTEM_RECOVERED')", Integer.class);
        assertThat(audited).isGreaterThanOrEqualTo(3);
    }

    @Test
    void notRunningOrNotConfiguredIsNotAProblem() {
        CapturingMessageSender mail = new CapturingMessageSender();
        Fake fake = new Fake();
        fake.now.add(scanner(State.OFF));
        assertThat(new SystemMonitor(fake, jdbc, mail, audit, true, "").runOnce(Instant.now())).isZero();
    }
}
