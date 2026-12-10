package rw.lexora;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@org.springframework.test.context.ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class LexoraBackendApplicationTests {

    @Autowired MockMvc mvc;
    @Autowired DataSource dataSource;

    @Test
    void publicSystemInfoIsAvailableAndCarriesCorrelationId() throws Exception {
        mvc.perform(get("/api/v1/system/info"))
           .andExpect(status().isOk())
           .andExpect(header().exists("X-Correlation-Id"))
           .andExpect(jsonPath("$.success").value(true))
           .andExpect(jsonPath("$.data.product").value("Lexora"));
    }

    @Test
    void protectedEndpointsRejectAnonymousRequests() throws Exception {
        mvc.perform(get("/api/v1/clients")).andExpect(status().isUnauthorized());
    }

    @Test
    void seededRolesExistAndAuditLogIsAppendOnly() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForObject("select count(*) from roles", Integer.class)).isEqualTo(6);
        jdbc.update("insert into audit_log(action) values ('TEST')");
        org.junit.jupiter.api.Assertions.assertThrows(Exception.class,
            () -> jdbc.update("delete from audit_log"));
    }
}
