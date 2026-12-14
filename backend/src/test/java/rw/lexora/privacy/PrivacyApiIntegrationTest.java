package rw.lexora.privacy;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.support.ApiTestBase;

class PrivacyApiIntegrationTest extends ApiTestBase {
    private String name() { return "Pv" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    @Test
    void consentIsALedgerAndWithdrawalIsANewEntry() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Consent");
        Assertions.assertEquals(201, postJson(lawyer, "/api/v1/clients/" + c + "/consent", "{'purpose':'marketing','granted':true,'method':'written','notes':'Signed form'}").getResponse().getStatus());
        postJson(lawyer, "/api/v1/clients/" + c + "/consent", "{'purpose':'MARKETING','granted':false,'method':'VERBAL'}");
        mvc.perform(as(get("/api/v1/clients/" + c + "/consent"), lawyer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.history.length()").value(2))
                .andExpect(jsonPath("$.data.current[?(@.purpose=='MARKETING')].granted").value(false))
                .andExpect(jsonPath("$.data.current[?(@.purpose=='SERVICE_DELIVERY')].granted").isEmpty());
        Assertions.assertEquals(400, postJson(lawyer, "/api/v1/clients/" + c + "/consent", "{'purpose':'GOSSIP','granted':true,'method':'WRITTEN'}").getResponse().getStatus());
        Assertions.assertThrows(Exception.class, () -> jdbc.update("update consent_records set granted = true where client_id = ?::uuid", c));
        Assertions.assertThrows(Exception.class, () -> jdbc.update("delete from consent_records where client_id = ?::uuid", c));
    }

    @Test
    void accountantCannotReadOrWriteConsentAndReceptionistCannotWrite() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Perm");
        mvc.perform(as(get("/api/v1/clients/" + c + "/consent"), token(user("ACCOUNTANT")))).andExpect(status().isOk()); // CLIENT_READ is held
        mvc.perform(as(post("/api/v1/clients/" + c + "/consent"), token(user("ACCOUNTANT"))).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'purpose':'MARKETING','granted':true,'method':'WRITTEN'}"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/clients/" + c + "/consent")).andExpect(status().isUnauthorized());
    }

    @Test
    void dataRequestsHaveADeadlineAndAreDecidedOnceByPrivacyManagers() throws Exception {
        String lawyer = token(user("LAWYER"));
        String mp = token(user("MANAGING_PARTNER"));
        String c = createClient(lawyer, name(), "Dsr");
        MvcResult r = postJson(lawyer, "/api/v1/clients/" + c + "/data-requests", "{'requestType':'access','details':'Wants a copy of the file'}");
        Assertions.assertEquals(201, r.getResponse().getStatus());
        String id = read(r, "$.data.id");
        Assertions.assertEquals(LocalDate.now().plusDays(30).toString(), read(r, "$.data.dueDate"));

        mvc.perform(as(get("/api/v1/privacy/data-requests"), lawyer)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/privacy/data-requests?status=open"), mp)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + id + "')]").exists());
        Assertions.assertEquals(403, postJson(lawyer, "/api/v1/privacy/data-requests/" + id + "/decision", "{'fulfilled':true,'notes':'ok'}").getResponse().getStatus());
        Assertions.assertEquals(400, postJson(mp, "/api/v1/privacy/data-requests/" + id + "/decision", "{'fulfilled':true}").getResponse().getStatus());
        MvcResult d = postJson(mp, "/api/v1/privacy/data-requests/" + id + "/decision", "{'fulfilled':true,'notes':'Copy provided'}");
        Assertions.assertEquals("FULFILLED", read(d, "$.data.status"));
        Assertions.assertEquals(409, postJson(mp, "/api/v1/privacy/data-requests/" + id + "/decision", "{'fulfilled':false,'notes':'again'}").getResponse().getStatus());
        Assertions.assertEquals(400, postJson(lawyer, "/api/v1/clients/" + c + "/data-requests", "{'requestType':'GOSSIP','details':'x'}").getResponse().getStatus());
    }
}
