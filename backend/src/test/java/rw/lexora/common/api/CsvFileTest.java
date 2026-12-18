package rw.lexora.common.api;

import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class CsvFileTest {
    @Test
    void quotesAndDefusesCells() {
        Assertions.assertEquals("\"a\"\"b\"", CsvFile.cell("a\"b"));
        Assertions.assertEquals("\"'=1\"", CsvFile.cell("=1"));
        Assertions.assertEquals("\"'+1\"", CsvFile.cell("+1"));
        Assertions.assertEquals("", CsvFile.cell(null));
        Assertions.assertEquals("\"line1\nline2\"", CsvFile.cell("line1\nline2"));
    }

    @Test
    void buildsHeaderAndRows() {
        String csv = CsvFile.build(List.of("A", "B"), List.of(List.of("1", "x,y")));
        Assertions.assertEquals("\"A\",\"B\"\r\n\"1\",\"x,y\"\r\n", csv);
    }

    @Test
    void downloadStartsWithAByteOrderMarkSoExcelReadsAccents() {
        var r = CsvFile.download("x.csv", "é");
        byte[] b = r.getBody();
        Assertions.assertEquals((byte) 0xEF, b[0]);
        Assertions.assertTrue(r.getHeaders().getFirst("Content-Disposition").contains("x.csv"));
    }
}
