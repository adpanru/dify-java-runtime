package com.dify.model;

import com.dify.model.enums.WorkflowNodeExecutionTriggeredFrom;
import lombok.Data;
import lombok.EqualsAndHashCode;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Workflow node execution model
 * Corresponding to Python implementation: WorkflowNodeExecutionModel
 * 对应数据库表: workflow_node_executions
 */
@Data
@Entity
@Table(name = "workflow_node_executions")
@EqualsAndHashCode(callSuper = false)
public class WorkflowNodeExecution {

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "app_id", nullable = false)
    private UUID appId;

    @Column(name = "workflow_id", nullable = false)
    private UUID workflowId;

    @Column(name = "triggered_from", nullable = false)
    private String triggeredFrom;

    @Column(name = "workflow_run_id")
    private UUID workflowRunId;

    @Column(name = "index", nullable = false)
    private Integer index;

    @Column(name = "predecessor_node_id")
    private String predecessorNodeId;

    @Column(name = "node_id", nullable = false)
    private String nodeId;

    @Column(name = "node_type", nullable = false)
    private String nodeType;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "inputs", columnDefinition = "text")
    private String inputs;

    @Column(name = "process_data", columnDefinition = "text")
    private String processData;

    @Column(name = "outputs", columnDefinition = "text")
    private String outputs;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "error", columnDefinition = "text")
    private String error;

    @Column(name = "elapsed_time", nullable = false)
    private Double elapsedTime = 0.0;

    @Column(name = "execution_metadata", columnDefinition = "text")
    private String executionMetadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "created_by_role", nullable = false)
    private String createdByRole;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "node_execution_id")
    private String nodeExecutionId;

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
    public void setTriggeredFromEnum(WorkflowNodeExecutionTriggeredFrom triggeredFrom) {
        this.triggeredFrom = triggeredFrom.getValue();
    }

    // Helper method to get triggered from enum
    public WorkflowNodeExecutionTriggeredFrom getTriggeredFromEnum() {
        return WorkflowNodeExecutionTriggeredFrom.fromValue(triggeredFrom);
    }
}
