package rw.lexora.conflicts;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** A clearance does not last for ever, belongs to one client, and parties added later are watched. */
class ConflictFreshnessIntegrationTest extends ApiTestBase {
    private String uniq() { return "Fq" + UUID.randomUUID().toString().replace("-", "").substring(0, 12); }

    private String check(int daysOld, String clientId) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into conflict_checks (id, reference, requested_by, client_id, status, created_at)
                select ?, ?, id, ?::uuid, 'NO_MATCHES', now() - make_interval(days => ?) from users limit 1
                """, id, "CC-F-" + id.toString().substring(0, 8), clientId, daysOld);
        return id.toString();
    }

    private org.springframework.test.web.servlet.ResultActions open(String token, String client, String checkId) throws Exception {
        return mvc.perform(as(post("/api/v1/matters"), token).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'Fresh','clientId':'%s','categoryId':'%s','conflictCheckId':'%s'}".formatted(client, firstCategoryId(token), checkId))));
    }

    private long told(User u) {
        return jdbc.queryForObject("select count(*) from notifications where user_id = ? and kind = 'CONFLICT_WATCH'", Long.class, u.getId());
    }

    private void addParty(String token, String matter, String name) throws Exception {
        mvc.perform(as(post("/api/v1/matters/" + matter + "/parties"), token).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'type':'OPPOSING_PARTY','name':'%s'}".formatted(name)))).andExpect(status().isCreated());
    }
    @Test
    void aCheckFromAMonthAgoIsRefused() throws Exception {
        String t = token(user("LAWYER"));
        String client = createClient(t, uniq(), "Old");
        open(t, client, check(40, null)).andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("CONFLICT_CHECK_STALE"));
        open(t, client, check(5, null)).andExpect(status().isCreated());
    }
    @Test
    void aCheckRunForAnotherClientIsRefused() throws Exception {
        String t = token(user("LAWYER"));
        String a = createClient(t, uniq(), "A");
        String b = createClient(t, uniq(), "B");
        open(t, b, check(1, a)).andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("CONFLICT_CHECK_OTHER_CLIENT"));
        open(t, a, check(1, a)).andExpect(status().isCreated());
    }

    @Test
    void theQuickLookupFindsAnExistingClientAndRecordsNothing() throws Exception {
        String t = token(user("LAWYER"));
        String name = uniq();
        createClient(t, name, "Holdings");
        long before = jdbc.queryForObject("select count(*) from conflict_checks", Long.class);
        mvc.perform(as(get("/api/v1/conflicts/checks/quick?name=" + name + " Holdings"), t)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].entityType").value("CLIENT"));
        mvc.perform(as(get("/api/v1/conflicts/checks/quick?name=" + uniq()), t)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(as(get("/api/v1/conflicts/checks/quick?name=ab"), t)).andExpect(jsonPath("$.data.length()").value(0));
        Assertions.assertEquals(before, (long) jdbc.queryForObject("select count(*) from conflict_checks", Long.class));
        mvc.perform(get("/api/v1/conflicts/checks/quick?name=" + name)).andExpect(status().isUnauthorized());
    }
    @Test
    void aPartyResemblingAnotherClientTellsTheReviewers() throws Exception {
        User partner = user("MANAGING_PARTNER");
        String t = token(user("LAWYER"));
        String name = uniq();
        createClient(t, name, "Holdings");
        String matter = createMatter(t, createClient(t, uniq(), "Mine"), "Late party");
        addParty(t, matter, name + " Holdings");
        Assertions.assertEquals(1, told(partner));
    }

    @Test
    void anUnrelatedPartyTellsNobody() throws Exception {
        User partner = user("MANAGING_PARTNER");
        String t = token(user("LAWYER"));
        String matter = createMatter(t, createClient(t, uniq(), "Mine"), "Late party");
        addParty(t, matter, uniq());
        Assertions.assertEquals(0, told(partner));
    }

    @Test
    void aPartyNamedLikeTheMattersOwnClientIsNotFlagged() throws Exception {
        User partner = user("MANAGING_PARTNER");
        String t = token(user("LAWYER"));
        String name = uniq();
        String matter = createMatter(t, createClient(t, name, "Own"), "Own client");
        addParty(t, matter, name + " Own");
        Assertions.assertEquals(0, told(partner));
    }
}
