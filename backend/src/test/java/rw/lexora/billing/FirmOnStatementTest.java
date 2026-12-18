package rw.lexora.billing;

import static org.assertj.core.api.Assertions.assertThat;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import rw.lexora.firm.FirmProfile;

class FirmOnStatementTest {
    @Test
    void theFirmNameAddressAndVatNumberAreOnTheDocument() throws Exception {
        FirmProfile firm = new FirmProfile("Kigali Law Partners", "KG 7 Ave\nKigali", "+250 788 000 000", "office@klp.rw", "123456789");
        byte[] pdf = StatementPdf.render(firm, "Aline", "CL-1", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 16), List.of(), List.of(), List.of());
        String text = new PdfTextExtractor(new PdfReader(pdf)).getTextFromPage(1);
        assertThat(text).contains("Kigali Law Partners").contains("KG 7 Ave").contains("VAT / TIN: 123456789").doesNotContain("LEXORA");
    }
}
