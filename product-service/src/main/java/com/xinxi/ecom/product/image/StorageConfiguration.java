package com.xinxi.ecom.product.image;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

/**
 * Wiring of the SeaweedFS backed image storage. The integration test disables it with
 * {@code ecom.product.storage.enabled=false} and provides an in-memory implementation instead.
 */
@Configuration
public class StorageConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "ecom.product.storage", name = "enabled", havingValue = "true",
            matchIfMissing = true)
    public S3Client imagesS3Client(@Value("${ecom.product.storage.endpoint}") String endpoint,
            @Value("${ecom.product.storage.region}") String region,
            @Value("${ecom.product.storage.access-key:}") String accessKey,
            @Value("${ecom.product.storage.secret-key:}") String secretKey) {
        return S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.of(region))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "ecom.product.storage", name = "enabled", havingValue = "true",
            matchIfMissing = true)
    public ImageStorage s3ImageStorage(S3Client imagesS3Client,
            @Value("${ecom.product.storage.bucket}") String bucket) {
        return new S3ImageStorage(imagesS3Client, bucket);
    }
}
