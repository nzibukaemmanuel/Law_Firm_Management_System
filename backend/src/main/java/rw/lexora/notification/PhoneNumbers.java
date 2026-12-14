package rw.lexora.notification;

import java.util.Optional;

/** Turns Rwandan numbers written the usual ways into E.164 (+2507XXXXXXXX). Anything else is rejected. */
public final class PhoneNumbers {
    private PhoneNumbers() {}

    public static Optional<String> toE164(String raw) {
        if (raw == null) return Optional.empty();
        String s = raw.replaceAll("[\\s().-]", "");
        if (s.startsWith("+")) s = s.substring(1);
        else if (s.startsWith("00")) s = s.substring(2);
        else if (s.startsWith("0")) s = "250" + s.substring(1);
        else if (!s.startsWith("250")) return Optional.empty();
        return s.matches("250[7][0-9]{8}") ? Optional.of("+" + s) : Optional.empty();
    }
}
