package com.dify.service.file.impl;

import com.dify.service.file.LocalFileStorageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class LocalFileStorageServiceImpl implements LocalFileStorageService {

    private static final Logger log = LoggerFactory.getLogger(LocalFileStorageServiceImpl.class);
    private static final ObjectMapper OM = new ObjectMapper();

    @Value("${file.storage.base-dir:${java.io.tmpdir:/tmp}/dify_upload_files}")
    private String baseDir;

    private Path basePath;

    @PostConstruct
    public void init() {
        basePath = Path.of(baseDir);
        try {
            Files.createDirectories(basePath);
            log.info("Local file storage base dir: {}", basePath.toAbsolutePath());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to create file storage directory: " + baseDir, e);
        }
    }

    @Override
    public void save(String fileId, byte[] content, String filename, String mimeType, String extension) {
        if (fileId == null || fileId.isBlank()) {
            fileId = UUID.randomUUID().toString();
        }
        Path filePath = basePath.resolve(sanitize(fileId));
        Path metaPath = basePath.resolve(sanitize(fileId) + ".meta");
        try {
            Files.write(filePath, content);
            Map<String, String> meta = Map.of(
                "filename", filename != null ? filename : "",
                "mime_type", mimeType != null ? mimeType : "application/octet-stream",
                "extension", extension != null ? extension : ""
            );
            Files.writeString(metaPath, OM.writeValueAsString(meta), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.error("Failed to save file {}: {}", fileId, e.getMessage());
            throw new RuntimeException("Failed to save file: " + e.getMessage(), e);
        }
    }

    @Override
    public Optional<LoadedFile> load(String fileId) {
        if (fileId == null || fileId.isBlank()) return Optional.empty();
        Path filePath = basePath.resolve(sanitize(fileId));
        Path metaPath = basePath.resolve(sanitize(fileId) + ".meta");
        if (!Files.isRegularFile(filePath)) return Optional.empty();
        try {
            byte[] content = Files.readAllBytes(filePath);
            String filename = "";
            String mimeType = "application/octet-stream";
            String extension = "";
            if (Files.isRegularFile(metaPath)) {
                String json = Files.readString(metaPath, StandardCharsets.UTF_8);
                @SuppressWarnings("unchecked")
                Map<String, String> meta = OM.readValue(json, Map.class);
                filename = meta.getOrDefault("filename", "");
                mimeType = meta.getOrDefault("mime_type", mimeType);
                extension = meta.getOrDefault("extension", "");
            }
            return Optional.of(new LoadedFile(content, filename, mimeType, extension));
        } catch (Exception e) {
            log.error("Failed to load file {}: {}", fileId, e.getMessage());
            return Optional.empty();
        }
    }

    private static String sanitize(String fileId) {
        return fileId.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
