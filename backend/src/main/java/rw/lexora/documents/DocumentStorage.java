package rw.lexora.documents;

import java.io.IOException;
import java.io.InputStream;

/**
 * Private binary storage. Implementations must never expose files over a public URL: every read goes through
 * the application so that authorization and the access log are applied. The S3-compatible adapter will
 * implement this same interface once the storage provider is chosen.
 */
public interface DocumentStorage {
    void store(String key, byte[] content) throws IOException;

    InputStream open(String key) throws IOException;

    void delete(String key) throws IOException;

    /** A real read-and-write check for the System status page: null when it works, otherwise the reason it does not. */
    default String check() { return null; }
}
