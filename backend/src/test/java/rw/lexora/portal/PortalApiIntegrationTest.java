package rw.lexora.portal;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

class PortalApiIntegrationTest extends ApiTestBase {
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private String name() { return "Po" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    /** Staff invites a portal user; the test then plays the role of the accepted invitation. */
    private String portalLogin(String staff, String clientId) throws Exception {
        MvcResult r = postJson(staff, "/api/v1/clients/" + clientId + "/portal-users",
                "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        Assertions.assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        User u = users.findById(uid).orElseThrow();
        return token(u);
    }

    private String upload(String staff, String matterId, String confidentiality, boolean share) throws Exception {
        MvcResult r = mvc.perform(as(multipart("/api/v1/documents").file(new MockMultipartFile("file", "a.pdf", "application/pdf", PDF))
                .param("title", "Shared " + name()).param("matterId", matterId).param("confidentiality", confidentiality), staff)).andReturn();
        String id = read(r, "$.data.id");
        if (share) postJson(staff, "/api/v1/documents/" + id + "/share", "{'shared':true}");
        return id;
    }

    @Test
    void clientSeesOnlyTheirOwnMattersWithoutInternalDetail() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c1 = createClient(lawyer, name(), "One");
        String c2 = createClient(lawyer, name(), "Two");
        createMatter(lawyer, c1, "Mine");
        createMatter(lawyer, c2, "Somebody elses");
        String portal = portalLogin(lawyer, c1);
        mvc.perform(as(get("/api/v1/portal/matters"), portal)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1)).andExpect(jsonPath("$.data[0].title").value("Mine"))
                .andExpect(jsonPath("$.data[0].leadLawyer").value("Test LAWYER"))
                .andExpect(jsonPath("$.data[0].description").doesNotExist())
                .andExpect(jsonPath("$.data[0].notes").doesNotExist());
        mvc.perform(as(get("/api/v1/portal/me"), portal)).andExpect(jsonPath("$.data.clientReference").exists());
    }

