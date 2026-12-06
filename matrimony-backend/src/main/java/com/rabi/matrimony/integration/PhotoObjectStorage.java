package com.rabi.matrimony.integration;

import com.rabi.matrimony.exception.PhotoUploadException;
import com.rabi.matrimony.service.PhotoSanitizer;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;

@Component
public class PhotoObjectStorage {

    private final String bucket;
    private final S3Client client;

    PhotoObjectStorage(
            @Value("${app.photos.endpoint}") URI endpoint,
            @Value("${app.photos.bucket}") String bucket,
            @Value("${app.photos.region}") String region,
            @Value("${app.photos.access-key}") String accessKey,
            @Value("${app.photos.secret-key}") String secretKey) {
        this.bucket = bucket;
        client = accessKey.isBlank() || secretKey.isBlank() ? null : S3Client.builder()
                .endpointOverride(endpoint)
                .serviceConfiguration(S3Configuration.builder()
                        .pathStyleAccessEnabled(true).chunkedEncodingEnabled(false).build())
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .region(Region.of(region))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofSeconds(10))
                        .apiCallAttemptTimeout(Duration.ofSeconds(5)))
                .build();
    }

    public void put(String key, PhotoSanitizer.CleanPhoto photo) {
        if (client == null) {
            throw new PhotoUploadException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "PHOTO_STORAGE_NOT_CONFIGURED", "Photo storage is not configured on the backend.", false);
        }
        try {
            client.putObject(request -> request.bucket(bucket).key(key)
                            .contentType(photo.contentType()).cacheControl("private, no-store"),
                    RequestBody.fromBytes(photo.content()));
        } catch (SdkException e) {
            throw PhotoUploadException.storageUnavailable();
        }
    }

    public byte[] read(String key) {
        if (client == null) throw PhotoUploadException.storageUnavailable();
        try (var response = client.getObject(request -> request.bucket(bucket).key(key))) {
            int maxBytes = 5 * 1024 * 1024;
            byte[] content = response.readNBytes(maxBytes + 1);
            if (content.length > maxBytes) {
                response.abort();
                throw PhotoUploadException.storageUnavailable();
            }
            return content;
        } catch (SdkException | IOException e) {
            throw PhotoUploadException.storageUnavailable();
        }
    }

    public void delete(String key) {
        if (client != null) {
            client.deleteObject(request -> request.bucket(bucket).key(key));
        }
    }

    // Read the first page again on each retry, since the page's entries are being deleted.
    public boolean eraseBatch(String prefix) {
        if (client == null) throw PhotoUploadException.storageUnavailable();
        try {
            var page = client.listObjectVersions(request -> request.bucket(bucket).prefix(prefix).maxKeys(20));
            for (var object : page.versions()) {
                eraseVersion(object.key(), object.versionId());
            }
            for (var marker : page.deleteMarkers()) {
                eraseVersion(marker.key(), marker.versionId());
            }
            return !Boolean.TRUE.equals(page.isTruncated());
        } catch (SdkException e) {
            throw PhotoUploadException.storageUnavailable();
        }
    }

    private void eraseVersion(String key, String versionId) {
        client.deleteObject(request -> request.bucket(bucket).key(key).versionId(versionId));
    }

    @PreDestroy
    void close() {
        if (client != null) {
            client.close();
        }
    }
}
