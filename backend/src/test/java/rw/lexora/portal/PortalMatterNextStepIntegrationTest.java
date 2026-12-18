package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** The client sees the next step the firm wrote and the next hearing, and can put a hearing in their own calendar. */
class PortalMatterNextStepIntegrationTest extends ApiTestBase {
    private String name() { return "Ns" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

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

    private MvcResult put(String token, String path, String body) throws Exception {
        return mvc.perform(as(put(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String hearing(String lawyer, String matter, int days, String title, String court) throws Exception {
        return read(postJson(lawyer, "/api/v1/calendar/events", "{'eventType':'HEARING','title':'%s','matterId':'%s','startsAt':'%s','court':'%s'}"
                .formatted(title, matter, Instant.now().plus(days, ChronoUnit.DAYS), court)), "$.data.id");
    }
}
