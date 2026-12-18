package rw.lexora.audit;

import java.util.List;

/** Builds a spreadsheet-safe CSV of audit entries. */
final class AuditCsv {
    private AuditCsv() {}

    /** Quotes a cell and defuses spreadsheet formulas (a leading = + - @ tab or CR would otherwise run). */
    static String cell(String v) {
        if (v == null) return "";
        String s = v;
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    static String build(List<AuditQueryService.Entry> rows) {
        var sb = new StringBuilder("When (UTC),Done by,Action,Record type,Record,Result,IP address,Details\r\n");
        for (var e : rows) {
            sb.append(cell(e.occurredAt())).append(',').append(cell(e.actorEmail())).append(',').append(cell(e.action())).append(',')
                    .append(cell(e.entityType())).append(',').append(cell(e.entityId())).append(',').append(cell(e.outcome())).append(',')
                    .append(cell(e.ipAddress())).append(',').append(cell(e.details())).append("\r\n");
        }
        return sb.toString();
    }
}
