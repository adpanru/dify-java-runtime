package com.dify.core.workflow.nodes.start;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;

import java.util.Map;

/**
 * Start Node
 * Initializes workflow context and passes input parameters
 */
public class StartNode extends Node {

    private String nextNodeId;

    /**
     * Constructor
     * @param nodeId node id
     * @param name node name
     * @param description node description
     * @param nextNodeId next node id
     */
    public StartNode(String nodeId, String name, String description, String nextNodeId) {
        super(nodeId, "start", name, description);
        this.nextNodeId = nextNodeId;
    }

    /**
     * Execute the Start node
     * @param context workflow context
     * @param nodeExecution node execution
     * @return node execution result
     * @throws Exception if execution fails
     */
    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        try {
            // Get workflow inputs
            Map<String, Object> inputs = context.getInputs();

            // Create outputs - pass inputs directly as outputs (not nested)
            // This allows if-else nodes and others to reference variables directly
            // For Python compatibility, we also add the "inputs" wrapper for display
            java.util.Map<String, Object> outputs = new java.util.HashMap<>(inputs);
            outputs.put("inputs", inputs); // For EndNode compatibility

            // Return success result
            return NodeExecutionResult.success(outputs, nextNodeId);
        } catch (Exception e) {
            return NodeExecutionResult.failed(e.getMessage());
        }
    }

    /**
     * Validate node configuration
     * @throws Exception if validation fails
     */
    @Override
    public void validate() throws Exception {
        // No specific validation for Start node
    }

    /**
     * Get next node id
     * @return next node id
     */
    public String getNextNodeId() {
        return nextNodeId;
    }
}
