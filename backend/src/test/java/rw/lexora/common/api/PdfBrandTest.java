package rw.lexora.common.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.lowagie.text.Image;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import rw.lexora.letters.LetterPdf;

class PdfBrandTest {
    @Test
    void theShieldIsOnTheClassPathAndScalesToTheRequestedHeight() {
        Image logo = PdfBrand.logo(40);
        assertThat(logo).isNotNull();
        assertThat(logo.getScaledHeight()).isLessThanOrEqualTo(40.01f);
        assertThat(logo.getScaledWidth()).isLessThan(logo.getScaledHeight());
    }

    @Test
    void aTablePdfCarriesThePictureAndStillAPdf() throws Exception {
        byte[] pdf = TablePdf.build("Report", null, List.of("A"), List.of(List.of("1")));
        assertThat(new String(pdf, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
        assertThat(new String(pdf, StandardCharsets.ISO_8859_1)).contains("/Subtype/Image");
    }

    @Test
    void aLetterKeepsItsLetterheadLinesAroundThePicture() throws Exception {
        byte[] pdf = LetterPdf.build("Letter", List.of("Firm name", "Kigali"), "Dear client,\n\nHello.");
        assertThat(new String(pdf, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
        assertThat(new String(pdf, StandardCharsets.ISO_8859_1)).contains("/Subtype/Image");
    }

    @Test
    void aLetterWithNoLetterheadStillBuilds() throws Exception {
        assertThat(LetterPdf.build("Letter", List.of(), "Hello.")).isNotEmpty();
    }
}
