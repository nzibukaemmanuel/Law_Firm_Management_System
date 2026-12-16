package rw.lexora.documents;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Turns Word, Excel and PowerPoint files into a PDF so they can be previewed in the browser. The conversion is done
 * by a separate Gotenberg (LibreOffice) service that sits on the internal network with no internet access; this
 * application never opens the file itself. Used only when PREVIEW_CONVERTER_URL is set. Nothing is stored: the PDF is
 * made on request and streamed back, so it can never outlive the document or its retention.
 */
@Component
public class OfficePreviewConverter {
    /** Content type to the file extension the converter needs. */
    static final Map<String, String> OFFICE_TYPES = Map.of(
            "application/msword", "doc",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx",
            "application/vnd.ms-excel", "xls",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx",
            "application/vnd.ms-powerpoint", "ppt",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String url;
    private final Duration timeout;
    private final long maxBytes;

    public OfficePreviewConverter(@Value("${lexora.preview.converter-url:}") String url,
                                  @Value("${lexora.preview.timeout-seconds:60}") int timeoutSeconds,
                                  @Value("${lexora.preview.max-megabytes:20}") int maxMegabytes) {
        this.url = url == null ? "" : url.trim().replaceAll("/+$", "");
        this.timeout = Duration.ofSeconds(timeoutSeconds);
        this.maxBytes = maxMegabytes * 1024L * 1024L;
    }

    public static boolean isOffice(String contentType) {
        return OFFICE_TYPES.containsKey(contentType);
    }

    public boolean enabled() {
        return !url.isEmpty();
    }

    /** Asks the converter's health address. Never throws: a converter that cannot be reached is simply not reachable. */
    public boolean reachable() {
        if (!enabled()) return false;
        try {
            HttpResponse<Void> r = http.send(HttpRequest.newBuilder(URI.create(url + "/health")).timeout(Duration.ofSeconds(5)).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            return r.statusCode() == 200;
        } catch (IOException | IllegalArgumentException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public long maxBytes() {
        return maxBytes;
    }

    /** Converts one file to PDF. Throws IOException when the converter cannot do it. */
    public byte[] toPdf(String contentType, byte[] content) throws IOException {
        String ext = OFFICE_TYPES.get(contentType);
        if (!enabled() || ext == null) throw new IOException("Preview conversion is not available");
        String boundary = "lexora" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream body = new ByteArrayOutputStream(content.length + 512);
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"files\"; filename=\"preview." + ext
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(content);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(URI.create(url + "/forms/libreoffice/convert"))
                .timeout(timeout)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();
        try {
            HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            byte[] pdf = response.body();
            if (response.statusCode() != 200 || pdf.length < 5 || !new String(pdf, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-")) {
                throw new IOException("The preview service could not convert this file (status " + response.statusCode() + ")");
            }
            return pdf;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Preview conversion was interrupted", e);
        }
    }
}
