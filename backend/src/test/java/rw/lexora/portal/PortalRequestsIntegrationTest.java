package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

class PortalRequestsIntegrationTest extends ApiTestBase {
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private String name() { return "Pr" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String portalLogin(String staff, String clientId) throws Exception {
        MvcResult r = postJson(staff, "/api/v1/clients/" + clientId + "/portal-users",
                "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        Assertions.assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        User u = users.findById(uid).orElseThrow();
        return token(u);
    }

    private MvcResult send(String portal, String filename, byte[] bytes, String matterId) throws Exception {
        var req = multipart("/api/v1/portal/uploads").file(new MockMultipartFile("file", filename, "application/pdf", bytes));
        if (matterId != null) req.param("matterId", matterId);
        return mvc.perform(as(req, portal)).andReturn();
    }

    private String in(int days) { return Instant.now().plus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString(); }

    @Test
    void aClientDocumentIsHeldUntilStaffAcceptIt() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Up");
        String matter = createMatter(lawyer, client, "Upload matter");
        String portal = portalLogin(lawyer, client);

        MvcResult r = send(portal, "contract.pdf", PDF, matter);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        String uploadId = read(r, "$.data.id");

        // Not a document yet: the client's own document list and the firm's list are both unchanged.
        mvc.perform(as(get("/api/v1/portal/documents"), portal)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(as(get("/api/v1/documents?matterId=" + matter), lawyer)).andExpect(jsonPath("$.data.items.length()").value(0));
        mvc.perform(as(get("/api/v1/portal-requests/uploads"), lawyer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='%s')].status".formatted(uploadId)).value("PENDING"));

        postJson(lawyer, "/api/v1/portal-requests/uploads/" + uploadId + "/accept", "{'title':'Signed contract'}");
        mvc.perform(as(get("/api/v1/documents?matterId=" + matter), lawyer))
                .andExpect(jsonPath("$.data.items.length()").value(1)).andExpect(jsonPath("$.data.items[0].title").value("Signed contract"));
        mvc.perform(as(get("/api/v1/portal/documents"), portal)).andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(as(get("/api/v1/portal/uploads"), portal)).andExpect(jsonPath("$.data[0].status").value("ACCEPTED"));

        // A decision is final.
        assertThat(postJson(lawyer, "/api/v1/portal-requests/uploads/" + uploadId + "/accept", "{}").getResponse().getStatus()).isEqualTo(409);
        assertThat(postJson(lawyer, "/api/v1/portal-requests/uploads/" + uploadId + "/reject", "{'reason':'late'}").getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void rejectionNeedsAReasonAndTheClientSeesIt() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Rej");
        String portal = portalLogin(lawyer, client);
        String id = read(send(portal, "scan.pdf", PDF, null), "$.data.id");

        assertThat(postJson(lawyer, "/api/v1/portal-requests/uploads/" + id + "/reject", "{'reason':' '}").getResponse().getStatus()).isEqualTo(400);
        postJson(lawyer, "/api/v1/portal-requests/uploads/" + id + "/reject", "{'reason':'Unreadable scan'}");
        mvc.perform(as(get("/api/v1/portal/uploads"), portal)).andExpect(jsonPath("$.data[0].status").value("REJECTED"))
                .andExpect(jsonPath("$.data[0].reviewNote").value("Unreadable scan"));
        Integer docs = jdbc.queryForObject("select count(*) from portal_uploads where id = ?::uuid and document_id is not null", Integer.class, id);
        assertThat(docs).isZero();
    }

    @Test
    void uploadsAreValidatedAndScopedToTheClient() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c1 = createClient(lawyer, name(), "A");
        String c2 = createClient(lawyer, name(), "B");
        String otherMatter = createMatter(lawyer, c2, "Not yours");
        String p1 = portalLogin(lawyer, c1);
        String p2 = portalLogin(lawyer, c2);

        assertThat(send(p1, "run.exe", "MZ".getBytes(), null).getResponse().getStatus()).isEqualTo(400);
        assertThat(send(p1, "fake.pdf", "not a pdf".getBytes(), null).getResponse().getStatus()).isEqualTo(400);
        assertThat(send(p1, "a.pdf", PDF, otherMatter).getResponse().getStatus()).isEqualTo(404);

        String id = read(send(p1, "mine.pdf", PDF, null), "$.data.id");
        mvc.perform(as(get("/api/v1/portal/uploads"), p2)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(as(get("/api/v1/portal/uploads"), p1)).andExpect(jsonPath("$.data.length()").value(1));

        // Staff who cannot see the client's matter cannot decide on its uploads.
        String m1 = createMatter(lawyer, c1, "Private");
        String withMatter = read(send(p1, "m.pdf", PDF, m1), "$.data.id");
        String otherLawyer = token(user("LAWYER"));
        assertThat(postJson(otherLawyer, "/api/v1/portal-requests/uploads/" + withMatter + "/accept", "{}").getResponse().getStatus()).isEqualTo(404);
        mvc.perform(as(get("/api/v1/portal-requests/uploads"), otherLawyer))
                .andExpect(jsonPath("$.data[?(@.id=='%s')]".formatted(withMatter)).isEmpty());
        assertThat(id).isNotBlank();
    }

    @Test
    void thePortalAndTheQueueAreSeparateAreas() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Wall");
        String portal = portalLogin(lawyer, client);
        mvc.perform(as(get("/api/v1/portal/uploads"), lawyer)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/portal/appointments"), lawyer)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/portal-requests/uploads"), portal)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/portal-requests/appointments"), portal)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/portal/uploads")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/portal-requests/uploads")).andExpect(status().isUnauthorized());
        // Staff without PORTAL_MANAGE
        mvc.perform(as(get("/api/v1/portal-requests/uploads"), token(user("RECEPTIONIST")))).andExpect(status().isForbidden());
    }

