package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** Files on secure messages, both directions. */
class MessageAttachmentIntegrationTest extends ApiTestBase {
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private String name() { return "Ma" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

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

    private MvcResult attach(String token, String path, String filename, byte[] bytes) throws Exception {
        return mvc.perform(as(multipart(path).file(new MockMultipartFile("file", filename, "application/pdf", bytes)), token)).andReturn();
    }

    @Test
    void filesTravelBothWaysAndAreRemovedWithTheMessage() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Att");
        String portal = portalLogin(lawyer, client);

        // client -> firm
        String m1 = read(postJson(portal, "/api/v1/portal/messages", "{'body':'Here is my ID'}"), "$.data.id");
        MvcResult a = attach(portal, "/api/v1/portal/messages/" + m1 + "/attachments", "id.pdf", PDF);
        assertThat(a.getResponse().getStatus()).isEqualTo(201);
        String att = read(a, "$.data.id");
        mvc.perform(as(get("/api/v1/clients/" + client + "/messages"), lawyer))
                .andExpect(jsonPath("$.data[?(@.id=='" + m1 + "')].attachments[0].filename").value("id.pdf"));
        MvcResult dl = mvc.perform(as(get("/api/v1/clients/" + client + "/messages/attachments/" + att), lawyer)).andExpect(status().isOk()).andReturn();
        assertThat(dl.getResponse().getContentAsByteArray()).isEqualTo(PDF);
        assertThat(dl.getResponse().getHeader("Content-Disposition")).contains("attachment");

        // firm -> client
        String m2 = read(postJson(lawyer, "/api/v1/clients/" + client + "/messages", "{'body':'Please sign'}"), "$.data.id");
        String att2 = read(attach(lawyer, "/api/v1/clients/" + client + "/messages/" + m2 + "/attachments", "form.pdf", PDF), "$.data.id");
        mvc.perform(as(get("/api/v1/portal/messages"), portal))
                .andExpect(jsonPath("$.data[?(@.id=='" + m2 + "')].attachments[0].filename").value("form.pdf"));
        mvc.perform(as(get("/api/v1/portal/messages/attachments/" + att2), portal)).andExpect(status().isOk());

        // rules: only the author attaches; type and content are checked; at most five
        assertThat(attach(portal, "/api/v1/portal/messages/" + m2 + "/attachments", "x.pdf", PDF).getResponse().getStatus()).isEqualTo(404);
        assertThat(attach(lawyer, "/api/v1/clients/" + client + "/messages/" + m1 + "/attachments", "x.pdf", PDF).getResponse().getStatus()).isEqualTo(404);
        assertThat(attach(portal, "/api/v1/portal/messages/" + m1 + "/attachments", "x.exe", PDF).getResponse().getStatus()).isEqualTo(400);
        assertThat(attach(portal, "/api/v1/portal/messages/" + m1 + "/attachments", "fake.pdf", "not a pdf".getBytes()).getResponse().getStatus()).isEqualTo(400);
        for (int i = 0; i < 4; i++) assertThat(attach(portal, "/api/v1/portal/messages/" + m1 + "/attachments", "n" + i + ".pdf", PDF).getResponse().getStatus()).isEqualTo(201);
        assertThat(attach(portal, "/api/v1/portal/messages/" + m1 + "/attachments", "n6.pdf", PDF).getResponse().getStatus()).isEqualTo(400);

        // another client cannot reach the file
        String other = createClient(lawyer, name(), "Oth");
        String otherPortal = portalLogin(lawyer, other);
        mvc.perform(as(get("/api/v1/portal/messages/attachments/" + att), otherPortal)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/clients/" + other + "/messages/attachments/" + att), lawyer)).andExpect(status().isNotFound());

        // deleting the message removes its files
        assertThat(jdbc.queryForObject("select count(*) from message_attachments where message_id = ?::uuid", Integer.class, m1)).isEqualTo(5);
        mvc.perform(as(post("/api/v1/clients/" + client + "/messages/" + m1 + "/delete"), token(user("MANAGING_PARTNER")))
                .contentType(MediaType.APPLICATION_JSON).content(json("{'reason':'sent by mistake'}"))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from message_attachments where message_id = ?::uuid", Integer.class, m1)).isEqualTo(0);
        mvc.perform(as(get("/api/v1/portal/messages/attachments/" + att), portal)).andExpect(status().isNotFound());
    }
}
