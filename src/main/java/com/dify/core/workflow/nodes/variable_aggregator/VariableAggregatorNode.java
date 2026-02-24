package com.dify.core.workflow.nodes.variable_aggregator;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Variable Aggregator Node
 * Mirrors Python: takes a list of variable selectors; outputs the first available variable as "output".
 * Used to merge results from multiple branches (e.g. if-else) where only one branch runs.
 */
public class VariableAggregatorNode extends Node {

    /** List of selectors [nodeId, outputName], e.g. [["1769761047885", "result"], ["1770031654488", "result"]] */
    private final List<List<String>> variables;
    private final String outputType;
    private final String nextNodeId;

    public VariableAggregatorNode(String nodeId, String name, String description,
                                  List<List<String>> variables, String outputType, String nextNodeId) {
        super(nodeId, "variable-aggregator", name, description);
        this.variables = variables != null ? variables : Collections.emptyList();
        this.outputType = outputType;
        this.nextNodeId = nextNodeId;
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        Map<String, Object> outputs = new LinkedHashMap<>();

        for (List<String> selector : variables) {
            if (selector == null || selector.size() < 2) continue;
            String variableKey = selector.get(0) + "." + selector.get(1);
            Object value = context.getVariable(variableKey);
            if (value != null) {
                outputs.put("output", value);
                break;
            }
        }

        return NodeExecutionResult.success(outputs, nextNodeId);
    }

    @Override
    public void validate() throws Exception {
        // Python allows empty variables; node then outputs nothing and continues
    }

    public List<List<String>> getVariables() {
        return variables;
    }

    public String getOutputType() {
        return outputType;
    }

    public String getNextNodeId() {
        return nextNodeId;
    }
}
