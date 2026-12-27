package com.lxr.gdap.storage;

/**
 * Pluggable object storage gateway supporting local disk and S3-compatible backends (Garage / COS / OSS).
 */
public interface FileStorageGateway {

    /**
     * Persist an immutable private object guaranteeing existing objects are never overwritten.
     */
    String putImmutablePrivate(String objectKey, byte[] bytes, String contentType);

    /**
     * Persist or replace a private mutable object such as an organization seal or signature asset.
     */
    String putPrivate(String objectKey, byte[] bytes, String contentType);

    /**
     * Persist or replace a public non-sensitive asset (organization logo or user avatar) and return its object key.
     */
    String putPublic(String objectKey, byte[] bytes, String contentType);

    /**
     * Read required object bytes by storage reference or throw NOT_FOUND.
     */
    byte[] readRequired(String storageRef);

    /**
     * Read optional object bytes returning null when missing or unreadable.
     */
    byte[] readOptional(String storageRef);

    /**
     * Read bytes of a public asset object by its relative object key.
     */
    byte[] readPublicObject(String objectKey);

    /**
     * Delete an object reference quietly during transaction rollback or asset replacement.
     */
    void deleteQuietly(String storageRef);

    /**
     * Delete a public asset object quietly by its relative object key.
     */
    void deletePublicQuietly(String objectKey);

    /**
     * Resolve the browser-accessible URL for a public asset object key.
     */
    String resolvePublicUrl(String objectKey);
}
