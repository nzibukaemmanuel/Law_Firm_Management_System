package rw.lexora.documents;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * One-time copy of the documents on the server's disk into the configured storage (the bucket). Each file is copied, then
 * read back from the bucket and compared by size and SHA-256. Nothing is ever deleted: the disk stays as it was, so a bad
 * copy costs nothing and the switch can be undone. Running it again only copies what is not yet there.
 */
public class StorageMigrator {
    private static final Pattern KEY = Pattern.compile("^[a-f0-9\\-]{36}$");

    public record Report(int copied, int alreadyThere, List<String> mismatched, List<String> unreadable, List<String> missingEverywhere, long bytesCopied) {
        /** True only when every file is safely in the bucket and every file the database points to exists somewhere. */
        public boolean clean() { return mismatched.isEmpty() && unreadable.isEmpty() && missingEverywhere.isEmpty(); }
    }

    private final Path localRoot;
    private final DocumentStorage target;

    public StorageMigrator(Path localRoot, DocumentStorage target) {
        this.localRoot = localRoot;
        this.target = target;
    }

    /** @param referencedKeys every storage key the database refers to, so files that are missing everywhere are reported */
    public Report run(Collection<String> referencedKeys) throws IOException {
        int copied = 0, already = 0;
        long bytes = 0;
        List<String> mismatched = new ArrayList<>(), unreadable = new ArrayList<>(), missing = new ArrayList<>();
        List<String> onDisk = new ArrayList<>();
        if (Files.isDirectory(localRoot)) {
            try (Stream<Path> files = Files.list(localRoot)) {
                files.filter(Files::isRegularFile).map(p -> p.getFileName().toString()).filter(n -> KEY.matcher(n).matches()).sorted().forEach(onDisk::add);
            }
        }
        for (String key : onDisk) {
            byte[] content;
            try {
                content = Files.readAllBytes(localRoot.resolve(key));
            } catch (IOException e) {
                unreadable.add(key);
                continue;
            }
            String wanted = sha256(content);
            if (matches(key, content.length, wanted)) {
                already++;
                continue;
            }
            try {
                target.store(key, content);
            } catch (IOException e) {
                unreadable.add(key);
                continue;
            }
            if (matches(key, content.length, wanted)) {
                copied++;
                bytes += content.length;
            } else {
                mismatched.add(key);
            }
        }
        for (String key : new java.util.TreeSet<>(referencedKeys)) {
            if (key == null || onDisk.contains(key)) continue;
            if (!exists(key)) missing.add(key);
        }
        return new Report(copied, already, mismatched, unreadable, missing, bytes);
    }

    /** Reads the object back from the target and compares its size and checksum. */
    private boolean matches(String key, long size, String sha) {
        try (InputStream in = target.open(key)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long n = 0;
            byte[] buf = new byte[8192];
            for (int r; (r = in.read(buf)) > 0; ) { md.update(buf, 0, r); n += r; }
            return n == size && HexFormat.of().formatHex(md.digest()).equals(sha);
        } catch (NoSuchFileException e) {
            return false;
        } catch (IOException | java.security.NoSuchAlgorithmException | RuntimeException e) {
            return false;
        }
    }

    private boolean exists(String key) {
        try (InputStream in = target.open(key)) {
            return in != null;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
