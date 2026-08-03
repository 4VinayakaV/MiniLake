package com.minilake.storage;

import java.util.List;

/**
 * The one door through which every higher layer (Parquet base files, the timeline)
 * talks to object storage. Nothing outside this package should import an S3 SDK
 * class directly.
 *
 * <p>Why bother with an interface at all, for a project with a single implementation?
 * Object storage is what makes this whole design hard in the first place — it's
 * immutable and offers no atomic multi-key transactions. Keeping every other
 * package talking to this narrow interface (rather than an S3 client) means that
 * constraint is enforced by the type system, and a local-disk or in-memory fake can
 * stand in for tests without touching MinIO.
 *
 * <p>Keys are full object paths within a single bucket, e.g.
 * {@code "events/fg1_20260730120000000.parquet"}.
 */
public interface StorageClient {

    /** Writes {@code data} to {@code key}, overwriting any existing object at that key. */
    void put(String key, byte[] data);

    /** Reads the full contents of the object at {@code key}. */
    byte[] get(String key);

    /** Lists all object keys whose key starts with {@code prefix}, in no particular order. */
    List<String> list(String prefix);

    /** Returns whether an object exists at {@code key}. */
    boolean exists(String key);

    /** Deletes the object at {@code key}, if it exists. */
    void delete(String key);
}
