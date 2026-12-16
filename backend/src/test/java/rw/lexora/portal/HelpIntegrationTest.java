package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

class HelpIntegrationTest extends ApiTestBase {
    private String name() { return "Hp" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b, String token, String body) throws Exception {
        return mvc.perform(as(b, token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String portalLogin(String staff, String clientId) throws Exception {
        MvcResult r = send(post("/api/v1/clients/" + clientId + "/portal-users"), staff, "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        User u = users.findById(uid).orElseThrow();
        return token(u);
    }

    @Test
    void staffEditTheCardAndClientsSeeItWithTheirOwnLawyers() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Help");
        createMatter(lawyer, client, "Help matter");
        String portal = portalLogin(lawyer, client);

        assertThat(send(put("/api/v1/portal-requests/contact-card"), lawyer,
                "{'phone':'+250 788 123 456','email':'hello@firm.rw','address':'KG 7 Ave, Kigali','hours':'Mon-Fri 8:00-17:00','urgentNote':'For urgent hearings phone us'}")
                .getResponse().getStatus()).isEqualTo(200);
        mvc.perform(as(get("/api/v1/portal/help"), portal)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.phone").value("+250 788 123 456")).andExpect(jsonPath("$.data.card.hours").value("Mon-Fri 8:00-17:00"))
                .andExpect(jsonPath("$.data.lawyers[0].name").value("Test LAWYER")).andExpect(jsonPath("$.data.lawyers[0].email").exists());
        // another client with no matters sees the card but no lawyers
        String other = portalLogin(lawyer, createClient(lawyer, name(), "Oth"));
        mvc.perform(as(get("/api/v1/portal/help"), other)).andExpect(jsonPath("$.data.lawyers.length()").value(0)).andExpect(jsonPath("$.data.card.email").value("hello@firm.rw"));
    }

    @Test
    void validationAndPermissions() throws Exception {
        String lawyer = token(user("LAWYER"));
        String portal = portalLogin(lawyer, createClient(lawyer, name(), "Perm"));
        assertThat(send(put("/api/v1/portal-requests/contact-card"), lawyer, "{'phone':'abc'}").getResponse().getStatus()).isEqualTo(400);
        assertThat(send(put("/api/v1/portal-requests/contact-card"), lawyer, "{'email':'nope'}").getResponse().getStatus()).isEqualTo(400);
        assertThat(send(put("/api/v1/portal-requests/contact-card"), portal, "{}").getResponse().getStatus()).isEqualTo(403);
        mvc.perform(as(get("/api/v1/portal-requests/contact-card"), token(user("ACCOUNTANT")))).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/portal/help"), lawyer)).andExpect(status().isForbidden());
    }
}
