package rw.lexora.common.api;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Spreadsheet-safe CSV: quoted cells, and cells that start like a formula are defused. */
public final class CsvFile {
    private CsvFile() {}

    public static String cell(String v) {
        if (v == null) return "";
        String s = v;
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    public static String build(List<String> headers, List<List<String>> rows) {
        var sb = new StringBuilder();
        sb.append(String.join(",", headers.stream().map(CsvFile::cell).toList())).append("\r\n");
        for (var r : rows) sb.append(String.join(",", r.stream().map(CsvFile::cell).toList())).append("\r\n");
        return sb.toString();
    }

    /** A download response. A byte-order mark lets Excel read accents (Kinyarwanda and French names) correctly. */
    public static ResponseEntity<byte[]> download(String filename, String csv) {
        byte[] body = ("﻿" + csv).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(body);
    }
}
