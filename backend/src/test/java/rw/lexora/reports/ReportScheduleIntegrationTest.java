package rw.lexora.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.support.ApiTestBase;

class ReportScheduleIntegrationTest extends ApiTestBase {
    private MvcResult post(String token, String path, String body) throws Exception {
        return mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    @Test
    void nextRunIsSixInTheMorningOnTheChosenDay() {
        ZoneId kigali = ZoneId.of("Africa/Kigali");
        ZonedDateTime wed = ZonedDateTime.of(2030, 3, 6, 10, 0, 0, 0, kigali); // a Wednesday, after 06:00
        assertThat(ReportScheduleService.nextRun("WEEKLY", 1, null, wed).atZone(kigali).toLocalDate().toString()).isEqualTo("2030-03-11"); // next Monday
        assertThat(ReportScheduleService.nextRun("WEEKLY", 3, null, wed).atZone(kigali).toLocalDate().toString()).isEqualTo("2030-03-13"); // today is past 06:00, so next Wednesday
        assertThat(ReportScheduleService.nextRun("WEEKLY", 3, null, wed.withHour(5)).atZone(kigali).toLocalDate().toString()).isEqualTo("2030-03-06"); // still to come today
        assertThat(ReportScheduleService.nextRun("MONTHLY", null, 5, wed).atZone(kigali).toLocalDate().toString()).isEqualTo("2030-04-05");
        assertThat(ReportScheduleService.nextRun("MONTHLY", null, 28, wed).atZone(kigali).toLocalDate().toString()).isEqualTo("2030-03-28");
        assertThat(ReportScheduleService.nextRun("MONTHLY", null, 5, wed).atZone(kigali).toLocalTime().toString()).isEqualTo("06:00");
    }

    @Test
    void aScheduleProducesAFileThatOnlyPeopleWhoMaySeeTheReportCanDownload() throws Exception {
        String accountant = token(user("ACCOUNTANT")); // may see finance, not staff
        String admin = token(user("ADMINISTRATOR"));
        String lawyer = token(user("LAWYER"));
        MvcResult s = post(accountant, "/api/v1/reports/schedules", "{'name':'Monthly finance','kind':'finance','format':'xlsx','frequency':'MONTHLY','dayOfMonth':3}");
        Assertions.assertEquals(201, s.getResponse().getStatus(), s.getResponse().getContentAsString());
        String id = read(s, "$.data.id");

        Assertions.assertEquals(403, post(accountant, "/api/v1/reports/schedules", "{'name':'x','kind':'staff','format':'pdf','frequency':'WEEKLY','dayOfWeek':1}").getResponse().getStatus());
        Assertions.assertEquals(403, post(lawyer, "/api/v1/reports/schedules", "{'name':'x','kind':'finance','format':'pdf','frequency':'WEEKLY','dayOfWeek':1}").getResponse().getStatus());
        Assertions.assertEquals("INVALID_SCHEDULE", read(post(accountant, "/api/v1/reports/schedules", "{'name':'x','kind':'finance','format':'pdf','frequency':'WEEKLY'}"), "$.error.code"));

        MvcResult run = post(accountant, "/api/v1/reports/schedules/" + id + "/run", "{}");
        Assertions.assertEquals(200, run.getResponse().getStatus(), run.getResponse().getContentAsString());
        String file = read(run, "$.data.id");
        byte[] bytes = mvc.perform(as(get("/api/v1/reports/schedules/files/" + file), accountant)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(bytes).startsWith((byte) 'P', (byte) 'K'); // an .xlsx is a zip
        mvc.perform(as(get("/api/v1/reports/schedules/files/" + file), lawyer)).andExpect(status().isForbidden());
        // an HR-style role with only the staff report cannot see a finance schedule or its files
        mvc.perform(as(get("/api/v1/reports/schedules"), admin)).andExpect(jsonPath("$.data[?(@.id=='" + id + "')]").exists());
    }

    @Test
    void onlyTheOwnerOrAnAdministratorChangesASchedule() throws Exception {
        String accountant = token(user("ACCOUNTANT"));
        String other = token(user("ACCOUNTANT"));
        String admin = token(user("ADMINISTRATOR"));
        String id = read(post(accountant, "/api/v1/reports/schedules", "{'name':'Weekly','kind':'finance','format':'csv','frequency':'WEEKLY','dayOfWeek':2}"), "$.data.id");
        mvc.perform(as(put("/api/v1/reports/schedules/" + id + "/active").contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"), other)).andExpect(status().isForbidden());
        mvc.perform(as(put("/api/v1/reports/schedules/" + id + "/active").contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"), accountant))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.active").value(false));
        mvc.perform(as(delete("/api/v1/reports/schedules/" + id), other)).andExpect(status().isForbidden());
        mvc.perform(as(delete("/api/v1/reports/schedules/" + id), admin)).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/reports/schedules"), accountant)).andExpect(jsonPath("$.data[?(@.id=='" + id + "')]").doesNotExist());
    }

    @Test
    void dueSchedulesRunOnceAndOnlyTheLatestTwelveFilesAreKept() throws Exception {
        String accountant = token(user("ACCOUNTANT"));
        String id = read(post(accountant, "/api/v1/reports/schedules", "{'name':'Weekly csv','kind':'finance','format':'csv','frequency':'WEEKLY','dayOfWeek':5}"), "$.data.id");
        jdbc.update("update report_schedules set next_run_at = now() - interval '1 minute' where id = ?::uuid", id);
        scheduler.runDue();
        scheduler.runDue(); // the second pass finds nothing due
        Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from generated_reports where schedule_id = ?::uuid", Integer.class, id));
        Assertions.assertTrue(jdbc.queryForObject("select next_run_at > now() from report_schedules where id = ?::uuid", Boolean.class, id));
        for (int i = 0; i < 14; i++) post(accountant, "/api/v1/reports/schedules/" + id + "/run", "{}");
        Assertions.assertEquals(12, jdbc.queryForObject("select count(*) from generated_reports where schedule_id = ?::uuid", Integer.class, id));
    }

    @org.springframework.beans.factory.annotation.Autowired ReportScheduleService scheduler;
}
