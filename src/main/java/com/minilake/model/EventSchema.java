package com.minilake.model;

import org.apache.avro.Schema;
import org.apache.avro.SchemaBuilder;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;

/**
 * The Avro schema for {@link Event}, plus explicit conversions to/from Avro's
 * {@link GenericRecord}. Parquet's Java API is built around Avro records rather than
 * arbitrary POJOs, so this is the (small) adapter layer between "the type the rest of
 * the codebase uses" and "the type Parquet actually writes."
 *
 * <p>This is written out by hand instead of generated from a .avsc file by the Avro
 * Maven plugin. Codegen would save a few lines here, but for a project whose whole
 * point is to be read end-to-end, a schema you can see and a conversion method you can
 * step through beats a generated class that appears in target/ with no visible source.
 */
public final class EventSchema {

    public static final Schema AVRO_SCHEMA = SchemaBuilder.record("Event")
            .namespace("com.minilake.model")
            .fields()
            .requiredString("eventId")
            .requiredString("userId")
            .requiredString("eventType")
            .requiredDouble("amount")
            .requiredLong("eventTimeMillis")
            .endRecord();

    private EventSchema() {
    }

    public static GenericRecord toGenericRecord(Event event) {
        GenericRecord record = new GenericData.Record(AVRO_SCHEMA);
        record.put("eventId", event.getEventId());
        record.put("userId", event.getUserId());
        record.put("eventType", event.getEventType());
        record.put("amount", event.getAmount());
        record.put("eventTimeMillis", event.getEventTimeMillis());
        return record;
    }

    public static Event fromGenericRecord(GenericRecord record) {
        return new Event(
                record.get("eventId").toString(),
                record.get("userId").toString(),
                record.get("eventType").toString(),
                (double) record.get("amount"),
                (long) record.get("eventTimeMillis"));
    }
}
