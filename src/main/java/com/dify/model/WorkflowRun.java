package com.dify.model;

import com.dify.model.enums.WorkflowRunTriggeredFrom;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Workflow run model
 * Corresponding to Python implementation: WorkflowRun
 * 对应数据库表: workflow_runs
 */
@Data
@Entity
@Table(name = "workflow_runs")
@EqualsAndHashCode(callSuper = false)
public class WorkflowRun {

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "app_id", nullable = false)
    private UUID appId;

    @Column(name = "workflow_id", nullable = false)
    private UUID workflowId;

    @Column(name = "type", nullable = false)
    private String type;

    @Column(name = "triggered_from", nullable = false)
    private String triggeredFrom;

    @Column(name = "version", nullable = false)
    private String version;

    @Column(name = "graph", columnDefinition = "text")
    private String graph;

    @Column(name = "inputs", columnDefinition = "text")
    private String inputs;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "outputs", columnDefinition = "text")
    private String outputs;

    @Column(name = "error", columnDefinition = "text")
    private String error;

    @Column(name = "elapsed_time", nullable = false)
    private Double elapsedTime = 0.0;

    @Column(name = "total_tokens", nullable = false)
    private Long totalTokens = 0L;

    @Column(name = "total_steps")
    private Integer totalSteps = 0;

    @Column(name = "created_by_role", nullable = false)
    private String createdByRole;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "exceptions_count")
    private Integer exceptionsCount = 0;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
        if (id == null) {
            id = UUID.randomUUID();
        }
    }

    // Helper method to set triggered from enum
    public void setTriggeredFromEnum(WorkflowRunTriggeredFrom triggeredFrom) {
        this.triggeredFrom = triggeredFrom.getValue();
    }

    // Helper method to get triggered from enum
    public WorkflowRunTriggeredFrom getTriggeredFromEnum() {
        return WorkflowRunTriggeredFrom.fromValue(triggeredFrom);
    }
}
