package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/** Fast checks of the S3 adapter's rules without a server; S3DocumentStorageIntegrationTest runs it against MinIO. */
class S3DocumentStorageTest {
    private final S3Client s3 = mock(S3Client.class);
    private final S3DocumentStorage storage = new S3DocumentStorage(s3, "docs");

    @Test
    void storesEncryptedInTheConfiguredBucketUnderTheGivenKey() throws IOException {
        String key = UUID.randomUUID().toString();
        storage.store(key, new byte[] {1, 2, 3});
        ArgumentCaptor<PutObjectRequest> put = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3).putObject(put.capture(), any(RequestBody.class));
        assertThat(put.getValue().bucket()).isEqualTo("docs");
        assertThat(put.getValue().key()).isEqualTo(key);
        assertThat(put.getValue().serverSideEncryption()).isEqualTo(ServerSideEncryption.AES256);
        assertThat(put.getValue().contentLength()).isEqualTo(3L);
    }

    @Test
    void aMissingObjectIsReportedLikeAMissingFile() {
        String key = UUID.randomUUID().toString();
        when(s3.getObject(any(GetObjectRequest.class))).thenThrow(NoSuchKeyException.builder().message("gone").build());
        assertThatThrownBy(() -> storage.open(key)).isInstanceOf(NoSuchFileException.class);
        when(s3.getObject(any(GetObjectRequest.class))).thenThrow(S3Exception.builder().statusCode(404).message("gone").build());
        assertThatThrownBy(() -> storage.open(key)).isInstanceOf(NoSuchFileException.class);
        when(s3.getObject(any(GetObjectRequest.class))).thenThrow(S3Exception.builder().statusCode(500).message("boom").build());
        assertThatThrownBy(() -> storage.open(key)).isInstanceOf(IOException.class).isNotInstanceOf(NoSuchFileException.class);
    }

    @Test
    void deleteAndStoreFailuresSurfaceAsIoErrorsSoCallersCanRecover() {
        String key = UUID.randomUUID().toString();
        when(s3.deleteObject(any(DeleteObjectRequest.class))).thenThrow(S3Exception.builder().statusCode(503).message("busy").build());
        assertThatThrownBy(() -> storage.delete(key)).isInstanceOf(IOException.class);
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenThrow(S3Exception.builder().statusCode(503).message("busy").build());
        assertThatThrownBy(() -> storage.store(key, new byte[] {1})).isInstanceOf(IOException.class);
    }

    @Test
    void keysThatCouldReachOutsideTheStoreAreRefusedBeforeAnyRequest() {
        assertThatThrownBy(() -> storage.store("../etc/passwd", new byte[] {1})).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.open("not-a-uuid")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.delete(null)).isInstanceOf(IllegalArgumentException.class);
        org.mockito.Mockito.verifyNoInteractions(s3);
    }

    @Test
    void startUpFailsClearlyWhenTheBucketCannotBeReached() {
        when(s3.headBucket(any(HeadBucketRequest.class))).thenThrow(NoSuchBucketException.builder().message("no such bucket").build());
        assertThatThrownBy(storage::verify).isInstanceOf(IllegalStateException.class).hasMessageContaining("'docs'").hasMessageContaining("not reachable");
    }
}
