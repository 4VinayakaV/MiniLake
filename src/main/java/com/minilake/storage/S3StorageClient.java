package com.minilake.storage;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * {@link StorageClient} backed by an S3-compatible object store. Talks to MinIO in local
 * dev via {@link #forMinio}, but the only MinIO-specific pieces are the endpoint override
 * and path-style access below — swap those out and this same class talks to real AWS S3.
 */
public class S3StorageClient implements StorageClient {

    private final S3Client s3;
    private final String bucket;

    public S3StorageClient(S3Client s3, String bucket) {
        this.s3 = s3;
        this.bucket = bucket;
    }

    /**
     * Builds a client aimed at a MinIO instance (or anything else speaking the S3 API at
     * a custom endpoint). Two settings matter here beyond a normal S3 client:
     * <ul>
     *   <li>{@code endpointOverride} — point at MinIO instead of AWS's regional endpoints.</li>
     *   <li>{@code forcePathStyle(true)} — MinIO expects {@code http://host/bucket/key},
     *       not the virtual-hosted {@code http://bucket.host/key} style AWS defaults to.</li>
     * </ul>
     * The region is required by the SDK's request-signing code but is otherwise unused
     * by MinIO, so any valid region string works.
     */
    public static S3StorageClient forMinio(String endpoint, String bucket, String accessKey, String secretKey) {
        S3Client client = S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(accessKey, secretKey)))
                .forcePathStyle(true)
                .build();
        return new S3StorageClient(client, bucket);
    }

    @Override
    public void put(String key, byte[] data) {
        try {
            s3.putObject(
                    PutObjectRequest.builder().bucket(bucket).key(key).build(),
                    RequestBody.fromBytes(data));
        } catch (Exception e) {
            throw new StorageException("Failed to put object at key: " + key, e);
        }
    }

    @Override
    public byte[] get(String key) {
        try {
            ResponseBytes<GetObjectResponse> response = s3.getObjectAsBytes(
                    GetObjectRequest.builder().bucket(bucket).key(key).build());
            return response.asByteArray();
        } catch (NoSuchKeyException e) {
            throw new StorageException("No object found at key: " + key, e);
        } catch (Exception e) {
            throw new StorageException("Failed to get object at key: " + key, e);
        }
    }

    @Override
    public List<String> list(String prefix) {
        try {
            List<String> keys = new ArrayList<>();
            ListObjectsV2Request request = ListObjectsV2Request.builder()
                    .bucket(bucket)
                    .prefix(prefix)
                    .build();
            // The paginator transparently follows continuation tokens, so this returns
            // every matching key even if there are more than one S3 response page's worth.
            s3.listObjectsV2Paginator(request).stream()
                    .flatMap(page -> page.contents().stream())
                    .map(S3Object::key)
                    .forEach(keys::add);
            return keys;
        } catch (Exception e) {
            throw new StorageException("Failed to list objects with prefix: " + prefix, e);
        }
    }

    @Override
    public boolean exists(String key) {
        try {
            s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        } catch (Exception e) {
            throw new StorageException("Failed to check existence of key: " + key, e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
        } catch (Exception e) {
            throw new StorageException("Failed to delete object at key: " + key, e);
        }
    }

    /**
     * Creates the configured bucket if it doesn't already exist. Not part of the
     * {@link StorageClient} interface — bucket lifecycle is an S3-specific admin
     * operation, not one of the core storage primitives every layer above this one
     * needs. In normal use the bucket is created once by docker-compose's
     * {@code create-bucket} helper service; tests call this directly since they spin up
     * a fresh, empty MinIO container per run.
     */
    public void createBucketIfNotExists() {
        try {
            s3.createBucket(CreateBucketRequest.builder().bucket(bucket).build());
        } catch (BucketAlreadyOwnedByYouException e) {
            // already exists — nothing to do
        } catch (Exception e) {
            throw new StorageException("Failed to create bucket: " + bucket, e);
        }
    }
}
