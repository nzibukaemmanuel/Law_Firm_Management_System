package rw.lexora.identity.auth;

/** A short, readable name for a sign-in, such as "Chrome on Windows", made from the browser's user-agent text. */
public final class DeviceLabel {
    private DeviceLabel() {}

    public static String of(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) return "Unknown device";
        String ua = userAgent;
        String browser = ua.contains("Edg/") ? "Edge" : ua.contains("OPR/") ? "Opera" : ua.contains("Firefox/") ? "Firefox"
                : ua.contains("Chrome/") || ua.contains("CriOS/") ? "Chrome" : ua.contains("Safari/") ? "Safari" : null;
        String os = ua.contains("Android") ? "Android" : ua.contains("iPhone") || ua.contains("iPad") ? "iOS"
                : ua.contains("Windows") ? "Windows" : ua.contains("Mac OS X") ? "macOS" : ua.contains("Linux") ? "Linux" : null;
        if (browser == null && os == null) return "Unknown device";
        if (browser == null) return os;
        return os == null ? browser : browser + " on " + os;
    }
}
