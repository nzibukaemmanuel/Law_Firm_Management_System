package rw.lexora.common.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class TablePdfTest {
    @Test
    void buildsAPdfWithRowsAccentsAndNoRows() throws IOException {
        byte[] withRows = TablePdf.build("Clients", "2 row(s).", List.of("Name", "City"), List.of(List.of("Mukamana é", "Kigali"), List.of("Short")));
        Assertions.assertEquals("%PDF", new String(withRows, 0, 4, StandardCharsets.US_ASCII));
        byte[] empty = TablePdf.build("Clients", null, List.of("Name"), List.of());
        Assertions.assertEquals("%PDF", new String(empty, 0, 4, StandardCharsets.US_ASCII));
    }

    @Test
    void manyRowsSpanPages() throws IOException {
        var rows = new ArrayList<List<String>>();
        for (int i = 0; i < 400; i++) rows.add(List.of("Row " + i, "x"));
        byte[] small = TablePdf.build("T", "", List.of("A", "B"), List.of(List.of("1", "2")));
        byte[] big = TablePdf.build("T", "", List.of("A", "B"), rows);
        Assertions.assertEquals(1, pages(small));
        Assertions.assertTrue(pages(big) > 3);
    }

    private static int pages(byte[] pdf) {
        var m = java.util.regex.Pattern.compile("/Type\\s*/Page(?![s])").matcher(new String(pdf, StandardCharsets.ISO_8859_1));
        int n = 0;
        while (m.find()) n++;
        return n;
    }

    @Test
    void downloadIsAnAttachmentPdf() {
        var r = TablePdf.download("x.pdf", new byte[] {1});
        Assertions.assertEquals("application/pdf", r.getHeaders().getContentType().toString());
        Assertions.assertTrue(r.getHeaders().getFirst("Content-Disposition").contains("x.pdf"));
    }
}
