package com.xinxi.ecom.product.image;

import com.xinxi.ecom.commons.web.ApiException;
import org.springframework.http.HttpStatus;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

/**
 * Writes the image variants to the SeaweedFS images bucket through the S3 API.
 */
public class S3ImageStorage implements ImageStorage {

    private final S3Client s3Client;
    private final String bucket;

    public S3ImageStorage(S3Client s3Client, String bucket) {
        this.s3Client = s3Client;
        this.bucket = bucket;
    }

    @Override
    public void put(String key, byte[] content, String contentType) {
        try {
            s3Client.putObject(PutObjectRequest.builder()
                            .bucket(bucket)
                            .key(key)
                            .contentType(contentType)
                            .build(),
                    RequestBody.fromBytes(content));
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STORAGE_UNAVAILABLE", "Storage unavailable",
                    "Object " + key + " could not be written to bucket " + bucket);
        }
    }
}
