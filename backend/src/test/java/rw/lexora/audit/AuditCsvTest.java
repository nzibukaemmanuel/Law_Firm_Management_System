package rw.lexora.audit;

import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class AuditCsvTest {
    @Test
    void cellsAreQuotedAndFormulasDefused() {
        Assertions.assertEquals("\"a\"\"b\"", AuditCsv.cell("a\"b"));
        Assertions.assertEquals("\"'=1+1\"", AuditCsv.cell("=1+1"));
        Assertions.assertEquals("\"'-2\"", AuditCsv.cell("-2"));
        Assertions.assertEquals("\"'@x\"", AuditCsv.cell("@x"));
        Assertions.assertEquals("", AuditCsv.cell(null));
    }

    @Test
    void buildsAHeaderAndOneLinePerEntry() {
        var e = new AuditQueryService.Entry(1, "2026-12-14T10:00:00Z", "a@b.test", "X", "MATTER", "m1", "SUCCESS", null, "{\"n\":1}");
        String csv = AuditCsv.build(List.of(e));
        Assertions.assertEquals(2, csv.split("\r\n").length);
        Assertions.assertTrue(csv.contains("\"{\"\"n\"\":1}\""));
    }
}
