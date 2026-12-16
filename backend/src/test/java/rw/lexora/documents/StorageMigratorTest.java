package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The one-time copy to the bucket: verified file by file, safe to repeat, never deletes. */
class StorageMigratorTest {
    /** A bucket kept in memory; {@code corrupt} makes it store damaged copies. */
    static class MemoryBucket implements DocumentStorage {
        final Map<String, byte[]> objects = new HashMap<>();
        boolean corrupt;
        boolean refuse;

        @Override public void store(String key, byte[] content) throws IOException {
            if (refuse) throw new IOException("access denied");
            objects.put(key, corrupt ? new byte[content.length] : content);
        }
        @Override public InputStream open(String key) throws IOException {
            byte[] b = objects.get(key);
            if (b == null) throw new NoSuchFileException(key);
            return new ByteArrayInputStream(b);
        }
        @Override public void delete(String key) { objects.remove(key); }
    }

    @TempDir Path disk;

    private String put(String text) throws IOException {
        String key = UUID.randomUUID().toString();
        Files.writeString(disk.resolve(key), text, StandardCharsets.UTF_8);
        return key;
    }

    @Test
    void copiesEveryFileVerifiesItAndLeavesTheDiskAlone() throws Exception {
        String a = put("contract");
        String b = put("a longer second document");
        Files.writeString(disk.resolve("upload-123.part"), "half an upload"); // not a stored document
        var bucket = new MemoryBucket();

        var report = new StorageMigrator(disk, bucket).run(List.of(a, b));

        assertThat(report.copied()).isEqualTo(2);
        assertThat(report.alreadyThere()).isZero();
        assertThat(report.clean()).isTrue();
        assertThat(bucket.objects).containsOnlyKeys(a, b);
        assertThat(new String(bucket.objects.get(a), StandardCharsets.UTF_8)).isEqualTo("contract");
        assertThat(Files.exists(disk.resolve(a)) && Files.exists(disk.resolve(b))).isTrue(); // nothing deleted
    }

    @Test
    void runningItAgainOnlyCopiesWhatIsMissing() throws Exception {
        String a = put("one");
        var bucket = new MemoryBucket();
        new StorageMigrator(disk, bucket).run(List.of(a));
        String b = put("two");
        var second = new StorageMigrator(disk, bucket).run(List.of(a, b));
        assertThat(second.alreadyThere()).isEqualTo(1);
        assertThat(second.copied()).isEqualTo(1);
    }

    @Test
    void aDamagedCopyIsReportedAndTheRunIsNotClean() throws Exception {
        String a = put("important");
        var bucket = new MemoryBucket();
        bucket.corrupt = true;
        var report = new StorageMigrator(disk, bucket).run(List.of(a));
        assertThat(report.mismatched()).containsExactly(a);
        assertThat(report.clean()).isFalse();
        assertThat(report.copied()).isZero();
    }

    @Test
    void aBucketThatRefusesWritesIsReported() throws Exception {
        String a = put("x");
        var bucket = new MemoryBucket();
        bucket.refuse = true;
        var report = new StorageMigrator(disk, bucket).run(List.of(a));
        assertThat(report.unreadable()).containsExactly(a);
        assertThat(report.clean()).isFalse();
    }

    @Test
    void aFileTheDatabaseNeedsButNowhereHasIsReported() throws Exception {
        String a = put("here");
        String lost = UUID.randomUUID().toString();
        var report = new StorageMigrator(disk, new MemoryBucket()).run(List.of(a, lost));
        assertThat(report.missingEverywhere()).containsExactly(lost);
        assertThat(report.clean()).isFalse();
    }

    @Test
    void aFileAlreadyInTheBucketButGoneFromTheDiskIsNotMissing() throws Exception {
        String onlyInBucket = UUID.randomUUID().toString();
        var bucket = new MemoryBucket();
        bucket.objects.put(onlyInBucket, new byte[] {1});
        assertThat(new StorageMigrator(disk, bucket).run(List.of(onlyInBucket)).clean()).isTrue();
    }
}
