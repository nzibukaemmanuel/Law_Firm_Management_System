package rw.lexora.clients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.io.ByteArrayOutputStream;
import java.util.UUID;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import rw.lexora.support.ApiTestBase;

class ClientImportIntegrationTest extends ApiTestBase {
    private static final String[] HEAD = {"Type", "First name", "Last name", "National ID", "Company name",
            "Registration number", "Email", "Phone", "City", "Country"};

    private static byte[] workbook(String[]... rows) throws Exception {
        try (var wb = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            Sheet s = wb.createSheet("Clients");
            Row h = s.createRow(0);
            for (int i = 0; i < HEAD.length; i++) h.createCell(i).setCellValue(HEAD[i]);
            for (int r = 0; r < rows.length; r++) {
                Row row = s.createRow(r + 1);
                for (int c = 0; c < rows[r].length; c++) row.createCell(c).setCellValue(rows[r][c]);
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static String u() { return UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MockMultipartFile file(byte[] bytes) {
        return new MockMultipartFile("file", "clients.xlsx", "application/octet-stream", bytes);
    }

    @Test
    void dryRunReportsRowsWithoutWritingAnything() throws Exception {
        String t = token(user("ADMINISTRATOR"));
        String last = "Imp" + u();
        String email = "import-" + u() + "@test.rw";
        byte[] wb = workbook(new String[]{"INDIVIDUAL", "Aline", last, "", "", "", email, "0780000000", "Kigali", "Rwanda"},
                new String[]{"CORPORATE", "", "", "", "", "", "", "", "", ""},
                new String[]{"BOGUS", "x", "y"});
        mvc.perform(as(multipart("/api/v1/clients/import").file(file(wb)), t)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dryRun").value(true))
                .andExpect(jsonPath("$.data.imported").value(1))
                .andExpect(jsonPath("$.data.errors").value(2))
                .andExpect(jsonPath("$.data.rows[0].outcome").value("WOULD_IMPORT"));
        Integer n = jdbc.queryForObject("select count(*) from clients where last_name = ?", Integer.class, last);
        assertThat(n).isZero();
    }

    @Test
    void realImportCreatesClientsAndNeverOverwritesOrDuplicates() throws Exception {
        String t = token(user("ADMINISTRATOR"));
        String last = "Real" + u();
        String nid = "9" + System.nanoTime();
        byte[] wb = workbook(
                new String[]{"INDIVIDUAL", "Jean", last, nid, "", "", "", "", "Huye", "Rwanda"},
                new String[]{"INDIVIDUAL", "Jean", last, nid, "", "", "", "", "Huye", "Rwanda"}); // repeated in file
        mvc.perform(as(multipart("/api/v1/clients/import").file(file(wb)).param("dryRun", "false"), t))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imported").value(1))
                .andExpect(jsonPath("$.data.duplicates").value(1))
                .andExpect(jsonPath("$.data.rows[0].reference").value(org.hamcrest.Matchers.startsWith("CL-")));
        // importing the same file again must not create or change anything
        mvc.perform(as(multipart("/api/v1/clients/import").file(file(wb)).param("dryRun", "false"), t))
                .andExpect(jsonPath("$.data.imported").value(0))
                .andExpect(jsonPath("$.data.duplicates").value(2));
        assertThat(jdbc.queryForObject("select count(*) from clients where last_name = ?", Integer.class, last)).isEqualTo(1);
    }

    @Test
    void wrongHeadersAndWrongFilesAreRejected() throws Exception {
        String t = token(user("ADMINISTRATOR"));
        try (var wb = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            wb.createSheet("x").createRow(0).createCell(0).setCellValue("Name");
            wb.write(out);
            mvc.perform(as(multipart("/api/v1/clients/import").file(file(out.toByteArray())), t))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("INVALID_TEMPLATE"));
        }
        mvc.perform(as(multipart("/api/v1/clients/import")
                        .file(new MockMultipartFile("file", "x.xlsx", "x", "not a zip".getBytes())), t))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("FILE_CONTENT_MISMATCH"));
        mvc.perform(as(multipart("/api/v1/clients/import")
                        .file(new MockMultipartFile("file", "x.csv", "text/csv", "a,b".getBytes())), t))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("FILE_TYPE_NOT_ALLOWED"));
    }

    @Test
    void templateDownloadsAndRoundTripsThroughImport() throws Exception {
        String t = token(user("ADMINISTRATOR"));
        byte[] tpl = mvc.perform(as(get("/api/v1/clients/import-template"), t)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(tpl).isNotEmpty();
        // the template includes two example rows: a dry run must read them as valid or duplicate, not as a bad template
        mvc.perform(as(multipart("/api/v1/clients/import").file(file(tpl)), t)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2));
    }

    @Test
    void onlyAuthorisedRolesMayImport() throws Exception {
        byte[] wb = workbook();
        mvc.perform(as(multipart("/api/v1/clients/import").file(file(wb)), token(user("LAWYER"))))
                .andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/clients/import-template"), token(user("RECEPTIONIST")))).andExpect(status().isForbidden());
    }
}
