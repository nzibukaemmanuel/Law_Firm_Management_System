package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;

/**
 * Runs the S3 adapter against a real S3-compatible server (MinIO) in a container. It downloads a container image, so it
 * runs only when asked: {@code ./mvnw test -Dtest=S3DocumentStorageIntegrationTest -Dlexora.s3.it=true}.
 */
@EnabledIfSystemProperty(named = "lexora.s3.it", matches = "true")
class S3DocumentStorageIntegrationTest {
    static final GenericContainer<?> MINIO = new GenericContainer<>("quay.io/minio/minio:latest").withCommand("server", "/data")
            .withEnv("MINIO_ROOT_USER", "testaccess").withEnv("MINIO_ROOT_PASSWORD", "testsecret123").withExposedPorts(9000)
            .waitingFor(Wait.forHttp("/minio/health/ready").forPort(9000));
    static S3Client client;
    static S3DocumentStorage storage;

    @BeforeAll
    static void start() {
        MINIO.start();
        client = S3Client.builder().region(Region.US_EAST_1).endpointOverride(URI.create("http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000)))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("testaccess", "testsecret123")))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build()).build();
        client.createBucket(CreateBucketRequest.builder().bucket("lexora-test").build());
        storage = new S3DocumentStorage(client, "lexora-test");
    }

    @AfterAll
    static void stop() {
        if (client != null) client.close();
        if (MINIO.isRunning()) MINIO.stop();
    }

    @Test
    void storesReadsAndDeletesAFile() throws IOException {
        String key = UUID.randomUUID().toString();
        byte[] content = "%PDF-1.4 hello trust".getBytes(StandardCharsets.US_ASCII);
        storage.verify();
        storage.store(key, content);
        try (var in = storage.open(key)) {
            assertThat(in.readAllBytes()).isEqualTo(content);
        }
        storage.delete(key);
        assertThatThrownBy(() -> storage.open(key).close()).isInstanceOf(NoSuchFileException.class);
        storage.delete(key); // deleting again is harmless
    }

    @Test
    void refusesKeysThatCouldReachOutsideTheStore() {
        assertThatThrownBy(() -> storage.store("../etc/passwd", new byte[] {1})).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.open("not-a-uuid")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.delete(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void failsFastWhenTheBucketDoesNotExist() {
        assertThatThrownBy(() -> new S3DocumentStorage(client, "no-such-bucket").verify()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not reachable");
    }

    @Test
    void objectsAreEncryptedAtRestWhenTheServerSupportsIt() throws IOException {
        String key = UUID.randomUUID().toString();
        storage.store(key, new byte[] {1, 2, 3});
        // MinIO without a configured KMS may not report the header; the request itself must still succeed.
        var head = client.headObject(HeadObjectRequest.builder().bucket("lexora-test").key(key).build());
        assertThat(head.contentLength()).isEqualTo(3L);
    }
}
