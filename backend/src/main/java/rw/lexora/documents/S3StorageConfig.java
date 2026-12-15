package rw.lexora.documents;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

/** Switches document storage to an S3-compatible bucket when lexora.storage.type=s3. */
@Configuration
@ConditionalOnProperty(name = "lexora.storage.type", havingValue = "s3")
class S3StorageConfig {
    @Bean(destroyMethod = "close")
    S3Client s3Client(@Value("${lexora.storage.s3.region:us-east-1}") String region,
                      @Value("${lexora.storage.s3.endpoint:}") String endpoint,
                      @Value("${lexora.storage.s3.path-style:false}") boolean pathStyle,
                      @Value("${lexora.storage.s3.access-key:}") String accessKey,
                      @Value("${lexora.storage.s3.secret-key:}") String secretKey) {
        AwsCredentialsProvider credentials = accessKey.isBlank()
                ? DefaultCredentialsProvider.builder().build()
                : StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey));
        var builder = S3Client.builder().region(Region.of(region)).credentialsProvider(credentials)
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(pathStyle).build());
        if (!endpoint.isBlank()) builder.endpointOverride(URI.create(endpoint));
        return builder.build();
    }

    @Bean
    DocumentStorage s3DocumentStorage(S3Client client, @Value("${lexora.storage.s3.bucket:}") String bucket) {
        if (bucket.isBlank()) throw new IllegalStateException("lexora.storage.s3.bucket (S3_BUCKET) must be set when STORAGE_TYPE=s3");
        S3DocumentStorage storage = new S3DocumentStorage(client, bucket);
        storage.verify();
        return storage;
    }
}
