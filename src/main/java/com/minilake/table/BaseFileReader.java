package com.minilake.table;

import com.minilake.model.Event;
import com.minilake.model.EventSchema;
import com.minilake.storage.StorageClient;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.apache.hadoop.conf.Configuration;
import org.apache.parquet.avro.AvroParquetReader;
import org.apache.parquet.hadoop.ParquetReader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads a Parquet base file back into {@link Event} records.
 *
 * <p>Mirrors {@link BaseFileWriter}'s approach: download the object to a local temp
 * file via {@link StorageClient#get}, then let Parquet's Java reader work against that
 * local file rather than against S3/MinIO directly.
 */
public final class BaseFileReader {

    private BaseFileReader() {
    }

    public static List<Event> read(String key, StorageClient storage) throws IOException {
        byte[] fileBytes = storage.get(key);
        Path localTempFile = Files.createTempFile("minilake-read-", ".parquet");
        Files.write(localTempFile, fileBytes);

        List<Event> records = new ArrayList<>();
        try {
            org.apache.hadoop.fs.Path hadoopPath = new org.apache.hadoop.fs.Path(localTempFile.toUri());
            try (ParquetReader<GenericRecord> reader = AvroParquetReader.<GenericRecord>builder(hadoopPath)
                    // Without this, parquet-avro defaults to Avro's "specific" data
                    // model, which looks for a Java class matching the schema's full
                    // name (com.minilake.model.Event) to instantiate directly. It finds
                    // one — our own Event POJO — but that class isn't Avro-generated
                    // (no no-arg constructor), so instantiation blows up. Forcing the
                    // generic model makes the reader hand back GenericRecord always,
                    // which is what EventSchema.fromGenericRecord expects anyway.
                    // (Must come before withConf(): withConf() returns the narrower
                    // ParquetReader.Builder type, which doesn't expose withDataModel.)
                    .withDataModel(GenericData.get())
                    .withConf(new Configuration())
                    .build()) {
                GenericRecord record;
                while ((record = reader.read()) != null) {
                    records.add(EventSchema.fromGenericRecord(record));
                }
            }
        } finally {
            Files.delete(localTempFile);
        }
        return records;
    }
}
