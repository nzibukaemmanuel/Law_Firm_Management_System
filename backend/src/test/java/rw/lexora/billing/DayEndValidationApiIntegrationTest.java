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

class DayEndValidationApiIntegrationTest extends ApiTestBase {
    private String name() { return "De" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    /** A day long ago that no other test uses, so the figures are exactly what this test puts in. */
    private LocalDate oldDay() { return LocalDate.of(1990, 1, 1).plusDays((long) (Math.random() * 9000)); }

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
    void everyMethodWithMoneyMustBeCountedAndBadInputIsRefused() throws Exception {
        User accountant = user("ACCOUNTANT");
        String acc = token(accountant);
        String inv = invoice(acc);
        LocalDate day = oldDay();
        pay(inv, "CASH", 1000, day, accountant.getId());
        pay(inv, "CARD", 2000, day, accountant.getId());
        send(acc, "/api/v1/billing/day-end", "{'date':'%s','counts':[{'method':'CASH','counted':1000}]}".formatted(day))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("COUNT_MISSING"));
        send(acc, "/api/v1/billing/day-end", "{'date':'%s','counts':[{'method':'GOLD','counted':1}]}".formatted(day)).andExpect(status().isBadRequest());
        send(acc, "/api/v1/billing/day-end", "{'date':'%s','counts':[{'method':'CASH','counted':1},{'method':'CASH','counted':1}]}".formatted(day)).andExpect(status().isBadRequest());
        send(acc, "/api/v1/billing/day-end", "{'date':'%s','counts':[{'method':'CASH','counted':-1}]}".formatted(day)).andExpect(status().isBadRequest());
        send(acc, "/api/v1/billing/day-end", "{'date':'%s','counts':[]}".formatted(day)).andExpect(status().isBadRequest());
        send(acc, "/api/v1/billing/day-end", "{'date':'%s','counts':[{'method':'CASH','counted':0}]}".formatted(LocalDate.now().plusDays(2))).andExpect(status().isBadRequest());
    }

    @Test
    void aQuietDayCanBeClosedAndOnlyMoneyHandlersMayClose() throws Exception {
        String acc = token(user("ACCOUNTANT"));
        LocalDate day = oldDay();
        send(acc, "/api/v1/billing/day-end", "{'date':'%s','counts':[{'method':'CASH','counted':0}]}".formatted(day)).andExpect(status().isCreated());
        send(token(user("LAWYER")), "/api/v1/billing/day-end", "{'date':'%s','counts':[{'method':'CASH','counted':0}]}".formatted(oldDay())).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/billing/day-end"), token(user("RECEPTIONIST")))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/billing/day-end")).andExpect(status().isUnauthorized());
    }
}
