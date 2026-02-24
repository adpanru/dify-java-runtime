package com.dify.repository.workflow;

import com.dify.model.WorkflowNodeExecution;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/**
 * Workflow node execution repository
 * Corresponding to Python implementation: SQLAlchemyWorkflowNodeExecutionRepository
 */
public interface WorkflowNodeExecutionRepository extends JpaRepository<WorkflowNodeExecution, UUID> {

    /**
     * Get workflow node executions by workflow run id ordered by index desc
     * @param workflowRunId workflow run id
     * @return list of workflow node executions
     */
    @Query("SELECT wne FROM WorkflowNodeExecution wne WHERE wne.workflowRunId = :workflowRunId ORDER BY wne.index DESC")
    List<WorkflowNodeExecution> findByWorkflowRunIdOrderByIndexDesc(
            @Param("workflowRunId") UUID workflowRunId
    );

    /**
     * Get workflow node executions by app id and workflow run id ordered by index desc
     * @param appId app id
     * @param workflowRunId workflow run id
     * @return list of workflow node executions
     */
    @Query("SELECT wne FROM WorkflowNodeExecution wne WHERE wne.appId = :appId AND wne.workflowRunId = :workflowRunId ORDER BY wne.index DESC")
    List<WorkflowNodeExecution> findByAppIdAndWorkflowRunIdOrderByIndexDesc(
            @Param("appId") UUID appId,
            @Param("workflowRunId") UUID workflowRunId
    );
}
