package rw.lexora.portal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.notification.PhoneNumbers;
import rw.lexora.notification.SmsSender;

/**
 * Text-message alerts to portal clients. The rules, in order: the firm has switched the feature on; the client confirmed
 * their own phone with a code; the client switched this group on and has not replied STOP; it is between 07:00 and 20:00
 * in Kigali (otherwise it is held until morning); the client and the firm are under their daily caps. The text is short,
 * generic and never holds a name, matter or amount, and the log keeps neither the number nor the text.
 */
@Service
public class ClientSmsService {
    private static final Logger log = LoggerFactory.getLogger(ClientSmsService.class);
    static final ZoneId KIGALI = ZoneId.of("Africa/Kigali");
    static final LocalTime OPENS = LocalTime.of(7, 0);
    static final LocalTime CLOSES = LocalTime.of(20, 0);
    static final Set<String> GROUPS = Set.of("MESSAGES", "DOCUMENTS", "APPOINTMENTS", "INVOICES");

    public record Groups(boolean messages, boolean documents, boolean appointments, boolean invoices) {}

    public record View(boolean available, String phone, boolean confirmed, boolean stopped, Groups groups) {}

    private final JdbcTemplate jdbc;
    private final SmsSender sender;
    private final AuditService audit;
    private final boolean enabled;
    private final int clientDailyCap;
    private final int dailyCap;
    private final String inboundSecret;
    private final SecureRandom random = new SecureRandom();
    private final Executor executor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "client-sms");
        t.setDaemon(true);
        return t;
    });
    private volatile Clock clock = Clock.system(KIGALI);

    /** For tests only: the service is proxied, so the clock has to be set through a method. */
    public void useClock(Clock c) { this.clock = c; }

    public ClientSmsService(JdbcTemplate jdbc, SmsSender sender, AuditService audit,
                            @Value("${lexora.sms.client-alerts-enabled:false}") boolean enabled,
                            @Value("${lexora.sms.client-daily-cap:3}") int clientDailyCap,
                            @Value("${lexora.sms.daily-cap:200}") int dailyCap,
                            @Value("${lexora.sms.inbound-secret:}") String inboundSecret) {
        this.jdbc = jdbc;
        this.sender = sender;
        this.audit = audit;
        this.enabled = enabled;
        this.clientDailyCap = clientDailyCap;
        this.dailyCap = dailyCap;
        this.inboundSecret = inboundSecret;
    }

    // ---- sending an alert ---------------------------------------------------------------------------------

    /** Called with the group of an alert the client was just told about. Never throws. */
    public void onAlert(UUID userId, String group, String language) {
        if (!enabled || !GROUPS.contains(group)) return;
        try {
            String phone = jdbc.query("""
                    select phone_e164 from client_alert_prefs where user_id = ? and phone_confirmed_at is not null and sms_stopped_at is null
                      and case ? when 'MESSAGES' then sms_messages when 'DOCUMENTS' then sms_documents
                                 when 'APPOINTMENTS' then sms_appointments else sms_invoices end
                    """, (rs, i) -> rs.getString(1), userId, group).stream().findFirst().orElse(null);
            if (phone == null) return;
            if (!withinHours()) {
                jdbc.update("insert into sms_held (user_id, kind, language) values (?, ?, ?) on conflict (user_id, kind) do nothing", userId, group, language);
                return;
            }
            String text = Texts.alert(group, language);
            afterCommit(() -> executor.execute(() -> deliver(userId, phone, text, group, true)));
        } catch (RuntimeException e) {
            log.warn("A client text could not be queued: {}", e.toString());
        }
    }

    public boolean isEnabled() { return enabled; }

    public java.time.LocalDate today() { return java.time.LocalDate.now(clock); }

    /**
     * Sends one reminder (HEARING, DUE_SOON, OVERDUE) if the client can have it. Returns true when it is handled
     * (sent, failed, or the client did not choose texts for the group) and false when it should be tried again later
     * (outside the daytime hours or over a daily cap).
     */
    public boolean remind(UUID userId, String group, String reminder) {
        if (!enabled || !GROUPS.contains(group)) return true;
        try {
            List<String[]> prefs = jdbc.query("""
                    select phone_e164, language from client_alert_prefs where user_id = ? and phone_confirmed_at is not null and sms_stopped_at is null
                      and case ? when 'APPOINTMENTS' then sms_appointments else sms_invoices end
                    """, (rs, i) -> new String[] {rs.getString(1), rs.getString(2)}, userId, group);
            if (prefs.isEmpty()) return true;
            if (!withinHours() || todayCount(null, "SENT") >= dailyCap || todayCount(userId, "SENT") >= clientDailyCap) return false;
            deliver(userId, prefs.get(0)[0], Texts.reminder(reminder, prefs.get(0)[1]), reminder, true);
            return true;
        } catch (RuntimeException e) {
            log.warn("A client reminder could not be sent: {}", e.toString());
            return false;
        }
    }

    /** Sends the alerts that came in overnight, once the morning starts. */
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT5M")
    public void releaseHeld() {
        if (!enabled || !withinHours()) return;
        try {
            jdbc.query("select h.user_id, h.kind, h.language, p.phone_e164 from sms_held h join client_alert_prefs p on p.user_id = h.user_id "
                    + "where h.created_at > now() - interval '24 hours' and p.phone_confirmed_at is not null and p.sms_stopped_at is null", rs -> {
                deliver(rs.getObject(1, UUID.class), rs.getString(4), Texts.alert(rs.getString(2), rs.getString(3)), rs.getString(2), true);
            });
            jdbc.update("delete from sms_held");
        } catch (RuntimeException e) {
            log.warn("Held client texts could not be sent: {}", e.toString());
        }
    }

    /** Sends one text if the caps allow, and records the attempt (never the number or the text). */
    boolean deliver(UUID userId, String phone, String text, String kind, boolean clientCap) {
        try {
            if (todayCount(null, "SENT") >= dailyCap || (clientCap && todayCount(userId, "SENT") >= clientDailyCap)) {
                jdbc.update("insert into sms_log (user_id, kind, status) values (?, ?, 'CAPPED')", userId, kind);
                return false;
            }
            boolean ok = sender.send(phone, text);
            jdbc.update("insert into sms_log (user_id, kind, status) values (?, ?, ?)", userId, kind, ok ? "SENT" : "FAILED");
            return ok;
        } catch (RuntimeException e) {
            log.warn("A client text was not sent: {}", e.toString());
            return false;
        }
    }

    private int todayCount(UUID userId, String status) {
        Integer n = jdbc.queryForObject("""
                select count(*) from sms_log where status = ? and (?::uuid is null or (user_id = ?::uuid and kind <> 'CODE'))
                  and created_at >= (date_trunc('day', now() at time zone 'Africa/Kigali')) at time zone 'Africa/Kigali'
                """, Integer.class, status, userId == null ? null : userId.toString(), userId == null ? null : userId.toString());
        return n == null ? 0 : n;
    }

    boolean withinHours() {
        LocalTime t = LocalTime.now(clock);
        return !t.isBefore(OPENS) && t.isBefore(CLOSES);
    }

    // ---- the client's own settings -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public View view(UUID userId) {
        return jdbc.query("select phone_e164, phone_confirmed_at is not null, sms_stopped_at is not null, sms_messages, sms_documents, sms_appointments, sms_invoices "
                + "from client_alert_prefs where user_id = ?", (rs, i) -> new View(enabled, mask(rs.getString(1)), rs.getBoolean(2), rs.getBoolean(3),
                new Groups(rs.getBoolean(4), rs.getBoolean(5), rs.getBoolean(6), rs.getBoolean(7))), userId)
                .stream().findFirst().orElse(new View(enabled, null, false, false, new Groups(false, false, false, false)));
    }

    /** Sends a 6-digit code to the number so the client proves it is theirs. */
    @Transactional
    public void requestCode(UUID userId, String rawPhone) {
        requireEnabled();
        String phone = PhoneNumbers.toE164(rawPhone).orElseThrow(() -> ApiException.badRequest("INVALID_PHONE", "Enter a Rwandan mobile number, for example 078 123 4567"));
        Integer recent = jdbc.queryForObject("select count(*) from phone_confirmations where user_id = ? and sent_at > now() - interval '60 seconds'", Integer.class, userId);
        if (recent != null && recent > 0) throw ApiException.badRequest("WAIT", "Wait a minute before asking for another code");
        Integer today = jdbc.queryForObject("select count(*) from sms_log where user_id = ? and kind = 'CODE' and created_at > now() - interval '24 hours'", Integer.class, userId);
        if (today != null && today >= 5) throw ApiException.badRequest("TOO_MANY_CODES", "Too many codes today. Try again tomorrow");
        String code = "%06d".formatted(random.nextInt(1_000_000));
        if (!deliver(userId, phone, Texts.code(code), "CODE", false)) {
            throw ApiException.badRequest("SMS_FAILED", "We could not send the text. Check the number and try again");
        }
        jdbc.update("""
                insert into phone_confirmations (user_id, phone_e164, code_hash, attempts, expires_at, sent_at)
                values (?, ?, ?, 0, now() + interval '10 minutes', now())
                on conflict (user_id) do update set phone_e164 = excluded.phone_e164, code_hash = excluded.code_hash, attempts = 0,
                    expires_at = excluded.expires_at, sent_at = now()
                """, userId, phone, hash(userId, code));
    }

    @Transactional(noRollbackFor = ApiException.class)
    public void confirm(UUID userId, String code) {
        requireEnabled();
        var row = jdbc.query("select phone_e164, code_hash, attempts, expires_at > now() from phone_confirmations where user_id = ?",
                (rs, i) -> new Object[]{rs.getString(1), rs.getString(2), rs.getInt(3), rs.getBoolean(4)}, userId).stream().findFirst()
                .orElseThrow(() -> ApiException.badRequest("NO_CODE", "Ask for a code first"));
        if (!(boolean) row[3] || (int) row[2] >= 5) {
            jdbc.update("delete from phone_confirmations where user_id = ?", userId);
            throw ApiException.badRequest("CODE_EXPIRED", "That code has expired. Ask for a new one");
        }
        String given = code == null ? "" : code.trim();
        if (!MessageDigest.isEqual(hash(userId, given).getBytes(StandardCharsets.UTF_8), ((String) row[1]).getBytes(StandardCharsets.UTF_8))) {
            jdbc.update("update phone_confirmations set attempts = attempts + 1 where user_id = ?", userId);
            throw ApiException.badRequest("WRONG_CODE", "That code is not right");
        }
        jdbc.update("""
                insert into client_alert_prefs (user_id, phone_e164, phone_confirmed_at, sms_stopped_at) values (?, ?, now(), null)
                on conflict (user_id) do update set phone_e164 = excluded.phone_e164, phone_confirmed_at = now(), sms_stopped_at = null, updated_at = now()
                """, userId, row[0]);
        jdbc.update("delete from phone_confirmations where user_id = ?", userId);
        audit.record("CLIENT_PHONE_CONFIRMED", "USER", userId.toString(), Map.of());
    }

    @Transactional
    public void saveGroups(UUID userId, Groups g) {
        requireEnabled();
        int n = jdbc.update("""
                update client_alert_prefs set sms_messages = ?, sms_documents = ?, sms_appointments = ?, sms_invoices = ?, updated_at = now()
                where user_id = ? and phone_confirmed_at is not null and sms_stopped_at is null
                """, g.messages(), g.documents(), g.appointments(), g.invoices(), userId);
        if (n == 0) throw ApiException.badRequest("PHONE_NOT_CONFIRMED", "Confirm your phone number first");
        audit.record("CLIENT_SMS_PREFS_CHANGED", "USER", userId.toString(), Map.of("messages", g.messages(), "documents", g.documents(),
                "appointments", g.appointments(), "invoices", g.invoices()));
    }

    @Transactional
    public void removePhone(UUID userId) {
        jdbc.update("delete from phone_confirmations where user_id = ?", userId);
        jdbc.update("""
                update client_alert_prefs set phone_e164 = null, phone_confirmed_at = null, sms_messages = false, sms_documents = false,
                    sms_appointments = false, sms_invoices = false, updated_at = now() where user_id = ?
                """, userId);
        audit.record("CLIENT_PHONE_REMOVED", "USER", userId.toString(), Map.of());
    }

    // ---- STOP -------------------------------------------------------------------------------------------

    /** The provider forwards a reply. STOP (or ARRET, HAGARARA) switches all texts off for that number. Returns whether the key was right. */
    @Transactional
    public boolean inbound(String key, String from, String text) {
        if (inboundSecret.isBlank() || key == null
                || !MessageDigest.isEqual(inboundSecret.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8))) return false;
        String word = text == null ? "" : text.trim().toUpperCase();
        var phone = PhoneNumbers.toE164(from);
        if (phone.isPresent() && List.of("STOP", "ARRET", "ARRÊT", "HAGARARA", "UNSUBSCRIBE").contains(word)) {
            List<UUID> users = jdbc.queryForList("select user_id from client_alert_prefs where phone_e164 = ?", UUID.class, phone.get());
            jdbc.update("""
                    update client_alert_prefs set sms_messages = false, sms_documents = false, sms_appointments = false, sms_invoices = false,
                        sms_stopped_at = now(), updated_at = now() where phone_e164 = ?
                    """, phone.get());
            for (UUID u : users) audit.record("CLIENT_SMS_STOPPED", "USER", u.toString(), Map.of());
        }
        return true;
    }

    // ---- counts for the administrator -------------------------------------------------------------------

    public record Counts(boolean enabled, int sentToday, int failedToday, int cappedToday, int held, int dailyCap, int clientDailyCap) {}

    @Transactional(readOnly = true)
    public Counts counts() {
        Integer held = jdbc.queryForObject("select count(*) from sms_held", Integer.class);
        return new Counts(enabled, todayCount(null, "SENT"), todayCount(null, "FAILED"), todayCount(null, "CAPPED"), held == null ? 0 : held, dailyCap, clientDailyCap);
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    private void requireEnabled() {
        if (!enabled) throw ApiException.badRequest("SMS_OFF", "Text messages are not switched on");
    }

    private static String mask(String phone) {
        return phone == null || phone.length() < 6 ? null : phone.substring(0, 6) + " *** " + phone.substring(phone.length() - 2);
    }

    private static String hash(UUID userId, String code) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((userId + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void afterCommit(Runnable r) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
                @Override public void afterCommit() { r.run(); }
            });
        } else r.run();
    }

    /** Short and the same for everyone. French and Kinyarwanda are drafts that need a native speaker's check. */
    static final class Texts {
        private static final Map<String, String[]> ALERT = Map.of(
                "MESSAGES", new String[]{"you have a new message from your law firm.", "vous avez un nouveau message de votre cabinet.", "ufite ubutumwa bushya buturutse ku kigo cyawe."},
                "DOCUMENTS", new String[]{"there is an update on your documents.", "il y a une mise à jour sur vos documents.", "hari amakuru mashya ku nyandiko zawe."},
                "APPOINTMENTS", new String[]{"there is an update on your appointment.", "il y a une mise à jour sur votre rendez-vous.", "hari amakuru mashya ku kiganiro cyawe."},
                "INVOICES", new String[]{"there is an update on your invoices.", "il y a une mise à jour sur vos factures.", "hari amakuru mashya ku nyemezabwishyu zawe."});

        static String alert(String group, String lang) {
            String[] t = ALERT.get(group);
            int i = "fr".equals(lang) ? 1 : "rw".equals(lang) ? 2 : 0;
            String tail = i == 1 ? " Connectez-vous pour voir. Répondez STOP pour arrêter." : i == 2 ? " Injira urebe. Subiza STOP kugira ngo uhagarike." : " Sign in to see it. Reply STOP to stop texts.";
            return "LEXORA: " + t[i] + tail;
        }

        private static final Map<String, String[]> REMINDER = Map.of(
                "HEARING", new String[]{"you have a hearing within 24 hours.", "vous avez une audience dans les 24 heures.", "ufite iburanisha mu masaha 24."},
                "DUE_SOON", new String[]{"an invoice is due within 3 days.", "une facture arrive à échéance dans 3 jours.", "inyemezabwishyu igomba kwishyurwa mu minsi 3."},
                "OVERDUE", new String[]{"an invoice is overdue.", "une facture est en retard de paiement.", "inyemezabwishyu yararenze igihe cyo kwishyurwa."});

        static String reminder(String kind, String lang) {
            String[] t = REMINDER.get(kind);
            int i = "fr".equals(lang) ? 1 : "rw".equals(lang) ? 2 : 0;
            String tail = i == 1 ? " Connectez-vous pour voir. Répondez STOP pour arrêter." : i == 2 ? " Injira urebe. Subiza STOP kugira ngo uhagarike." : " Sign in to see it. Reply STOP to stop texts.";
            return "LEXORA: " + t[i] + tail;
        }

        static String code(String code) { return "LEXORA: your code is " + code + ". Do not share it."; }
    }
}
