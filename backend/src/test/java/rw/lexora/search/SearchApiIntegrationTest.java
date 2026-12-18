package rw.lexora.search;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.support.ApiTestBase;

/** One search box over everything the caller may read, and nothing they may not. */
class SearchApiIntegrationTest extends ApiTestBase {
    private String word() { return "Zq" + UUID.randomUUID().toString().replace("-", "").substring(0, 12); }

    private List<String> types(String token, String q) throws Exception {
        String body = mvc.perform(as(get("/api/v1/search?q=" + q), token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.groups[*].type");
    }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }
    @Test
    void aLawyerFindsTheirClientAndMatterByOneWord() throws Exception {
        String t = token(user("LAWYER"));
        String w = word();
        String client = createClient(t, w, "Holdings");
        createMatter(t, client, w + " land dispute");
        mvc.perform(as(get("/api/v1/search?q=" + w), t)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.groups[?(@.type=='CLIENT')].hits[0].id").value(client))
                .andExpect(jsonPath("$.data.groups[?(@.type=='MATTER')].hits[0].title").value(w + " land dispute"));
    }

    @Test
    void aShortOrEmptyQueryFindsNothing() throws Exception {
        String t = token(user("LAWYER"));
        Assertions.assertTrue(types(t, "a").isEmpty());
        Assertions.assertTrue(types(t, "").isEmpty());
    }
    @Test
    void aLawyerDoesNotFindAnotherLawyersMatter() throws Exception {
        String owner = token(user("LAWYER"));
        String other = token(user("LAWYER"));
        String w = word();
        createMatter(owner, createClient(owner, w, "Private"), w + " confidential matter");
        Assertions.assertTrue(types(owner, w).contains("MATTER"));
        Assertions.assertFalse(types(other, w).contains("MATTER"), "matter access rules apply to search");
    }

    @Test
    void aPartnerWhoMayReadAllMattersFindsIt() throws Exception {
        String owner = token(user("LAWYER"));
        String partner = token(user("MANAGING_PARTNER"));
        String w = word();
        createMatter(owner, createClient(owner, w, "Firm"), w + " matter");
        Assertions.assertTrue(types(partner, w).contains("MATTER"));
    }
    @Test
    void anAccountantFindsInvoicesButNotMatters() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String w = word();
        String client = createClient(lawyer, w, "Billing");
        String matter = createMatter(lawyer, client, w + " matter");
        String inv = read(postJson(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':50000}]}".formatted(matter)), "$.data.summary.id");
        postJson(acc, "/api/v1/billing/invoices/" + inv + "/issue", "{}");
        List<String> types = types(acc, w);
        Assertions.assertTrue(types.contains("INVOICE"), types.toString());
        Assertions.assertFalse(types.contains("MATTER"));
    }

    @Test
    void aReceptionistSearchesOnlyWhatTheirRoleAllows() throws Exception {
        String lawyer = token(user("LAWYER"));
        String rec = token(user("RECEPTIONIST"));
        String w = word();
        createMatter(lawyer, createClient(lawyer, w, "Front"), w + " matter");
        List<String> types = types(rec, w);
        Assertions.assertTrue(types.contains("CLIENT"));
        Assertions.assertFalse(types.contains("MATTER"));
        Assertions.assertFalse(types.contains("INVOICE"));
    }
    @Test
    void aPortalClientAndAnonymousCallersAreRefused() throws Exception {
        String staff = token(user("LAWYER"));
        String c = createClient(staff, word(), "Portal");
        MvcResult r = postJson(staff, "/api/v1/clients/" + c + "/portal-users", "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        String portal = token(users.findById(uid).orElseThrow());
        mvc.perform(as(get("/api/v1/search?q=anything"), portal)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/search?q=anything")).andExpect(status().isUnauthorized());
    }

    @Test
    void percentAndUnderscoreAreNotWildcards() throws Exception {
        String t = token(user("LAWYER"));
        createClient(t, word(), "Plain");
        Assertions.assertTrue(types(t, "%25%25%25").isEmpty());
    }
}
