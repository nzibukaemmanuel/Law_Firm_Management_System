package rw.lexora.billing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

class DayEndApiIntegrationTest extends ApiTestBase {
    private String name() { return "De" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    /**
     * A day long ago that nothing else has used, so the figures are exactly what this test puts in. A random day alone could
     * land on a day another test already paid into or closed (the tests share one database), so days in use are skipped.
     */
    private LocalDate oldDay() {
        while (true) {
            LocalDate d = LocalDate.of(1990, 1, 1).plusDays((long) (Math.random() * 9000));
            Integer used = jdbc.queryForObject("select (select count(*) from payments where paid_on = ?) + (select count(*) from daily_closes where close_date = ?)", Integer.class, d, d);
            if (used != null && used == 0) return d;
        }
    }

    private ResultActions send(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }

    /** An issued invoice; returns its id. */
    private String invoice(String acc) throws Exception {
        String lawyer = token(user("LAWYER"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Day"), "Day end matter");
        String inv = JsonPath.read(send(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':500000}]}".formatted(matter))
                .andReturn().getResponse().getContentAsString(), "$.data.summary.id");
        send(acc, "/api/v1/billing/invoices/" + inv + "/issue", "{}");
        return inv;
    }

    private UUID pay(String invoice, String method, long amount, LocalDate day, UUID by) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into payments (id, invoice_id, amount, method, reference, paid_on, idempotency_key, recorded_by) values (?, ?::uuid, ?, ?, ?, ?, ?, ?)",
                id, invoice, amount, method, "R-" + id, day, "k-" + id, by);
        return id;
    }

    private String close(String token, LocalDate day, String counts, String notes) throws Exception {
        return send(token, "/api/v1/billing/day-end", "{'date':'%s','counts':%s%s}".formatted(day, counts, notes == null ? "" : ",'notes':'" + notes + "'"))
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void theDayShowsWhatWasReceivedByMethodAndLeavesOutReversedPayments() throws Exception {
        User accountant = user("ACCOUNTANT");
        String acc = token(accountant);
        String inv = invoice(acc);
        LocalDate day = oldDay();
        pay(inv, "CASH", 30000, day, accountant.getId());
        pay(inv, "CASH", 20000, day, accountant.getId());
        UUID wrong = pay(inv, "MOBILE_MONEY", 7000, day, accountant.getId());
        jdbc.update("insert into payment_reversals (payment_id, reason, reversed_by) values (?, 'Typed twice', ?)", wrong, accountant.getId());
        mvc.perform(as(get("/api/v1/billing/day-end").param("date", day.toString()), acc)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.closed").value(false))
                .andExpect(jsonPath("$.data.expectedTotal").value(50000))
                .andExpect(jsonPath("$.data.lines[?(@.method=='CASH')].expected").value(50000))
                .andExpect(jsonPath("$.data.lines[?(@.method=='CASH')].payments").value(2))
                .andExpect(jsonPath("$.data.lines[?(@.method=='MOBILE_MONEY')].takenOut").value(7000))
                .andExpect(jsonPath("$.data.payments.length()").value(3))
                .andExpect(jsonPath("$.data.canClose").value(true));
    }

    @Test
    void closingWithACountThatMatchesRecordsTheDayAndCannotBeRepeated() throws Exception {
        User accountant = user("ACCOUNTANT");
        String acc = token(accountant);
        String inv = invoice(acc);
        LocalDate day = oldDay();
        pay(inv, "CASH", 40000, day, accountant.getId());
        pay(inv, "BANK_TRANSFER", 60000, day, accountant.getId());
        String out = close(acc, day, "[{'method':'CASH','counted':40000},{'method':'BANK_TRANSFER','counted':60000}]", null);
        Assertions.assertEquals(true, JsonPath.read(out, "$.data.closed"));
        Assertions.assertEquals(0, ((Number) JsonPath.read(out, "$.data.differenceTotal")).intValue());
        Assertions.assertEquals(false, JsonPath.read(out, "$.data.canClose"));
        send(acc, "/api/v1/billing/day-end", "{'date':'%s','counts':[{'method':'CASH','counted':1}]}".formatted(day)).andExpect(status().isConflict());
        Integer audited = jdbc.queryForObject("select count(*) from audit_log where action = 'DAY_CLOSED' and entity_id = ?", Integer.class, day.toString());
        Assertions.assertEquals(1, audited);
        mvc.perform(as(get("/api/v1/billing/day-end/recent"), acc)).andExpect(status().isOk());
        Assertions.assertThrows(Exception.class, () -> jdbc.update("update daily_closes set counted = 0 where close_date = ?", day));
        Assertions.assertThrows(Exception.class, () -> jdbc.update("delete from daily_closes where close_date = ?", day));
    }

    @Test
    void aDifferenceNeedsAnExplanationAndIsRecorded() throws Exception {
        User accountant = user("ACCOUNTANT");
        String acc = token(accountant);
        String inv = invoice(acc);
        LocalDate day = oldDay();
        pay(inv, "CASH", 50000, day, accountant.getId());
        send(acc, "/api/v1/billing/day-end", "{'date':'%s','counts':[{'method':'CASH','counted':45000}]}".formatted(day))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("NOTE_REQUIRED"));
        Assertions.assertEquals(0, jdbc.queryForObject("select count(*) from daily_closes where close_date = ?", Integer.class, day));
        String out = close(acc, day, "[{'method':'CASH','counted':45000}]", "A client took change");
        Assertions.assertEquals(-5000, ((Number) JsonPath.read(out, "$.data.differenceTotal")).intValue());
        Assertions.assertEquals("A client took change", JsonPath.read(out, "$.data.closing.notes"));
    }
}
