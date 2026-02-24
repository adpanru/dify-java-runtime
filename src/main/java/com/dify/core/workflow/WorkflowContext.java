package com.dify.core.workflow;

import com.dify.model.WorkflowRun;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Workflow context
 * Manages the execution context for a workflow run
 */
public class WorkflowContext {

    private WorkflowRun workflowRun;
    private Map<String, Object> variables;
    private Map<String, Object> inputs;
    private Map<String, Object> outputs;
    private Map<String, Map<String, Object>> nodeOutputs;
    private String currentNodeId;
    private boolean cancelled;
    private int totalSteps;

    /**
     * Constructor
     * @param workflowRun workflow run
     * @param inputs workflow inputs
     */
    public WorkflowContext(WorkflowRun workflowRun, Map<String, Object> inputs) {
        this.workflowRun = workflowRun;
        this.inputs = inputs != null ? inputs : new ConcurrentHashMap<>();
        this.variables = new ConcurrentHashMap<>();
        this.outputs = new ConcurrentHashMap<>();
        this.nodeOutputs = new ConcurrentHashMap<>();
        this.cancelled = false;
        this.totalSteps = 0;
    }

    /**
     * Get workflow run
     * @return workflow run
     */
    public WorkflowRun getWorkflowRun() {
        return workflowRun;
    }

    /**
     * Get variables
     * @return variables
     */
    public Map<String, Object> getVariables() {
        return variables;
    }

    /**
     * Set variable
     * @param key variable key
     * @param value variable value
     */
    public void setVariable(String key, Object value) {
        this.variables.put(key, value);
    }

    /**
     * Get variable
     * @param key variable key
     * @return variable value
     */
    public Object getVariable(String key) {
        return this.variables.get(key);
    }

    /**
     * Get inputs
     * @return inputs
     */
    public Map<String, Object> getInputs() {
        return inputs;
    }

    /**
     * Get outputs
     * @return outputs
     */
    public Map<String, Object> getOutputs() {
        return outputs;
    }

    /**
     * Set output
     * @param key output key
     * @param value output value
     */
    public void setOutput(String key, Object value) {
        this.outputs.put(key, value);
    }

    /**
     * Get node outputs
     * @return node outputs
     */
    public Map<String, Map<String, Object>> getNodeOutputs() {
        return nodeOutputs;
    }

    /**
     * Set node output
     * @param nodeId node id
     * @param outputs node outputs
     */
    public void setNodeOutputs(String nodeId, Map<String, Object> outputs) {
        this.nodeOutputs.put(nodeId, outputs);
    }

    /**
     * Get current node id
     * @return current node id
     */
    public String getCurrentNodeId() {
        return currentNodeId;
    }

    /**
     * Set current node id
     * @param currentNodeId current node id
     */
    public void setCurrentNodeId(String currentNodeId) {
        this.currentNodeId = currentNodeId;
    }

    /**
     * Check if workflow is cancelled
     * @return true if cancelled
     */
    public boolean isCancelled() {
        return cancelled;
    }

    /**
     * Cancel workflow execution
     */
    public void cancel() {
        this.cancelled = true;
    }

    /**
     * Get value from context (inputs, variables, or node outputs)
     * @param key value key
     * @return value
     */
    public Object getValue(String key) {
        // Try variables first
        if (variables.containsKey(key)) {
            return variables.get(key);
        }
        
        // Then try inputs
        if (inputs.containsKey(key)) {
            return inputs.get(key);
        }
        
        // Then try outputs
        if (outputs.containsKey(key)) {
            return outputs.get(key);
        }
        
        return null;
    }

    /**
     * Get total steps
     * @return total steps
     */
    public int getTotalSteps() {
        return totalSteps;
    }

    /**
     * Increment total steps
     */
    public void incrementTotalSteps() {
        this.totalSteps++;
    }
}
