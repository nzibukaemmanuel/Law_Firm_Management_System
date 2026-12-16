package rw.lexora.documents;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;
import java.util.regex.Pattern;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;
import software.amazon.awssdk.core.exception.SdkException;

/**
 * Stores files in an S3-compatible bucket. Same contract as the local store: keys are server-generated UUIDs, content is
 * never served from the bucket directly (downloads go through the API's access checks), objects are encrypted at rest.
 * The bucket must be private; this class never creates public links.
 */
public class S3DocumentStorage implements DocumentStorage {
    private static final Pattern SAFE_KEY = Pattern.compile("^[a-f0-9\\-]{36}$");
    private final S3Client s3;
    private final String bucket;
    private volatile long checkedAt;
    private volatile String checkResult;

    public S3DocumentStorage(S3Client s3, String bucket) {
        this.s3 = s3;
        this.bucket = bucket;
    }

    /** Fails fast at start-up when the bucket cannot be reached, instead of on the first upload. */
    public void verify() {
        try {
            s3.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
        } catch (SdkException e) {
            throw new IllegalStateException("Document storage bucket '" + bucket + "' is not reachable: " + e.getMessage(), e);
        }
    }

    @Override
    public void store(String key, byte[] content) throws IOException {
        try {
            s3.putObject(PutObjectRequest.builder().bucket(bucket).key(checked(key)).serverSideEncryption(ServerSideEncryption.AES256)
                    .contentLength((long) content.length).build(), RequestBody.fromBytes(content));
        } catch (SdkException e) {
            throw new IOException("Could not store the file", e);
        }
    }

    @Override
    public InputStream open(String key) throws IOException {
        try {
            return s3.getObject(GetObjectRequest.builder().bucket(bucket).key(checked(key)).build());
        } catch (NoSuchKeyException e) {
            throw new NoSuchFileException(key);
        } catch (S3Exception e) {
            if (e.statusCode() == 404) throw new NoSuchFileException(key);
            throw new IOException("Could not read the file", e);
        } catch (SdkException e) {
            throw new IOException("Could not read the file", e);
        }
    }

    @Override
    public void delete(String key) throws IOException {
        try {
            s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(checked(key)).build()); // deleting a missing key is not an error
        } catch (SdkException e) {
            throw new IOException("Could not delete the file", e);
        }
    }

    /** Writes, reads back and deletes a tiny object so a wrong key, policy or bucket shows on the status page. Cached for a minute. */
    @Override
    public String check() {
        long now = System.currentTimeMillis();
        if (checkedAt != 0 && now - checkedAt < 60_000) return checkResult;
        String result = null;
        String probe = java.util.UUID.randomUUID().toString();
        try {
            store(probe, new byte[] {1});
            try (InputStream in = open(probe)) {
                if (in.readAllBytes().length != 1) result = "The bucket returned a different file than was written.";
            }
            delete(probe);
        } catch (IOException | RuntimeException e) {
            result = "The bucket cannot be written and read: " + (e.getCause() != null ? e.getCause().getMessage() : e.getMessage());
        }
        checkResult = result;
        checkedAt = now;
        return result;
    }

    private static String checked(String key) {
        if (key == null || !SAFE_KEY.matcher(key).matches()) throw new IllegalArgumentException("Invalid storage key");
        return key;
    }
}
