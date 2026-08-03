package com.minilake.table;

import com.minilake.model.Event;
import com.minilake.model.EventSchema;
import com.minilake.storage.StorageClient;
import org.apache.avro.generic.GenericRecord;
import org.apache.hadoop.conf.Configuration;
import org.apache.parquet.avro.AvroParquetWriter;
import org.apache.parquet.hadoop.ParquetWriter;
import org.apache.parquet.hadoop.metadata.CompressionCodecName;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Writes a batch of records to a Parquet base file and uploads it through
 * {@link StorageClient}.
 *
 * <p>Parquet's Java writer (via parquet-hadoop) only knows how to write to a Hadoop
 * {@code FileSystem}, not to an arbitrary {@code OutputStream} — so it can't write
 * directly to S3/MinIO without pulling in hadoop-aws and its S3AFileSystem, which is
 * its own can of worms (extra config, extra dependencies, a second copy of "how do I
 * talk to S3"). Day 1 sidesteps that entirely: write the Parquet file to a local temp
 * path using Hadoop's default local filesystem, read the bytes back, and hand them to
 * {@link StorageClient#put}. Storage access still only ever goes through one
 * abstraction; Parquet just never finds out that MinIO exists.
 */
public final class BaseFileWriter {

    private BaseFileWriter() {
    }

    /**
     * Writes {@code records} to a new base file for {@code fileGroup} and uploads it.
     *
     * @return the storage key the base file was written to
     */
    public static String write(
            List<Event> records,
            StorageClient storage,
            String tableName,
            FileGroup fileGroup,
            String commitTime) throws IOException {

        String key = fileGroup.baseFileKey(tableName, commitTime);
        Path localTempFile = Files.createTempFile("minilake-write-", ".parquet");
        // AvroParquetWriter refuses to write to a path that already exists.
        // createTempFile() creates an empty file as a side effect, so remove it first.
        Files.delete(localTempFile);

        org.apache.hadoop.fs.Path hadoopPath = new org.apache.hadoop.fs.Path(localTempFile.toUri());
        try (ParquetWriter<GenericRecord> writer = AvroParquetWriter.<GenericRecord>builder(hadoopPath)
                .withSchema(EventSchema.AVRO_SCHEMA)
                .withConf(new Configuration())
                .withCompressionCodec(CompressionCodecName.SNAPPY)
                .build()) {
            for (Event event : records) {
                writer.write(EventSchema.toGenericRecord(event));
            }
        }

        byte[] fileBytes = Files.readAllBytes(localTempFile);
        Files.delete(localTempFile);
        storage.put(key, fileBytes);
        return key;
    }
}
