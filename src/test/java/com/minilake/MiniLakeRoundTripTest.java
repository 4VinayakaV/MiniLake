package com.minilake;

import com.minilake.model.Event;
import com.minilake.storage.S3StorageClient;
import com.minilake.table.BaseFileWriter;
import com.minilake.table.FileGroup;
import com.minilake.table.MiniLakeTable;
import com.minilake.timeline.InstantTimeGenerator;
import com.minilake.timeline.Timeline;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the storage/parquet/timeline stack against a real MinIO instance started by
 * Testcontainers, so `mvn test` is hermetic and doesn't depend on the docker-compose
 * MinIO the demo uses. Requires a local Docker daemon.
 */
@Testcontainers
class MiniLakeRoundTripTest {

    @Container
    static final GenericContainer<?> minio = new GenericContainer<>(DockerImageName.parse("minio/minio:latest"))
            .withExposedPorts(9000)
            .withEnv("MINIO_ROOT_USER", "minioadmin")
            .withEnv("MINIO_ROOT_PASSWORD", "minioadmin")
            .withCommand("server", "/data")
            .waitingFor(Wait.forHttp("/minio/health/live").forPort(9000));

    static S3StorageClient storage;

    @BeforeAll
    static void setUp() {
        String endpoint = "http://" + minio.getHost() + ":" + minio.getMappedPort(9000);
        storage = S3StorageClient.forMinio(endpoint, "minilake-test", "minioadmin", "minioadmin");
        // No docker-compose "create-bucket" sidecar here, since this container is
        // ephemeral and freshly created per test run, so the test bootstraps its own bucket.
        storage.createBucketIfNotExists();
    }

    @Test
    void writeCommitReplayRead_returnsExactlyTheRecordsWritten() throws IOException {
        String tableName = "events_" + UUID.randomUUID();
        MiniLakeTable table = new MiniLakeTable(storage, tableName);

        List<Event> written = List.of(
                new Event("e1", "u1", "click", 1.0, 1000L),
                new Event("e2", "u2", "purchase", 42.5, 2000L),
                new Event("e3", "u1", "click", 1.0, 3000L));

        table.write(written);
        List<Event> readBack = table.read();

        Set<Event> writtenSet = new HashSet<>(written);
        Set<Event> readBackSet = new HashSet<>(readBack);
        assertEquals(writtenSet, readBackSet, "records read back via replay must equal records written");
        assertEquals(written.size(), readBack.size(), "no duplicate or missing records");
    }

    @Test
    void recordsFromAnInflightOnlyCommit_areNotVisibleToTheReader() throws IOException {
        String tableName = "events_" + UUID.randomUUID();
        Timeline timeline = new Timeline(storage, tableName);

        // Drive the timeline through REQUESTED -> INFLIGHT by hand, and write the base
        // file, but deliberately never call timeline.completeCommit(...). This
        // simulates a writer that crashed mid-commit, and is exactly the situation
        // MiniLakeTable.write() is designed never to leave a reader able to see.
        String commitTime = InstantTimeGenerator.next();
        timeline.createRequested(commitTime);
        timeline.transitionToInflight(commitTime);

        FileGroup fileGroup = FileGroup.newFileGroup();
        List<Event> hiddenRecords = List.of(new Event("hidden1", "u9", "click", 9.0, 9000L));
        BaseFileWriter.write(hiddenRecords, storage, tableName, fileGroup, commitTime);

        MiniLakeTable table = new MiniLakeTable(storage, tableName);
        List<Event> readBack = table.read();

        assertTrue(readBack.isEmpty(), "reader must not see records from a commit that never reached COMPLETED");
    }
}
