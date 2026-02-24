package com.dify.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Response for file upload (compatible with Dify console file_fields).
 */
public class UploadFileResponseDTO {

    private String id;
    private String name;
    private long size;
    private String extension;
    private String mimeType;

    public UploadFileResponseDTO() {}

    public UploadFileResponseDTO(String id, String name, long size, String extension, String mimeType) {
        this.id = id;
        this.name = name;
        this.size = size;
        this.extension = extension;
        this.mimeType = mimeType;
    }

    public static UploadFileResponseDTO from(String id, String name, long size, String extension, String mimeType) {
        return new UploadFileResponseDTO(id, name, size, extension != null ? extension : "", mimeType != null ? mimeType : "application/octet-stream");
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public long getSize() { return size; }
    public void setSize(long size) { this.size = size; }

    public String getExtension() { return extension; }
    public void setExtension(String extension) { this.extension = extension; }

    @JsonProperty("mime_type")
    public String getMimeType() { return mimeType; }
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }
}
