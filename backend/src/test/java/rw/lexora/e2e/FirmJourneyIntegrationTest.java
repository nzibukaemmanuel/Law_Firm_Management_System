package rw.lexora.e2e;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** One realistic path through every module, as the different people at the firm would walk it. */
class FirmJourneyIntegrationTest extends ApiTestBase {
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    @Test
    void fromIntakeToPaymentAcrossTheWholeSystem() throws Exception {
        User leadUser = user("LAWYER");
        String lawyer = token(leadUser);
        String accountant = token(user("ACCOUNTANT"));
        String partner = token(user("MANAGING_PARTNER"));
        String first = "Jr" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        // intake: client, conflict check, matter
        String client = createClient(lawyer, first, "Journey");
        MvcResult check = postJson(lawyer, "/api/v1/conflicts/checks", "{'purpose':'New instruction','subjects':[{'name':'%s Journey','role':'PROSPECTIVE_CLIENT'}]}".formatted(first));
        Assertions.assertEquals(201, check.getResponse().getStatus());
        String matter = createMatter(lawyer, client, "Journey matter");

        // work: document shared with client, hearing, task, time
        String doc = read(mvc.perform(as(multipart("/api/v1/documents").file(new MockMultipartFile("file", "letter.pdf", "application/pdf", PDF))
                .param("title", "Engagement letter").param("matterId", matter).param("confidentiality", "GENERAL"), lawyer)).andReturn(), "$.data.id");
        postJson(lawyer, "/api/v1/documents/" + doc + "/share", "{'shared':true}");
        Assertions.assertEquals(201, postJson(lawyer, "/api/v1/calendar/events", "{'eventType':'HEARING','title':'First hearing','matterId':'%s','startsAt':'%s'}"
                .formatted(matter, Instant.now().plus(10, ChronoUnit.DAYS))).getResponse().getStatus());
        Assertions.assertEquals(201, postJson(lawyer, "/api/v1/tasks", "{'title':'Prepare bundle','assigneeId':'%s','matterId':'%s'}".formatted(leadUser.getId(), matter)).getResponse().getStatus());
        String time = read(postJson(lawyer, "/api/v1/billing/time-entries", "{'matterId':'%s','workDate':'%s','hours':3,'hourlyRate':50000,'billable':true,'description':'Drafting'}"
                .formatted(matter, LocalDate.now())), "$.data.id");

        // billing: accountant invoices the time with 18% tax and issues it
        String inv = read(postJson(accountant, "/api/v1/billing/invoices", "{'matterId':'%s','taxRate':18,'dueDate':'%s','timeEntryIds':['%s']}"
                .formatted(matter, LocalDate.now().plusDays(30), time)), "$.data.summary.id");
        mvc.perform(as(post("/api/v1/billing/invoices/" + inv + "/issue"), accountant)).andExpect(status().isOk());

        // the client gets portal access and sees exactly their own file
        MvcResult invite = postJson(lawyer, "/api/v1/clients/" + client + "/portal-users", "{'email':'j-%s@client.rw','fullName':'Journey Client'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(invite, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        String portal = token(users.findById(uid).orElseThrow());
        mvc.perform(as(get("/api/v1/portal/matters"), portal)).andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(as(get("/api/v1/portal/documents"), portal)).andExpect(jsonPath("$.data[0].title").value("Engagement letter"));
        mvc.perform(as(get("/api/v1/portal/invoices"), portal)).andExpect(jsonPath("$.data[0].total").value(177000));
        postJson(lawyer, "/api/v1/clients/" + client + "/messages", "{'body':'Your invoice is ready'}");
        mvc.perform(as(get("/api/v1/portal/messages"), portal)).andExpect(jsonPath("$.data.length()").value(1));

        // payment in two instalments, then paid in full
        for (String[] p : new String[][] {{"100000", "j-key-0001"}, {"77000", "j-key-0002"}}) {
            Assertions.assertEquals(200, postJson(accountant, "/api/v1/billing/invoices/" + inv + "/payments",
                    "{'amount':%s,'method':'MOBILE_MONEY','reference':'MM-%s','paidOn':'%s','idempotencyKey':'%s'}".formatted(p[0], p[1], LocalDate.now(), p[1])).getResponse().getStatus());
        }
        mvc.perform(as(get("/api/v1/billing/invoices/" + inv), accountant)).andExpect(jsonPath("$.data.summary.status").value("PAID"));

        // oversight: dashboard, reports and the audit trail all reflect the work
        mvc.perform(as(get("/api/v1/dashboard"), lawyer)).andExpect(jsonPath("$.data.matters.total").value(1))
                .andExpect(jsonPath("$.data.myTasks.open").value(1)).andExpect(jsonPath("$.data.upcoming.length()").value(0));
        mvc.perform(as(get("/api/v1/reports/finance"), partner)).andExpect(status().isOk());
        Integer audited = jdbc.queryForObject("select count(*) from audit_log where action in ('INVOICE_ISSUED','PAYMENT_RECORDED','PORTAL_ACCESS_GRANTED','DOCUMENT_SHARED') "
                + "and (entity_id = ? or entity_id = ? or entity_id = ?)", Integer.class, inv, client, doc);
        Assertions.assertTrue(audited >= 4, "audit rows: " + audited);
    }
}
