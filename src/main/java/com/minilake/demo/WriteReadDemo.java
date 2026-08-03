package com.minilake.demo;

import com.minilake.model.Event;
import com.minilake.storage.S3StorageClient;
import com.minilake.storage.StorageClient;
import com.minilake.table.MiniLakeTable;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The Day 1 happy path, end to end: write a batch of records, commit them, and read
 * them back by replaying the timeline — then assert the round trip is lossless.
 *
 * <p>Requires MinIO running locally with the "minilake" bucket already created; see
 * README.md for the docker-compose and run commands.
 */
public final class WriteReadDemo {

    private WriteReadDemo() {
    }

    public static void main(String[] args) throws IOException {
        String endpoint = System.getenv().getOrDefault("MINIO_ENDPOINT", "http://localhost:9000");
        String bucket = System.getenv().getOrDefault("MINIO_BUCKET", "minilake");
        String accessKey = System.getenv().getOrDefault("MINIO_ACCESS_KEY", "minioadmin");
        String secretKey = System.getenv().getOrDefault("MINIO_SECRET_KEY", "minioadmin");

        StorageClient storage = S3StorageClient.forMinio(endpoint, bucket, accessKey, secretKey);
        MiniLakeTable table = new MiniLakeTable(storage, "demo_events");

        List<Event> written = List.of(
                new Event("e1", "u1", "click", 1.0, 1_700_000_000_000L),
                new Event("e2", "u2", "purchase", 42.5, 1_700_000_001_000L),
                new Event("e3", "u1", "click", 1.0, 1_700_000_002_000L));

        System.out.println("Writing " + written.size() + " records...");
        String commitTime = table.write(written);
        System.out.println("Committed at " + commitTime);

        System.out.println("Reading back via timeline replay...");
        List<Event> readBack = table.read();
        System.out.println("Read " + readBack.size() + " records: " + readBack);

        Set<Event> writtenSet = new HashSet<>(written);
        Set<Event> readBackSet = new HashSet<>(readBack);
        if (!writtenSet.equals(readBackSet)) {
            throw new IllegalStateException(
                    "Round trip mismatch!\n  written:  " + written + "\n  readBack: " + readBack);
        }
        System.out.println("Round trip verified: records read back match records written.");
    }
}
