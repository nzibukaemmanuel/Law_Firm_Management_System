package rw.lexora.portal;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.notification.MessageSender;
import rw.lexora.notification.NotificationService;

/**
 * Emails a portal client a short, generic alert when the firm does something that concerns them. The email never holds a
 * matter name, document title, amount or message text: it only says that something is waiting and links to the portal,
 * where the sign-in protects the detail. The client chooses which groups they get; the default is all of them.
 */
@Service
public class ClientAlertService {
    private static final Logger log = LoggerFactory.getLogger(ClientAlertService.class);

    public enum Group { MESSAGES, DOCUMENTS, APPOINTMENTS, INVOICES }

    public record Prefs(boolean messages, boolean documents, boolean appointments, boolean invoices, String language) {}

    /** Notification kinds that reach a client, and the group each belongs to. */
    static final Map<String, Group> KINDS = Map.ofEntries(
            Map.entry("PORTAL_MESSAGE", Group.MESSAGES),
            Map.entry("MATTER_UPDATE", Group.MESSAGES),
            Map.entry("DOCUMENT_SHARED", Group.DOCUMENTS),
            Map.entry("DOCUMENT_REQUEST", Group.DOCUMENTS),
            Map.entry("SIGNATURE_REQUEST", Group.DOCUMENTS),
            Map.entry("PORTAL_UPLOAD_REVIEWED", Group.DOCUMENTS),
            Map.entry("CONTACT_CHANGE_ANSWERED", Group.DOCUMENTS),
            Map.entry("APPOINTMENT_ANSWERED", Group.APPOINTMENTS),
            Map.entry("APPOINTMENT_CANCELLED", Group.APPOINTMENTS),
            Map.entry("INVOICE_ISSUED", Group.INVOICES),
            Map.entry("PAYMENT_RECEIVED", Group.INVOICES),
            Map.entry("PAYMENT_REVERSED", Group.INVOICES),
            Map.entry("PAYMENT_CLAIM_ACCEPTED", Group.INVOICES),
            Map.entry("PAYMENT_CLAIM_REJECTED", Group.INVOICES));

