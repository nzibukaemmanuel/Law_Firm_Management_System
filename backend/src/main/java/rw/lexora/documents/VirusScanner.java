package rw.lexora.documents;

import java.io.IOException;

/** Scans a file's bytes before it is stored. Implementations must not log file content. */
public interface VirusScanner {
    /** @param signature the name the scanner gave the threat; null when the file is clean */
    record ScanResult(boolean clean, String signature) {
        public static ScanResult ok() { return new ScanResult(true, null); }
        public static ScanResult infected(String signature) { return new ScanResult(false, signature); }
    }

    /** False for the stand-in used when no scanner is configured. */
    default boolean active() { return true; }

    /** Whether the scanner answers right now (used by the status checks); true for scanners that need no service. */
    default boolean reachable() { return true; }

    /** @throws IOException when the scanner could not be reached or gave no usable answer */
    ScanResult scan(byte[] content) throws IOException;
}