    @Test
    void appointmentRequestsAreValidatedAndConfirmedOntoTheCalendar() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Appt");
        String matter = createMatter(lawyer, client, "Appt matter");
        String portal = portalLogin(lawyer, client);
        String other = portalLogin(lawyer, createClient(lawyer, name(), "Other"));
        String body = "{'preferredStart':'%s','durationMinutes':%d,'topic':'Review the draft'%s}";

        assertThat(postJson(portal, "/api/v1/portal/appointments", body.formatted(Instant.now().minus(1, ChronoUnit.DAYS), 30, "")).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(portal, "/api/v1/portal/appointments", body.formatted(in(2), 5, "")).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(portal, "/api/v1/portal/appointments", body.formatted(in(2), 30, ",'matterId':'" + UUID.randomUUID() + "'")).getResponse().getStatus()).isEqualTo(404);

        MvcResult r = postJson(portal, "/api/v1/portal/appointments", body.formatted(in(3), 45, ",'matterId':'" + matter + "'"));
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        String id = read(r, "$.data.id");

        mvc.perform(as(get("/api/v1/portal/appointments"), other)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(as(get("/api/v1/portal-requests/appointments"), lawyer))
                .andExpect(jsonPath("$.data[?(@.id=='%s')].topic".formatted(id)).value("Review the draft"));

        MvcResult c = postJson(lawyer, "/api/v1/portal-requests/appointments/" + id + "/confirm", "{'location':'Office','responseNote':'See you then'}");
        assertThat(c.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) read(c, "$.data.status")).isEqualTo("CONFIRMED");
        String eventId = read(c, "$.data.eventId");
        Integer events = jdbc.queryForObject("select count(*) from calendar_events where id = ?::uuid and event_type = 'APPOINTMENT' and client_id is not null",
                Integer.class, eventId);
        assertThat(events).isEqualTo(1);
        mvc.perform(as(get("/api/v1/portal/appointments"), portal)).andExpect(jsonPath("$.data[0].status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data[0].responseNote").value("See you then"));
        assertThat(postJson(lawyer, "/api/v1/portal-requests/appointments/" + id + "/decline", "{'reason':'x'}").getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void declineNeedsAReasonAndPendingRequestsAreCapped() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Cap");
        String portal = portalLogin(lawyer, client);
        String body = "{'preferredStart':'%s','durationMinutes':30,'topic':'Chat'}".formatted(in(5));
        String first = read(postJson(portal, "/api/v1/portal/appointments", body), "$.data.id");
        assertThat(postJson(lawyer, "/api/v1/portal-requests/appointments/" + first + "/decline", "{'reason':''}").getResponse().getStatus()).isEqualTo(400);
        postJson(lawyer, "/api/v1/portal-requests/appointments/" + first + "/decline", "{'reason':'Fully booked that week'}");
        mvc.perform(as(get("/api/v1/portal/appointments"), portal)).andExpect(jsonPath("$.data[0].status").value("DECLINED"));

        for (int i = 0; i < 10; i++) {
            assertThat(postJson(portal, "/api/v1/portal/appointments", body).getResponse().getStatus()).isEqualTo(201);
        }
        assertThat(postJson(portal, "/api/v1/portal/appointments", body).getResponse().getStatus()).isEqualTo(429);
    }
}
