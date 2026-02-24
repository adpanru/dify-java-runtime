package com.dify.core.workflow.nodes.end;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * End Node
 * Collects workflow output results per outputs config (variable + value_selector) and ends workflow execution
 */
public class EndNode extends Node {

    private final List<OutputMapping> outputMappings;

    public static class OutputMapping {
        private final String variable;
        private final List<String> valueSelector;

        public OutputMapping(String variable, List<String> valueSelector) {
            this.variable = variable;
            this.valueSelector = valueSelector;
        }

        public String getVariable() { return variable; }
        public List<String> getValueSelector() { return valueSelector; }
    }

    /**
     * Constructor with output mappings (variable + value_selector from graph)
     */
    public EndNode(String nodeId, String name, String description, List<OutputMapping> outputMappings) {
        super(nodeId, "end", name, description);
        this.outputMappings = outputMappings != null ? outputMappings : new ArrayList<>();
    }

    /**
     * Execute the End node
     * Build workflow outputs from value_selector into context, then return
     */
    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        try {
            Map<String, Object> outputs = new LinkedHashMap<>();
            Map<String, Map<String, Object>> nodeOutputs = context.getNodeOutputs();

            if (!outputMappings.isEmpty()) {
                for (OutputMapping m : outputMappings) {
                    List<String> sel = m.getValueSelector();
                    if (sel != null && sel.size() >= 2) {
                        Map<String, Object> nodeOut = nodeOutputs.get(sel.get(0));
                        if (nodeOut != null && nodeOut.containsKey(sel.get(1))) {
                            outputs.put(m.getVariable(), nodeOut.get(sel.get(1)));
                        }
                    }
                }
            }
            if (outputs.isEmpty()) {
                context.getInputs().forEach(context::setOutput);
                outputs = context.getOutputs();
            } else {
                outputs.forEach(context::setOutput);
            }

            return NodeExecutionResult.success(outputs, null);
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
        // No specific validation for End node
    }
}
