package rw.lexora.leave;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import rw.lexora.support.ApiTestBase;

class LeaveApiIntegrationTest extends ApiTestBase {
    private ResultActions request(String token, String type, String from, String to) throws Exception {
        return mvc.perform(as(post("/api/v1/leave/requests"), token).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'type':'" + type + "','startDate':'" + from + "','endDate':'" + to + "','reason':'Family'}")));
    }

    private String idOf(ResultActions r) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.data.id");
    }

    @Test
    void workingDaysSkipWeekends() {
        assertThat(LeaveService.workingDays(LocalDate.of(2030, 3, 4), LocalDate.of(2030, 3, 10))).isEqualTo(5);
        assertThat(LeaveService.workingDays(LocalDate.of(2030, 3, 9), LocalDate.of(2030, 3, 10))).isZero();
    }

    @Test
    void publicHolidaysAreNotLeaveDaysAndOnlyAdministratorsManageThem() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String lawyer = token(user("LAWYER"));
        mvc.perform(as(post("/api/v1/leave/holidays"), lawyer).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'date':'2031-05-07','name':'Test day'}"))).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v1/leave/holidays"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'date':'2031-05-07','name':'Test day'}"))).andExpect(status().isCreated());
        mvc.perform(as(post("/api/v1/leave/holidays"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'date':'2031-05-07','name':'Again'}"))).andExpect(status().isConflict());
        mvc.perform(as(get("/api/v1/leave/holidays?year=2031"), lawyer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value("Test day"));
        // Mon 5 May to Fri 9 May 2031 has five weekdays; the holiday on Wednesday 7 May leaves four.
        request(lawyer, "ANNUAL", "2031-05-05", "2031-05-09").andExpect(status().isCreated()).andExpect(jsonPath("$.data.days").value(4));
        request(lawyer, "SICK", "2031-05-07", "2031-05-07").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("NO_WORKING_DAYS"));
        mvc.perform(as(delete("/api/v1/leave/holidays/2031-05-07"), admin)).andExpect(status().isOk());
        mvc.perform(as(delete("/api/v1/leave/holidays/2031-05-07"), admin)).andExpect(status().isNotFound());
    }

    @Test
    void requestBalanceOverlapAndApproval() throws Exception {
        String lawyer = token(user("LAWYER"));
        String admin = token(user("ADMINISTRATOR"));

        String id = idOf(request(lawyer, "ANNUAL", "2030-03-04", "2030-03-08").andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.days").value(5)).andExpect(jsonPath("$.data.status").value("PENDING")));

        mvc.perform(as(get("/api/v1/leave/balance?year=2030"), lawyer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.code=='ANNUAL')].pending").value(org.hamcrest.Matchers.contains(5)))
                .andExpect(jsonPath("$.data[?(@.code=='ANNUAL')].remaining").value(org.hamcrest.Matchers.contains(13)));

        request(lawyer, "ANNUAL", "2030-03-06", "2030-03-12").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("LEAVE_OVERLAP"));
        request(lawyer, "ANNUAL", "2030-04-01", "2030-04-30").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INSUFFICIENT_BALANCE"));
        request(lawyer, "ANNUAL", "2030-12-30", "2031-01-03").andExpect(status().isBadRequest());
        request(lawyer, "ANNUAL", "2030-03-16", "2030-03-17").andExpect(status().isBadRequest());
        request(lawyer, "SICK", "2030-05-06", "2030-05-10").andExpect(status().isCreated()); // not limited

        // a lawyer sees only their own, cannot list or decide
        mvc.perform(as(get("/api/v1/leave/requests"), lawyer)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v1/leave/requests/" + id + "/approve"), lawyer)).andExpect(status().isForbidden());

        mvc.perform(as(post("/api/v1/leave/requests/" + id + "/reject"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{}"))).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/v1/leave/requests/" + id + "/approve"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'note':'Enjoy'}"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));
        mvc.perform(as(post("/api/v1/leave/requests/" + id + "/approve"), admin)).andExpect(status().isConflict());

        mvc.perform(as(get("/api/v1/leave/balance?year=2030"), lawyer))
                .andExpect(jsonPath("$.data[?(@.code=='ANNUAL')].used").value(org.hamcrest.Matchers.contains(5)));
        assertThat(jdbc.queryForObject("select count(*) from notifications where title like 'Your leave request was approved'",
                Long.class)).isGreaterThanOrEqualTo(1L);
    }

    @Test
    void nobodyApprovesTheirOwnRequestAndRejectedLeaveFreesTheBalance() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String partner = token(user("MANAGING_PARTNER"));
        String own = idOf(request(admin, "ANNUAL", "2031-03-03", "2031-03-07").andExpect(status().isCreated()));
        mvc.perform(as(post("/api/v1/leave/requests/" + own + "/approve"), admin)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("OWN_REQUEST"));

        mvc.perform(as(post("/api/v1/leave/requests/" + own + "/reject"), partner).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'note':'Busy period'}"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.decisionNote").value("Busy period"));
        mvc.perform(as(get("/api/v1/leave/balance?year=2031"), admin))
                .andExpect(jsonPath("$.data[?(@.code=='ANNUAL')].remaining").value(org.hamcrest.Matchers.contains(18)));

        String second = idOf(request(admin, "ANNUAL", "2031-06-02", "2031-06-06").andExpect(status().isCreated()));
        mvc.perform(as(post("/api/v1/leave/requests/" + second + "/cancel"), admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
        // someone else cannot cancel it
        String other = token(user("LAWYER"));
        mvc.perform(as(post("/api/v1/leave/requests/" + own + "/cancel"), other)).andExpect(status().isNotFound());
    }
}