    private final JdbcTemplate jdbc;
    private final MessageSender sender;
    private final ClientSmsService sms;
    private final java.util.concurrent.Executor executor = java.util.concurrent.Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "client-alerts");
        t.setDaemon(true);
        return t;
    });
    private final String portalUrl;
    private final String firmName;

    public ClientAlertService(JdbcTemplate jdbc, MessageSender sender, ClientSmsService sms, @Value("${lexora.frontend-url:}") String frontendUrl,
                              @Value("${lexora.firm-name:LEXORA}") String firmName) {
        this.firmName = firmName.isBlank() ? "LEXORA" : firmName.trim();
        this.jdbc = jdbc;
        this.sender = sender;
        this.sms = sms;
        this.portalUrl = frontendUrl.replaceAll("/+$", "") + "/portal";
    }

    /** Called after a notification is created. Never throws: an alert must not undo what the lawyer was doing. */
    public void onNotification(UUID userId, String kind) {
        Group group = KINDS.get(kind);
        if (group == null || userId == null) return;
        try {
            var rows = jdbc.query("""
                    select u.email, coalesce(p.language, 'en'),
                           coalesce(case ? when 'MESSAGES' then p.messages_email when 'DOCUMENTS' then p.documents_email
                                          when 'APPOINTMENTS' then p.appointments_email else p.invoices_email end, true)
                    from users u join client_users cu on cu.user_id = u.id left join client_alert_prefs p on p.user_id = u.id
                    where u.id = ? and u.status = 'ACTIVE'
                    """, (rs, i) -> new Object[]{rs.getString(1), rs.getString(2), rs.getBoolean(3)}, group.name(), userId);
            if (rows.isEmpty()) return;
            sms.onAlert(userId, group.name(), (String) rows.get(0)[1]); // a text, if the client confirmed a phone and wants one
            if (!(boolean) rows.get(0)[2]) return;
            String[] text = Texts.of(group, kind, (String) rows.get(0)[1], portalUrl, firmName);
            String to = (String) rows.get(0)[0];
            afterCommit(() -> executor.execute(() -> {
                try { sender.send(to, text[0], text[1]); } catch (RuntimeException e) { log.warn("A client alert was not sent: {}", e.toString()); }
            }));
        } catch (RuntimeException e) {
            log.warn("A client alert could not be queued: {}", e.toString());
        }
    }

    /** Sends only once what the lawyer did is saved, and off their thread so a slow mail server never holds them up. */
    private static void afterCommit(Runnable r) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
                @Override public void afterCommit() { r.run(); }
            });
        } else r.run();
    }

    /** Tells every portal user of a client (used where the event belongs to the client, not to one login). */
    public void notifyClient(NotificationService notifications, UUID clientId, String kind, String title, String link) {
        for (UUID u : jdbc.queryForList("select user_id from client_users where client_id = ?", UUID.class, clientId)) {
            notifications.create(u, kind, title, link);
        }
    }

    @Transactional(readOnly = true)
    public Prefs prefs(UUID userId) {
        return jdbc.query("select messages_email, documents_email, appointments_email, invoices_email, language from client_alert_prefs where user_id = ?",
                (rs, i) -> new Prefs(rs.getBoolean(1), rs.getBoolean(2), rs.getBoolean(3), rs.getBoolean(4), rs.getString(5)), userId)
                .stream().findFirst().orElse(new Prefs(true, true, true, true, "en"));
    }

    @Transactional
    public Prefs save(UUID userId, Prefs p, AuditService audit) {
        if (p.language() == null || !List.of("en", "rw", "fr").contains(p.language())) throw ApiException.badRequest("INVALID_LANGUAGE", "Choose English, Kinyarwanda or French");
        jdbc.update("""
                insert into client_alert_prefs (user_id, messages_email, documents_email, appointments_email, invoices_email, language, updated_at)
                values (?, ?, ?, ?, ?, ?, now())
                on conflict (user_id) do update set messages_email = excluded.messages_email, documents_email = excluded.documents_email,
                    appointments_email = excluded.appointments_email, invoices_email = excluded.invoices_email, language = excluded.language, updated_at = now()
                """, userId, p.messages(), p.documents(), p.appointments(), p.invoices(), p.language());
        audit.record("CLIENT_ALERT_PREFS_CHANGED", "USER", userId.toString(), Map.of("messages", p.messages(), "documents", p.documents(),
                "appointments", p.appointments(), "invoices", p.invoices()));
        return prefs(userId);
    }

    /** The wording: short and the same for everyone. French and Kinyarwanda are drafts that need a native speaker's check. */
    static final class Texts {
        private static final Map<Group, String[]> EN = Map.of(
                Group.MESSAGES, new String[]{"You have a new message from your law firm", "You have a new message from your law firm. Sign in to read it:"},
                Group.DOCUMENTS, new String[]{"Your law firm has an update on your documents", "Something about your documents is waiting for you. Sign in to see it:"},
                Group.APPOINTMENTS, new String[]{"Your law firm has an update on your appointment", "There is an update on your appointment. Sign in to see it:"},
                Group.INVOICES, new String[]{"Your law firm has an update on your invoices", "There is an update on your invoices. Sign in to see it:"});
        private static final Map<Group, String[]> FR = Map.of(
                Group.MESSAGES, new String[]{"Vous avez un nouveau message de votre cabinet", "Vous avez un nouveau message de votre cabinet. Connectez-vous pour le lire :"},
                Group.DOCUMENTS, new String[]{"Votre cabinet a une mise à jour sur vos documents", "Quelque chose concernant vos documents vous attend. Connectez-vous pour le voir :"},
                Group.APPOINTMENTS, new String[]{"Votre cabinet a une mise à jour sur votre rendez-vous", "Il y a une mise à jour sur votre rendez-vous. Connectez-vous pour la voir :"},
                Group.INVOICES, new String[]{"Votre cabinet a une mise à jour sur vos factures", "Il y a une mise à jour sur vos factures. Connectez-vous pour la voir :"});
        private static final Map<Group, String[]> RW = Map.of(
                Group.MESSAGES, new String[]{"Ufite ubutumwa bushya buturutse ku kigo cyawe cy'abanyamategeko", "Ufite ubutumwa bushya buturutse ku kigo cyawe cy'abanyamategeko. Injira kugira ngo ubusome:"},
                Group.DOCUMENTS, new String[]{"Hari amakuru mashya ku nyandiko zawe", "Hari ikintu kijyanye n'inyandiko zawe kigutegereje. Injira ukirebe:"},
                Group.APPOINTMENTS, new String[]{"Hari amakuru mashya ku kiganiro cyawe", "Hari amakuru mashya ku kiganiro cyawe. Injira uyarebe:"},
                Group.INVOICES, new String[]{"Hari amakuru mashya ku nyemezabwishyu zawe", "Hari amakuru mashya ku nyemezabwishyu zawe. Injira uyarebe:"});
        private static final Map<String, String[]> OPT_OUT = Map.of(
                "en", new String[]{"You can choose which emails you get under My details, Notifications.", "This message has no details on purpose."},
                "fr", new String[]{"Vous pouvez choisir les e-mails reçus dans Mes coordonnées, Notifications.", "Ce message ne contient volontairement aucun détail."},
                "rw", new String[]{"Ushobora guhitamo imeri wifuza muri Amakuru yanjye, Ubutumwa bukumenyesha.", "Iyi mesaje ntirimo amakuru arambuye ku bushake."});

        /** Invoice events say what happened to the payment claim (never an amount or an invoice number). {kind -> en, fr, rw} */
        private static final Map<String, String[][]> BY_KIND = Map.of(
                "PAYMENT_REVERSED", new String[][]{
                        {"Your law firm corrected a payment on your invoice", "Your law firm corrected a payment that had been recorded on one of your invoices. Sign in to see what you have paid and what is left:"},
                        {"Votre cabinet a corrigé un paiement sur votre facture", "Votre cabinet a corrigé un paiement enregistré sur l'une de vos factures. Connectez-vous pour voir ce que vous avez payé et ce qui reste :"},
                        {"Ikigo cyawe cyakosoye ubwishyu ku nyemezabwishyu yawe", "Ikigo cyawe cyakosoye ubwishyu bwari bwanditswe ku imwe mu nyemezabwishyu zawe. Injira urebe ibyo wishyuye n'ibisigaye:"}},
                "PAYMENT_RECEIVED", new String[][]{
                        {"Your law firm recorded a payment on your invoice", "Your law firm recorded a payment on one of your invoices. Sign in to see what you have paid and what is left:"},
                        {"Votre cabinet a enregistré un paiement sur votre facture", "Votre cabinet a enregistré un paiement sur l'une de vos factures. Connectez-vous pour voir ce que vous avez payé et ce qui reste :"},
                        {"Ikigo cyawe cyanditse ubwishyu ku nyemezabwishyu yawe", "Ikigo cyawe cyanditse ubwishyu ku imwe mu nyemezabwishyu zawe. Injira urebe ibyo wishyuye n'ibisigaye:"}},
                "INVOICE_ISSUED", new String[][]{
                        {"You have a new invoice from your law firm", "You have a new invoice from your law firm. Sign in to see it:"},
                        {"Vous avez une nouvelle facture de votre cabinet", "Vous avez une nouvelle facture de votre cabinet. Connectez-vous pour la voir :"},
                        {"Ufite inyemezabwishyu nshya ivuye ku kigo cyawe", "Ufite inyemezabwishyu nshya ivuye ku kigo cyawe. Injira uyirebe:"}},
                "PAYMENT_CLAIM_ACCEPTED", new String[][]{
                        {"Your law firm confirmed your payment", "Your law firm confirmed the payment you told us about. Sign in to see your updated invoice:"},
                        {"Votre cabinet a confirmé votre paiement", "Votre cabinet a confirmé le paiement que vous avez signalé. Connectez-vous pour voir votre facture à jour :"},
                        {"Ikigo cyawe cyemeje ubwishyu bwawe", "Ikigo cyawe cyemeje ubwishyu watubwiye. Injira urebe inyemezabwishyu yawe nshya:"}},
                "PAYMENT_CLAIM_REJECTED", new String[][]{
                        {"Your law firm could not confirm your payment", "Your law firm could not confirm the payment you told us about. Sign in to see the reason:"},
                        {"Votre cabinet n'a pas pu confirmer votre paiement", "Votre cabinet n'a pas pu confirmer le paiement que vous avez signalé. Connectez-vous pour voir le motif :"},
                        {"Ikigo cyawe nticyabashije kwemeza ubwishyu bwawe", "Ikigo cyawe nticyabashije kwemeza ubwishyu watubwiye. Injira urebe impamvu:"}});

        static String[] of(Group g, String kind, String lang, String url, String firm) {
            Map<Group, String[]> m = "fr".equals(lang) ? FR : "rw".equals(lang) ? RW : EN;
            String[] t = m.get(g);
            String[][] special = BY_KIND.get(kind);
            if (special != null) t = special["fr".equals(lang) ? 1 : "rw".equals(lang) ? 2 : 0];
            String[] foot = OPT_OUT.getOrDefault(lang, OPT_OUT.get("en"));
            return new String[]{firm + ": " + t[0], t[1] + "\n" + url + "\n\n" + foot[0] + "\n" + foot[1] + "\n\n" + firm};
        }
    }
}
