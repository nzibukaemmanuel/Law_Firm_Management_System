package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** The status page's bucket check writes, reads back and deletes a test object, and says why when it cannot. */
class S3StorageCheckTest {
    @Test
    void passesWhenTheBucketCanBeWrittenAndRead() {
        S3Client s3 = mock(S3Client.class);
        when(s3.getObject(any(GetObjectRequest.class))).thenReturn(new ResponseInputStream<>(GetObjectResponse.builder().build(), AbortableInputStream.create(new ByteArrayInputStream(new byte[] {1}))));
        var storage = new S3DocumentStorage(s3, "docs");
        assertThat(storage.check()).isNull();
        assertThat(storage.check()).isNull(); // cached: the second call does not touch the bucket again
        verify(s3, times(1)).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void saysWhyWhenTheKeyOrPolicyIsWrong() {
        S3Client s3 = mock(S3Client.class);
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenThrow(S3Exception.builder().statusCode(403).message("Access Denied").build());
        String problem = new S3DocumentStorage(s3, "docs").check();
        assertThat(problem).contains("cannot be written and read").contains("Access Denied");
    }
}
