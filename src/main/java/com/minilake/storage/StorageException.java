package com.minilake.storage;

/** Wraps SDK-specific storage failures so callers outside this package never need to catch AWS SDK exception types. */
public class StorageException extends RuntimeException {

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
