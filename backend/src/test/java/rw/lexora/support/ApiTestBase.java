package rw.lexora.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.jayway.jsonpath.JsonPath;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.TestcontainersConfiguration;
import rw.lexora.identity.auth.CapturingMessageSender;
import rw.lexora.identity.domain.User;
import rw.lexora.identity.domain.UserStatus;
import rw.lexora.identity.persistence.RoleRepository;
import rw.lexora.identity.persistence.UserRepository;

/** Shared fixtures for HTTP-level integration tests: real PostgreSQL/Redis via Testcontainers, real security chain. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, CapturingMessageSender.Config.class})
public abstract class ApiTestBase {
    protected static final String PW = "Str0ngPassw0rd!";

    @Autowired protected MockMvc mvc;
    @Autowired protected UserRepository users;
    @Autowired protected RoleRepository roles;
    @Autowired protected PasswordEncoder encoder;
    @Autowired protected JdbcTemplate jdbc;

    protected User user(String roleCode) {
        User u = new User();
        u.setEmail("u-" + UUID.randomUUID() + "@test.rw");
        u.setFullName("Test " + roleCode);
        u.setPasswordHash(encoder.encode(PW));
        u.setStatus(UserStatus.ACTIVE);
        u.setRoles(Set.of(roles.findByCode(roleCode).orElseThrow()));
        return users.save(u);
    }

    protected String token(User u) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(u.getEmail(), PW))).andReturn();
        return JsonPath.read(r.getResponse().getContentAsString(), "$.data.accessToken");
    }

    protected static <B extends org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder<B>> B as(B b, String token) {
        return b.header("Authorization", "Bearer " + token);
    }

    protected static String json(String s) { return s.replace('\'', '"'); }

    protected static <T> T read(MvcResult r, String path) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), path);
    }

    /** Creates an individual client through the API and returns its id. */
    protected String createClient(String token, String first, String last) throws Exception {
        MvcResult r = mvc.perform(as(post("/api/v1/clients?confirmDuplicate=true"), token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json("{'type':'INDIVIDUAL','firstName':'%s','lastName':'%s'}".formatted(first, last)))).andReturn();
        return read(r, "$.data.id");
    }

    protected String firstCategoryId(String token) throws Exception {
        MvcResult r = mvc.perform(as(get("/api/v1/matter-categories"), token)).andReturn();
        return read(r, "$.data[0].id");
    }

    /** Inserts a conflict check that has no matches, so a matter can be opened with it. */
    protected String clearedConflictCheck() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into conflict_checks (id, reference, requested_by, status) select ?, ?, id, 'NO_MATCHES' from users limit 1",
                id, "CC-T-" + id.toString().substring(0, 8));
        return id.toString();
    }

    /** Creates a matter led by the caller and returns its id. */
    protected String createMatter(String token, String clientId, String title) throws Exception {
        MvcResult r = mvc.perform(as(post("/api/v1/matters"), token).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'%s','clientId':'%s','categoryId':'%s','conflictCheckId':'%s'}"
                        .formatted(title, clientId, firstCategoryId(token), clearedConflictCheck())))).andReturn();
        return read(r, "$.data.id");
    }
}
