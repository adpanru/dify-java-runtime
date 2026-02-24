package com.dify.core.workflow;

import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;
import com.dify.model.WorkflowRun;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Workflow engine
 * Manages the execution of a workflow
 */
public class WorkflowEngine {

    private static final Logger logger = LoggerFactory.getLogger(WorkflowEngine.class);

    private Map<String, Node> nodes;
    private String startNodeId;

    /**
     * Constructor
     * @param nodes map of node id to node
     * @param startNodeId start node id
     */
    public WorkflowEngine(Map<String, Node> nodes, String startNodeId) {
        this.nodes = nodes;
        this.startNodeId = startNodeId;
    }

    /**
     * Execute the workflow
     * @param workflowRun workflow run
     * @param inputs workflow inputs
     * @param nodeExecutionsOut list to collect node executions (will be persisted by caller)
     * @return workflow run with updated status
     */
    public WorkflowRun execute(WorkflowRun workflowRun, Map<String, Object> inputs, List<WorkflowNodeExecution> nodeExecutionsOut) {
        logger.info("Starting workflow execution: {}", workflowRun.getId());

        LocalDateTime startTime = workflowRun.getCreatedAt() != null ? workflowRun.getCreatedAt() : LocalDateTime.now();
        
        // Update workflow run status
        workflowRun.setStatus("running");

        if (nodeExecutionsOut == null) {
            nodeExecutionsOut = new ArrayList<>();
        }

        try {
            // Create workflow context
            WorkflowContext context = new WorkflowContext(workflowRun, inputs);

            // Start execution from the start node
            String currentNodeId = startNodeId;
            String predecessorNodeId = null;
            boolean executionCompleted = false;

            while (!executionCompleted && !context.isCancelled()) {
                if (currentNodeId == null) {
                    logger.info("Workflow execution completed: {}", workflowRun.getId());
                    executionCompleted = true;
                    break;
                }

                // Get current node
                Node node = nodes.get(currentNodeId);
                if (node == null) {
                    throw new IllegalArgumentException("Node not found: " + currentNodeId);
                }

                logger.info("Executing node: {} ({}) in workflow: {}", node.getName(), node.getNodeId(), workflowRun.getId());

                // Create node execution record (index = current step, 1-based)
                int stepIndex = context.getTotalSteps() + 1;
                WorkflowNodeExecution nodeExecution = createNodeExecution(workflowRun, node, stepIndex, predecessorNodeId, context);

                // Update context
                context.setCurrentNodeId(currentNodeId);

                // Execute node
                NodeExecutionResult result = node.execute(context, nodeExecution);

                // Increment total steps
                context.incrementTotalSteps();

                // Update node execution record
                updateNodeExecution(nodeExecution, result);

                nodeExecutionsOut.add(nodeExecution);

                // Store node outputs
                if (result.getOutputs() != null) {
                    context.setNodeOutputs(currentNodeId, result.getOutputs());
                    
                    // Also store in variables for cross-node reference
                    for (Map.Entry<String, Object> entry : result.getOutputs().entrySet()) {
                        if (entry.getValue() != null) {
                            String variableKey = currentNodeId + "." + entry.getKey();
                            context.setVariable(variableKey, entry.getValue());
                        }
                    }
                }

                // Check if execution failed
                if (result.isFailed()) {
                    logger.error("Node execution failed: {} in workflow: {}. Error: {}", node.getNodeId(), workflowRun.getId(), result.getError());
                    throw new RuntimeException("Node execution failed: " + result.getError());
                }

                predecessorNodeId = currentNodeId;
                currentNodeId = result.getNextNodeId();
            }

            // Update workflow run status
            LocalDateTime finishedAt = LocalDateTime.now();
            workflowRun.setStatus("succeeded");
            workflowRun.setFinishedAt(finishedAt);
            workflowRun.setOutputs(mapToJsonString(context.getOutputs()));
            
            // Calculate elapsed time (use nanoseconds for millisecond precision)
            long elapsedNanos = java.time.Duration.between(startTime, finishedAt).toNanos();
            workflowRun.setElapsedTime(elapsedNanos / 1_000_000_000.0);
            
            // Set total steps
            workflowRun.setTotalSteps(context.getTotalSteps());

            logger.info("Workflow execution completed successfully: {}", workflowRun.getId());

        } catch (Exception e) {
            logger.error("Workflow execution failed: {}", workflowRun.getId(), e);
            LocalDateTime finishedAt = LocalDateTime.now();
            workflowRun.setStatus("failed");
            workflowRun.setFinishedAt(finishedAt);
            workflowRun.setError(e.getMessage());
            
            // Calculate elapsed time even on failure (use nanoseconds for millisecond precision)
            long elapsedNanos = java.time.Duration.between(startTime, finishedAt).toNanos();
            workflowRun.setElapsedTime(elapsedNanos / 1_000_000_000.0);
        }

        return workflowRun;
    }

