package rw.lexora.documents;

import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import rw.lexora.audit.AuditService;
import org.springframework.web.multipart.MultipartFile;
import rw.lexora.common.api.ApiException;

/**
 * Upload hardening: extension allow-list, server-decided content type, size limit and a magic-byte check so a
 * renamed executable cannot be stored as a "PDF". The client-supplied content type is never trusted.
 */
@Component
public class FileValidator {
    public static final long MAX_BYTES = 25L * 1024 * 1024;

    private static final Map<String, String> TYPES = Map.ofEntries(
            Map.entry("pdf", "application/pdf"),
            Map.entry("doc", "application/msword"),
            Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            Map.entry("xls", "application/vnd.ms-excel"),
            Map.entry("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
            Map.entry("ppt", "application/vnd.ms-powerpoint"),
            Map.entry("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
            Map.entry("txt", "text/plain"),
            Map.entry("csv", "text/csv"),
            Map.entry("png", "image/png"),
            Map.entry("jpg", "image/jpeg"),
            Map.entry("jpeg", "image/jpeg"));

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(FileValidator.class);

    private final VirusScanner scanner;
    private final AuditService audit;
    private final TransactionTemplate independent;

    public FileValidator(VirusScanner scanner, AuditService audit, PlatformTransactionManager tx) {
        this.scanner = scanner;
        this.audit = audit;
        // The audit record of a blocked file must survive the rollback of the upload that caused it.
        this.independent = new TransactionTemplate(tx);
        this.independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public record Validated(String filename, String contentType, byte[] bytes) {}

    public Validated validate(MultipartFile file) {
        if (file == null || file.isEmpty()) throw ApiException.badRequest("FILE_REQUIRED", "A file is required");
        if (file.getSize() > MAX_BYTES) {
            throw new ApiException(org.springframework.http.HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE",
                    "Files may be at most 25 MB");
        }
        String filename = cleanName(file.getOriginalFilename());
        String ext = extension(filename);
        String type = TYPES.get(ext);
        if (type == null) {
            throw ApiException.badRequest("FILE_TYPE_NOT_ALLOWED", "This file type is not allowed");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (java.io.IOException e) {
            throw ApiException.badRequest("FILE_UNREADABLE", "The file could not be read");
        }
        if (!signatureMatches(ext, bytes)) {
            throw ApiException.badRequest("FILE_CONTENT_MISMATCH", "The file content does not match its extension");
        }
        scan(filename, bytes);
        return new Validated(filename, type, bytes);
    }

    /** Refuses infected files, and refuses to guess when the scanner cannot be reached. */
    private void scan(String filename, byte[] bytes) {
        VirusScanner.ScanResult result;
        try {
            result = scanner.scan(bytes);
        } catch (java.io.IOException e) {
            log.error("Virus scan failed: {}", e.getClass().getSimpleName());
            throw new ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "SCAN_UNAVAILABLE",
                    "The file could not be checked for viruses right now. Please try again shortly.");
        }
        if (!result.clean()) {
            independent.executeWithoutResult(t -> audit.record("UPLOAD_BLOCKED_INFECTED", "FILE", null,
                    java.util.Map.of("signature", String.valueOf(result.signature()), "sizeBytes", bytes.length)));
            throw ApiException.badRequest("FILE_INFECTED", "This file was blocked because it may contain a virus");
        }
    }

    /** Strips any path and control characters; the name is for display and downloads only, never for storage. */
    static String cleanName(String original) {
        String n = original == null ? "" : original.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"<>|:*?]", "_").trim();
        if (n.isEmpty() || n.length() > 255) throw ApiException.badRequest("INVALID_FILENAME", "Invalid file name");
        return n;
    }

    private static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean signatureMatches(String ext, byte[] b) {
        return switch (ext) {
            case "pdf" -> startsWith(b, '%', 'P', 'D', 'F');
            case "png" -> startsWith(b, 0x89, 'P', 'N', 'G');
            case "jpg", "jpeg" -> startsWith(b, 0xFF, 0xD8, 0xFF);
            case "docx", "xlsx", "pptx" -> startsWith(b, 'P', 'K', 3, 4);
            case "doc", "xls", "ppt" -> startsWith(b, 0xD0, 0xCF, 0x11, 0xE0);
            case "txt", "csv" -> isText(b);
            default -> false;
        };
    }

    private static boolean startsWith(byte[] b, int... sig) {
        if (b.length < sig.length) return false;
        for (int i = 0; i < sig.length; i++) if ((b[i] & 0xFF) != sig[i]) return false;
        return true;
    }

    private static boolean isText(byte[] b) {
        for (int i = 0; i < Math.min(b.length, 8192); i++) if (b[i] == 0) return false;
        return true;
    }
}
