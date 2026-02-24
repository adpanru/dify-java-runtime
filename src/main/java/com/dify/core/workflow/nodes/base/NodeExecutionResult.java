package com.dify.core.workflow.nodes.base;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/**
 * Node execution result
 * Represents the result of a node execution
 */
public class NodeExecutionResult {

    private String status;
    private Map<String, Object> outputs;
    private String error;
    private String nextNodeId;

    /**
     * Constructor
     * @param status execution status
     * @param outputs execution outputs
     * @param error error message if any
     * @param nextNodeId next node id to execute
     */
    public NodeExecutionResult(String status, Map<String, Object> outputs, String error, String nextNodeId) {
        this.status = status;
        this.outputs = outputs;
        this.error = error;
        this.nextNodeId = nextNodeId;
    }

    /**
     * Get execution status
     * @return status
     */
    public String getStatus() {
        return status;
    }

    /**
     * Set execution status
     * @param status status
     */
    public void setStatus(String status) {
        this.status = status;
    }

    /**
     * Get execution outputs
     * @return outputs
     */
    public Map<String, Object> getOutputs() {
        return outputs;
    }

    /**
     * Set execution outputs
     * @param outputs outputs
     */
    public void setOutputs(Map<String, Object> outputs) {
        this.outputs = outputs;
    }

    /**
     * Get error message
     * @return error
     */
    public String getError() {
        return error;
    }

    /**
     * Set error message
     * @param error error
     */
    public void setError(String error) {
        this.error = error;
    }

    /**
     * Get next node id
     * @return next node id
     */
    public String getNextNodeId() {
        return nextNodeId;
    }

    /**
     * Set next node id
     * @param nextNodeId next node id
     */
    public void setNextNodeId(String nextNodeId) {
        this.nextNodeId = nextNodeId;
    }

    /**
     * Check if execution was successful
     * @return true if successful
     */
    public boolean isSuccessful() {
        return "succeeded".equals(status);
    }

    /**
     * Check if execution failed
     * @return true if failed
     */
    public boolean isFailed() {
        return "failed".equals(status);
    }

    /**
     * Create a success result
     * @param outputs execution outputs
     * @param nextNodeId next node id
     * @return success result
     */
    public static NodeExecutionResult success(Map<String, Object> outputs, String nextNodeId) {
        return new NodeExecutionResult("succeeded", outputs, null, nextNodeId);
    }

    /**
     * Create a failed result
     * @param error error message
     * @return failed result
     */
    public static NodeExecutionResult failed(String error) {
        return new NodeExecutionResult("failed", null, error, null);
    }
}
