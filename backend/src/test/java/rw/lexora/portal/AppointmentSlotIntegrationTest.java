package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** Staff publish open times; clients book one instantly; a time can only be taken once. */
class AppointmentSlotIntegrationTest extends ApiTestBase {
    private String name() { return "Sl" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String portalLogin(String staff, String clientId) throws Exception {
        MvcResult r = postJson(staff, "/api/v1/clients/" + clientId + "/portal-users",
                "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        User u = users.findById(uid).orElseThrow();
        return token(u);
    }

    /** Publishes 09:00-10:30 in 30-minute pieces on a day far enough ahead, so each test uses its own day. */
    private List<String> publish(String lawyer, int daysAhead) throws Exception {
        MvcResult r = postJson(lawyer, "/api/v1/portal-requests/slots",
                "{'date':'%s','from':'09:00','to':'10:30','minutes':30,'location':'Kigali office'}".formatted(LocalDate.now().plusDays(daysAhead)));
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        return read(r, "$.data[*].id");
    }

    @Test
    void publishingMakesBackToBackTimesAndOverlapsAreRefused() throws Exception {
        String lawyer = token(user("LAWYER"));
        List<String> ids = publish(lawyer, 40);
        assertThat(ids).hasSize(3);
        assertThat(postJson(lawyer, "/api/v1/portal-requests/slots",
                "{'date':'%s','from':'10:00','to':'11:00','minutes':30}".formatted(LocalDate.now().plusDays(40))).getResponse().getStatus()).isEqualTo(409);
        assertThat(postJson(lawyer, "/api/v1/portal-requests/slots",
                "{'date':'%s','from':'09:00','to':'10:00','minutes':30}".formatted(LocalDate.now().minusDays(1))).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(lawyer, "/api/v1/portal-requests/slots",
                "{'date':'%s','from':'10:00','to':'09:00','minutes':30}".formatted(LocalDate.now().plusDays(41))).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(lawyer, "/api/v1/portal-requests/slots",
                "{'date':'%s','from':'09:00','to':'10:00','minutes':20}".formatted(LocalDate.now().plusDays(41))).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(token(user("ACCOUNTANT")), "/api/v1/portal-requests/slots",
                "{'date':'%s','from':'09:00','to':'10:00','minutes':30}".formatted(LocalDate.now().plusDays(42))).getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void aClientBooksOnceAndTheSecondClientGetsASorry() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c1 = createClient(lawyer, name(), "One");
        String c2 = createClient(lawyer, name(), "Two");
        String p1 = portalLogin(lawyer, c1);
        String p2 = portalLogin(lawyer, c2);
        List<String> ids = publish(lawyer, 45);
        String slot = ids.get(0);

        mvc.perform(as(get("/api/v1/portal/slots"), p1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + slot + "')].location").value("Kigali office"))
                .andExpect(jsonPath("$.data[?(@.id=='" + slot + "')].with").doesNotExist());   // lawyer not on their matters: not named

        MvcResult booked = postJson(p1, "/api/v1/portal/slots/" + slot + "/book", "{'topic':'Lease review'}");
        assertThat(booked.getResponse().getStatus()).isEqualTo(201);
        assertThat(postJson(p2, "/api/v1/portal/slots/" + slot + "/book", "{'topic':'Me too'}").getResponse().getStatus()).isEqualTo(409);

        // it is a confirmed appointment on the portal and in the calendar, and gone from the open list
        mvc.perform(as(get("/api/v1/portal/appointments"), p1)).andExpect(jsonPath("$.data[0].status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data[0].topic").value("Lease review"));
        mvc.perform(as(get("/api/v1/portal/slots"), p2)).andExpect(jsonPath("$.data[?(@.id=='" + slot + "')]").isEmpty());
        Integer events = jdbc.queryForObject("select count(*) from calendar_events where client_id = ?::uuid and event_type = 'APPOINTMENT'", Integer.class, c1);
        assertThat(events).isEqualTo(1);
        mvc.perform(as(get("/api/v1/portal-requests/slots"), lawyer)).andExpect(jsonPath("$.data[?(@.id=='" + slot + "')].status").value("BOOKED"));
    }

    @Test
    void aClientCanGiveATimeBackWithNoticeAndItOpensAgain() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Back");
        String p = portalLogin(lawyer, c);
        String slot = publish(lawyer, 50).get(0);
        String apptId = read(postJson(p, "/api/v1/portal/slots/" + slot + "/book", "{'topic':'Advice'}"), "$.data.appointmentId");

        mvc.perform(as(post("/api/v1/portal/appointments/" + apptId + "/cancel"), p)).andExpect(status().isNoContent());
        mvc.perform(as(get("/api/v1/portal/slots"), p)).andExpect(jsonPath("$.data[?(@.id=='" + slot + "')]").isNotEmpty());
        mvc.perform(as(post("/api/v1/portal/appointments/" + apptId + "/cancel"), p)).andExpect(status().isConflict());

        // less than 24 hours ahead cannot be cancelled online
        jdbc.update("update appointment_slots set status = 'BOOKED', booked_by_client = ?::uuid where id = ?::uuid", c, slot);
        String near = read(postJson(p, "/api/v1/portal/slots/" + publish(lawyer, 55).get(0) + "/book", "{'topic':'Soon'}"), "$.data.appointmentId");
        jdbc.update("update appointment_requests set preferred_start = now() + interval '3 hours' where id = ?::uuid", near);
        mvc.perform(as(post("/api/v1/portal/appointments/" + near + "/cancel"), p)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("TOO_LATE"));
    }

    @Test
    void staffCancellingABookedTimeNeedsAReasonAndTellsTheClient() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Staff");
        String p = portalLogin(lawyer, c);
        String slot = publish(lawyer, 60).get(0);
        postJson(p, "/api/v1/portal/slots/" + slot + "/book", "{'topic':'Advice'}");

        assertThat(postJson(lawyer, "/api/v1/portal-requests/slots/" + slot + "/cancel", "{}").getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(token(user("LAWYER")), "/api/v1/portal-requests/slots/" + slot + "/cancel", "{'reason':'x'}").getResponse().getStatus()).isEqualTo(403);
        assertThat(postJson(lawyer, "/api/v1/portal-requests/slots/" + slot + "/cancel", "{'reason':'Court clash'}").getResponse().getStatus()).isEqualTo(204);
        mvc.perform(as(get("/api/v1/portal/appointments"), p)).andExpect(jsonPath("$.data[0].status").value("DECLINED"))
                .andExpect(jsonPath("$.data[0].responseNote").value("Court clash"));
        assertThat(postJson(lawyer, "/api/v1/portal-requests/slots/" + slot + "/cancel", "{}").getResponse().getStatus()).isEqualTo(409);
    }
}
