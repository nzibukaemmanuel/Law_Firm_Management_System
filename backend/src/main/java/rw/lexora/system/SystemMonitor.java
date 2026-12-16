package rw.lexora.system;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import rw.lexora.audit.AuditService;
import rw.lexora.notification.MessageSender;
import rw.lexora.system.SystemStatusService.Check;
import rw.lexora.system.SystemStatusService.State;

/**
 * Runs the status checks every few minutes and emails the administrators when something goes wrong, once, and again
 * when it is fixed. A problem that stays is repeated every six hours so it is not forgotten. If the whole application
 * is down it cannot email anyone: scripts/monitor.sh, run from outside, covers that.
 * Messages say what is wrong and where to look; they never contain client or matter details.
 */
@Service
public class SystemMonitor {
    private static final Logger log = LoggerFactory.getLogger(SystemMonitor.class);
    private static final Duration REPEAT = Duration.ofHours(6);

    private final SystemStatusService status;
    private final JdbcTemplate jdbc;
    private final MessageSender mail;
    private final AuditService audit;
    private final boolean enabled;
    private final String publicUrl;
    private final Map<String, State> last = new HashMap<>();
    private final Map<String, Instant> lastAlert = new HashMap<>();

    public SystemMonitor(SystemStatusService status, JdbcTemplate jdbc, MessageSender mail, AuditService audit,
                         @Value("${lexora.monitor.enabled:true}") boolean enabled,
                         @Value("${lexora.frontend-url:}") String publicUrl) {
        this.status = status;
        this.jdbc = jdbc;
        this.mail = mail;
        this.audit = audit;
        this.enabled = enabled;
        this.publicUrl = publicUrl;
    }

    @Scheduled(initialDelayString = "PT2M", fixedDelayString = "PT5M")
    public void scheduled() {
        if (!enabled) return;
        try {
            runOnce(Instant.now());
        } catch (RuntimeException e) {
            log.warn("Status check failed: {}", e.getClass().getSimpleName());
        }
    }

    /** One round of checks. Returns the number of alert emails sent (counting each recipient once per message). */
    public synchronized int runOnce(Instant now) {
        int sent = 0;
        for (Check c : status.checks()) {
            State before = last.getOrDefault(c.key(), State.OK);
            last.put(c.key(), c.state());
            boolean bad = c.state() == State.WARN || c.state() == State.DOWN;
            boolean wasBad = before == State.WARN || before == State.DOWN;
            if (bad && (!wasBad || before != c.state() || repeatDue(c.key(), now))) {
                sent += notifyAdmins("LEXORA alert: " + c.name() + " needs attention",
                        c.name() + " is " + (c.state() == State.DOWN ? "not working" : "in a warning state") + ".\n\n"
                                + c.detail() + "\n\n" + where());
                lastAlert.put(c.key(), now);
                audit.record("SYSTEM_ALERT", "SYSTEM", null, Map.of("check", c.key(), "state", c.state().name()));
            } else if (!bad && wasBad) {
                sent += notifyAdmins("LEXORA: " + c.name() + " is back to normal", c.name() + " is working again.\n\n" + where());
                lastAlert.remove(c.key());
                audit.record("SYSTEM_RECOVERED", "SYSTEM", null, Map.of("check", c.key()));
            }
        }
        return sent;
    }

    private boolean repeatDue(String key, Instant now) {
        Instant at = lastAlert.get(key);
        return at == null || Duration.between(at, now).compareTo(REPEAT) >= 0;
    }

    private String where() {
        return "Open Administration > System status in LEXORA for the details."
                + (publicUrl == null || publicUrl.isBlank() ? "" : "\n" + publicUrl.replaceAll("/+$", "") + "/admin/status");
    }

    private int notifyAdmins(String subject, String body) {
        List<String> emails = jdbc.query("""
                select distinct u.email from users u join user_roles ur on ur.user_id = u.id
                join role_permissions rp on rp.role_id = ur.role_id join permissions p on p.id = rp.permission_id
                where p.code = 'SETTINGS_MANAGE' and u.status = 'ACTIVE'""", (rs, i) -> rs.getString(1));
        int sent = 0;
        for (String to : emails) {
            try {
                mail.send(to, subject, body);
                sent++;
            } catch (RuntimeException e) {
                log.warn("Could not send a status alert: {}", e.getClass().getSimpleName());
            }
        }
        return sent;
    }
}
