package rw.lexora.letters;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fills {{placeholders}} in a letter template. Pure text, no database: easy to test and safe to preview. */
public final class LetterRenderer {
    /** What a template may use, with a plain description for the screen. */
    public static final Map<String, String> PLACEHOLDERS = Map.ofEntries(
            Map.entry("client.name", "Client name"),
            Map.entry("client.reference", "Client reference"),
            Map.entry("matter.reference", "Matter reference"),
            Map.entry("matter.title", "Matter title"),
            Map.entry("matter.court", "Court"),
            Map.entry("matter.caseNumber", "Case number"),
            Map.entry("lead.name", "Lead lawyer"),
            Map.entry("me.name", "Person writing the letter"),
            Map.entry("today", "Today's date"),
            Map.entry("firm.name", "Firm name"),
            Map.entry("firm.address", "Firm address"),
            Map.entry("firm.phone", "Firm phone"),
            Map.entry("firm.email", "Firm email"));

    private static final Pattern TOKEN = Pattern.compile("\\{\\{\\s*([A-Za-z][A-Za-z0-9.]*)\\s*}}");

    private LetterRenderer() {}

    /** Placeholders in the text that the system does not know, in order of first use. */
    public static List<String> unknown(String body) {
        Set<String> bad = new LinkedHashSet<>();
        Matcher m = TOKEN.matcher(body == null ? "" : body);
        while (m.find()) if (!PLACEHOLDERS.containsKey(m.group(1))) bad.add(m.group(1));
        return new ArrayList<>(bad);
    }

    /** Replaces each known placeholder with its value, or with nothing when the value is not known for this matter. */
    public static String render(String body, Map<String, String> values) {
        Matcher m = TOKEN.matcher(body == null ? "" : body);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String v = values.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(v == null ? "" : v));
        }
        m.appendTail(out);
        return out.toString();
    }
}
