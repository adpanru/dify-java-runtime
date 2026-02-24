package com.dify.service.file;

import java.util.Optional;

/**
 * Local file storage for uploads (document extractor, etc.).
 * Saves file bytes and metadata by upload_file_id; no media platform.
 */
public interface LocalFileStorageService {

    /**
     * Save file content and metadata. Overwrites if id exists.
     * @param fileId upload file id (UUID string)
     * @param content file bytes
     * @param filename original filename
     * @param mimeType MIME type
     * @param extension file extension including dot, e.g. ".xlsx"
     */
    void save(String fileId, byte[] content, String filename, String mimeType, String extension);

    /**
     * Load file content by id.
     * @param fileId upload file id
     * @return loaded file with content and metadata, or empty if not found
     */
    Optional<LoadedFile> load(String fileId);

    /** Loaded file: bytes + metadata for extraction */
    record LoadedFile(byte[] content, String filename, String mimeType, String extension) {}
}