    /**
     * Create node execution record
     * @param workflowRun workflow run
     * @param node node
     * @param index step index (1-based)
     * @param predecessorNodeId previous node id, null for start node
     * @param context workflow context (for inputs)
     * @return node execution
     */
    private WorkflowNodeExecution createNodeExecution(WorkflowRun workflowRun, Node node, int index,
            String predecessorNodeId, WorkflowContext context) {
        WorkflowNodeExecution nodeExecution = new WorkflowNodeExecution();
        nodeExecution.setId(UUID.randomUUID());
        nodeExecution.setTenantId(workflowRun.getTenantId());
        nodeExecution.setAppId(workflowRun.getAppId());
        nodeExecution.setWorkflowId(workflowRun.getWorkflowId());
        // Node executions always use "workflow-run" as triggered_from, regardless of the workflow run's triggered_from
        nodeExecution.setTriggeredFrom("workflow-run");
        nodeExecution.setWorkflowRunId(workflowRun.getId());
        nodeExecution.setNodeId(node.getNodeId());
        nodeExecution.setNodeType(node.getNodeType());
        nodeExecution.setTitle(node.getName() != null ? node.getName() : node.getNodeType());
        nodeExecution.setStatus("running");
        nodeExecution.setIndex(index);
        nodeExecution.setPredecessorNodeId(predecessorNodeId);
        nodeExecution.setCreatedByRole(workflowRun.getCreatedByRole());
        nodeExecution.setCreatedBy(workflowRun.getCreatedBy());
        nodeExecution.setCreatedAt(LocalDateTime.now());
        nodeExecution.setInputs(mapToJsonString(context.getInputs()));
        nodeExecution.setProcessData(null);
        nodeExecution.setExecutionMetadata("{}");
        return nodeExecution;
    }

    /**
     * Update node execution record
     * @param nodeExecution node execution
     * @param result node execution result
     */
    private void updateNodeExecution(WorkflowNodeExecution nodeExecution, NodeExecutionResult result) {
        nodeExecution.setStatus(result.getStatus());
        LocalDateTime finishedAt = LocalDateTime.now();
        nodeExecution.setFinishedAt(finishedAt);
        
        // 计算执行时间（使用纳秒精度以支持毫秒级耗时）
        if (nodeExecution.getCreatedAt() != null) {
            long elapsedNanos = java.time.Duration.between(
                nodeExecution.getCreatedAt(), 
                finishedAt
            ).toNanos();
            // 转换为秒（保留毫秒精度）
            nodeExecution.setElapsedTime(elapsedNanos / 1_000_000_000.0);
        }
        
        if (result.getOutputs() != null) {
            nodeExecution.setOutputs(mapToJsonString(result.getOutputs()));
        }
        if (result.getError() != null) {
            nodeExecution.setError(result.getError());
        }
    }

    /**
     * Convert map to JSON string
     * @param map map to convert
     * @return JSON string
     */
    private String mapToJsonString(Map<String, Object> map) {
        try {
            ObjectMapper objectMapper = new ObjectMapper();
            return objectMapper.writeValueAsString(map != null ? map : Map.of());
        } catch (Exception e) {
            logger.error("Failed to serialize map to JSON", e);
            return "{}";
        }
    }
}
