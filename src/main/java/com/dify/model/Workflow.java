package com.dify.model;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Workflow model
 * 对应数据库表: workflows
 */
@Data
@Entity
@Table(name = "workflows")
public class Workflow {

    public static final String VERSION_DRAFT = "draft";

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "app_id", nullable = false)
    private UUID appId;

    @Column(name = "type", nullable = false)
    private String type;

    @Column(name = "version", nullable = false)
    private String version;

    @Column(name = "marked_name")
    private String markedName;

    @Column(name = "marked_comment")
    private String markedComment;

    @Column(name = "graph", columnDefinition = "text")
    private String graph;

    @Column(name = "features", columnDefinition = "text")
    private String features;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "environment_variables", columnDefinition = "text")
    private String environmentVariables;

    @Column(name = "conversation_variables", columnDefinition = "text")
    private String conversationVariables;
}
