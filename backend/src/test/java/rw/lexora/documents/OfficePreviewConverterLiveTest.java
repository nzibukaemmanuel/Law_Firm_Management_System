package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Runs against a real Gotenberg service. Skipped unless PREVIEW_TEST_URL is set:
 * <pre>docker run -d -p 3012:3000 gotenberg/gotenberg:8
 * PREVIEW_TEST_URL=http://localhost:3012 ./mvnw test -Dtest=OfficePreviewConverterLiveTest</pre>
 */
@EnabledIfEnvironmentVariable(named = "PREVIEW_TEST_URL", matches = ".+")
class OfficePreviewConverterLiveTest {
    private static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private static OfficePreviewConverter converter() {
        return new OfficePreviewConverter(System.getenv("PREVIEW_TEST_URL"), 60, 20);
    }

    /** The smallest Word file there is: one paragraph. */
    private static byte[] smallDocx() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            add(zip, "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>");
            add(zip, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>");
            add(zip, "word/document.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body><w:p><w:r><w:t>Engagement letter</w:t></w:r></w:p></w:body></w:document>");
        }
        return out.toByteArray();
    }

    private static void add(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    @Test
    void aWordFileBecomesAPdf() throws Exception {
        byte[] pdf = converter().toPdf(DOCX, smallDocx());
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    }

    @Test
    void aFileThatIsNotReallyWordIsRefusedCleanly() {
        byte[] junk = new byte[]{'P', 'K', 3, 4, 9, 9, 9, 9};
        assertThatThrownBy(() -> converter().toPdf(DOCX, junk)).isInstanceOf(IOException.class);
    }
}
