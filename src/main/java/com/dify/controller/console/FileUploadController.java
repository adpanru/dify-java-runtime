package com.dify.controller.console;

import com.dify.dto.UploadFileResponseDTO;
import com.dify.service.file.LocalFileStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

/**
 * Console file upload API (local storage only).
 * POST /console/api/files/upload - same path as Dify console.
 */
@RestController
@RequestMapping("/console/api")
public class FileUploadController {

    private static final Logger log = LoggerFactory.getLogger(FileUploadController.class);

    private final LocalFileStorageService localFileStorage;

    public FileUploadController(LocalFileStorageService localFileStorage) {
        this.localFileStorage = localFileStorage;
    }

    @PostMapping(value = "/files/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UploadFileResponseDTO> upload(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        String filename = file.getOriginalFilename();
        if (filename == null || filename.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        String ext = "";
        int lastDot = filename.lastIndexOf('.');
        if (lastDot >= 0 && lastDot < filename.length() - 1) {
            ext = "." + filename.substring(lastDot + 1).toLowerCase();
        }
        String mimeType = file.getContentType();
        if (mimeType == null || mimeType.isBlank()) {
            mimeType = "application/octet-stream";
        }
        String fileId = UUID.randomUUID().toString();
        try {
            byte[] content = file.getBytes();
            localFileStorage.save(fileId, content, filename, mimeType, ext);
            UploadFileResponseDTO dto = UploadFileResponseDTO.from(
                fileId, filename, content.length, ext, mimeType
            );
            log.info("File uploaded: id={}, name={}, size={}", fileId, filename, content.length);
            return ResponseEntity.status(201).body(dto);
        } catch (Exception e) {
            log.error("Upload failed: {}", e.getMessage());
            return ResponseEntity.internalServerError().build();
        }
    }
}