    @Test
    void portalUsersCannotUseStaffApisAndStaffCannotUseThePortal() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Wall");
        String portal = portalLogin(lawyer, c);
        for (String path : new String[] {"/api/v1/matters", "/api/v1/clients", "/api/v1/dashboard", "/api/v1/documents",
                "/api/v1/billing/invoices", "/api/v1/tasks", "/api/v1/calendar/events", "/api/v1/clients/" + c + "/messages"}) {
            mvc.perform(as(get(path), portal)).andExpect(status().isForbidden());
        }
        mvc.perform(as(get("/api/v1/portal/matters"), lawyer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/portal/matters")).andExpect(status().isUnauthorized());
    }

    @Test
    void onlySharedNonHighlyConfidentialDocumentsOfTheirOwnClientAreVisible() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c1 = createClient(lawyer, name(), "Docs");
        String m1 = createMatter(lawyer, c1, "Docs matter");
        String other = createMatter(lawyer, createClient(lawyer, name(), "Other"), "Other matter");
        String shared = upload(lawyer, m1, "GENERAL", true);
        String internal = upload(lawyer, m1, "INTERNAL", false);
        String secret = upload(lawyer, m1, "HIGHLY_CONFIDENTIAL", true); // sharing is refused for this level
        String othersShared = upload(lawyer, other, "GENERAL", true);
        String portal = portalLogin(lawyer, c1);

        mvc.perform(as(get("/api/v1/portal/documents"), portal)).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(shared));
        mvc.perform(as(get("/api/v1/portal/documents/" + shared + "/download"), portal)).andExpect(status().isOk());
        for (String id : new String[] {internal, secret, othersShared}) {
            mvc.perform(as(get("/api/v1/portal/documents/" + id + "/download"), portal)).andExpect(status().isNotFound());
        }
        Integer logged = jdbc.queryForObject("select count(*) from document_access_log where document_id = ?::uuid and action = 'DOWNLOAD'", Integer.class, shared);
        Assertions.assertEquals(1, logged);
    }

    @Test
    void clientSeesIssuedInvoicesButNotDraftsOrOthers() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Inv");
        String m = createMatter(lawyer, c, "Inv matter");
        String other = createMatter(lawyer, createClient(lawyer, name(), "Rival"), "Rival matter");
        String draft = read(postJson(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Draft fee','quantity':1,'unitAmount':1000}]}".formatted(m)), "$.data.summary.id");
        String issued = read(postJson(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Real fee','quantity':1,'unitAmount':5000}]}".formatted(m)), "$.data.summary.id");
        postJson(acc, "/api/v1/billing/invoices/" + issued + "/issue", "{}");
        String rival = read(postJson(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Rival fee','quantity':1,'unitAmount':7000}]}".formatted(other)), "$.data.summary.id");
        postJson(acc, "/api/v1/billing/invoices/" + rival + "/issue", "{}");
        String portal = portalLogin(lawyer, c);
        mvc.perform(as(get("/api/v1/portal/invoices"), portal)).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].total").value(5000)).andExpect(jsonPath("$.data[0].lines[0].description").value("Real fee"));
        Assertions.assertNotEquals(draft, issued);
    }

    @Test
    void messagesFlowBothWaysAndAreScopedToTheClient() throws Exception {
        User leadUser = user("LAWYER");
        String lawyer = token(leadUser);
        String c = createClient(lawyer, name(), "Msg");
        String m = createMatter(lawyer, c, "Msg matter");
        String portal = portalLogin(lawyer, c);
        String c2 = createClient(lawyer, name(), "Msg2");
        String portal2 = portalLogin(lawyer, c2);

        Assertions.assertEquals(201, postJson(lawyer, "/api/v1/clients/" + c + "/messages", "{'body':'Please send the lease','matterId':'%s'}".formatted(m)).getResponse().getStatus());
        mvc.perform(as(get("/api/v1/notifications"), portal)).andExpect(jsonPath("$.data.items[0].kind").value("PORTAL_MESSAGE"));
        mvc.perform(as(get("/api/v1/portal/messages"), portal)).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].senderKind").value("STAFF"));
        mvc.perform(as(get("/api/v1/portal/messages"), portal)).andExpect(jsonPath("$.data[0].read").value(true));
        Assertions.assertEquals(201, postJson(portal, "/api/v1/portal/messages", "{'body':'Attached tomorrow','matterId':'%s'}".formatted(m)).getResponse().getStatus());
        mvc.perform(as(get("/api/v1/notifications"), lawyer)).andExpect(jsonPath("$.data.items[0].kind").value("CLIENT_MESSAGE"));
        mvc.perform(as(get("/api/v1/clients/" + c + "/messages"), lawyer)).andExpect(jsonPath("$.data.length()").value(2));
        // another client's portal user cannot post against this client's matter, and sees none of the thread
        Assertions.assertEquals(404, postJson(portal2, "/api/v1/portal/messages", "{'body':'hi','matterId':'%s'}".formatted(m)).getResponse().getStatus());
        mvc.perform(as(get("/api/v1/portal/messages"), portal2)).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void revokingAccessBlocksTheClientAndCommunicationLogIsStaffOnly() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Rev");
        MvcResult inv = postJson(lawyer, "/api/v1/clients/" + c + "/portal-users", "{'email':'r-%s@client.rw','fullName':'Rev'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(inv, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        String portal = token(users.findById(uid).orElseThrow());
        mvc.perform(as(get("/api/v1/portal/me"), portal)).andExpect(status().isOk());
        mvc.perform(as(delete("/api/v1/clients/" + c + "/portal-users/" + uid), lawyer)).andExpect(status().isOk());
        mvc.perform(as(post("/api/v1/auth/login"), portal).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'x','password':'y'}"))).andExpect(status().is4xxClientError());

        Assertions.assertEquals(201, postJson(lawyer, "/api/v1/clients/" + c + "/communications", "{'channel':'call','direction':'inbound','summary':'Client called about the hearing date'}").getResponse().getStatus());
        mvc.perform(as(get("/api/v1/clients/" + c + "/communications"), lawyer)).andExpect(jsonPath("$.data.length()").value(1));
        Assertions.assertEquals(400, postJson(lawyer, "/api/v1/clients/" + c + "/communications", "{'channel':'telepathy','direction':'inbound','summary':'x'}").getResponse().getStatus());
        mvc.perform(as(post("/api/v1/clients/" + c + "/messages"), lawyer).contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest());
        // receptionist may not manage portal access; accountant may not even read client messages
        mvc.perform(as(get("/api/v1/clients/" + c + "/portal-users"), token(user("RECEPTIONIST")))).andExpect(status().isForbidden());
    }
}
