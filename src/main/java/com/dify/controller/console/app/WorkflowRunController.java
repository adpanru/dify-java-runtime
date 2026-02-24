package com.dify.controller.console.app;

import com.dify.dto.WorkflowNodeExecutionDTO;
import com.dify.dto.WorkflowRunDTO;
import com.dify.dto.WorkflowRunDetailDTO;
import com.dify.model.WorkflowRun;
import com.dify.service.workflow.WorkflowRunService;
import com.dify.utils.InfiniteScrollPagination;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Workflow run controller
 * Corresponding to Python implementation: WorkflowRunListApi, AdvancedChatAppWorkflowRunListApi, WorkflowRunDetailApi, WorkflowRunNodeExecutionListApi
 */
@RestController
@RequestMapping("/apps/{appId}")
public class WorkflowRunController {

    private final WorkflowRunService workflowRunService;

    @Autowired
    public WorkflowRunController(WorkflowRunService workflowRunService) {
        this.workflowRunService = workflowRunService;
    }

    /**
     * Get advanced chat app workflow run list
     * @param appId app id
     * @param lastId last id
     * @param limit limit
     * @return infinite scroll pagination
     */
    @GetMapping("/advanced-chat/workflow-runs")
    public ResponseEntity<InfiniteScrollPagination<WorkflowRun>> getAdvancedChatWorkflowRuns(
            @PathVariable("appId") UUID appId,
            @RequestParam(value = "last_id", required = false) UUID lastId,
            @RequestParam(value = "limit", defaultValue = "20") int limit
    ) {
        limit = Math.min(Math.max(1, limit), 100); // Limit between 1 and 100
        InfiniteScrollPagination<WorkflowRun> pagination = workflowRunService.getPaginateAdvancedChatWorkflowRuns(
                appId, lastId, limit
        );
        return ResponseEntity.ok(pagination);
    }

    /**
     * Get workflow run list
     * @param appId app id
     * @param lastId last id
     * @param limit limit
     * @return infinite scroll pagination
     */
    @GetMapping("/workflow-runs")
    public ResponseEntity<Map<String, Object>> getWorkflowRuns(
            @PathVariable("appId") UUID appId,
            @RequestParam(value = "last_id", required = false) UUID lastId,
            @RequestParam(value = "limit", defaultValue = "20") int limit
    ) {
        limit = Math.min(Math.max(1, limit), 100); // Limit between 1 and 100
        InfiniteScrollPagination<WorkflowRun> pagination = workflowRunService.getPaginateWorkflowRuns(
                appId, lastId, limit
        );
        
        List<WorkflowRunDTO> dtoList = pagination.getData().stream()
                .map(workflowRunService::convertToDTO)
                .collect(Collectors.toList());
        
        Map<String, Object> response = Map.of(
            "limit", pagination.getLimit(),
            "has_more", pagination.isHasMore(),
            "data", dtoList
        );
        
        return ResponseEntity.ok(response);
    }

    /**
     * Get workflow run detail
     * @param appId app id
     * @param runId run id
     * @return workflow run detail DTO
     */
    @GetMapping("/workflow-runs/{runId}")
    public ResponseEntity<WorkflowRunDetailDTO> getWorkflowRun(
            @PathVariable("appId") UUID appId,
            @PathVariable("runId") UUID runId
    ) {
        return workflowRunService.getWorkflowRunDetail(appId, runId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * Get workflow run node execution list
     * @param appId app id
     * @param runId run id
     * @return workflow node executions (same format as Python: data array, inputs/outputs as object, created_by_account)
     */
    @GetMapping("/workflow-runs/{runId}/node-executions")
    public ResponseEntity<Map<String, Object>> getWorkflowRunNodeExecutions(
            @PathVariable("appId") UUID appId,
            @PathVariable("runId") UUID runId
    ) {
        List<WorkflowNodeExecutionDTO> nodeExecutions = workflowRunService.getWorkflowRunNodeExecutionsAsDTO(
                appId, runId
        );
        return ResponseEntity.ok(Map.of("data", nodeExecutions));
    }

    /**
     * Execute workflow (simple version)
     * @param appId app id
     * @param request execute workflow request
     * @return executed workflow run
     */
    @PostMapping("/workflow-runs/execute")
    public ResponseEntity<WorkflowRun> executeWorkflow(
            @PathVariable("appId") UUID appId,
            @RequestBody ExecuteWorkflowRequest request
    ) {
        try {
            WorkflowRun executedWorkflowRun = workflowRunService.executeWorkflowFromDatabase(
                    request.getTenantId(),
                    appId,
                    request.getTriggeredFrom(),
                    request.getInputs()
            );

            return ResponseEntity.ok(executedWorkflowRun);
        } catch (Exception e) {
            throw new RuntimeException("Failed to execute workflow: " + e.getMessage(), e);
        }
    }

    /**
     * Execute workflow request (simplified)
     */
    public static class ExecuteWorkflowRequest {
        private UUID tenantId;
        private String triggeredFrom;
        private Map<String, Object> inputs;

        // Getters and setters
        public UUID getTenantId() {
            return tenantId;
        }

        public void setTenantId(UUID tenantId) {
            this.tenantId = tenantId;
        }

        public String getTriggeredFrom() {
            return triggeredFrom;
        }

        public void setTriggeredFrom(String triggeredFrom) {
            this.triggeredFrom = triggeredFrom;
        }

        public Map<String, Object> getInputs() {
            return inputs;
        }

        public void setInputs(Map<String, Object> inputs) {
            this.inputs = inputs;
        }
    }
}
