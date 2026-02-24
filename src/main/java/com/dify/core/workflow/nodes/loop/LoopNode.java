package com.dify.core.workflow.nodes.loop;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;
import com.dify.model.WorkflowRun;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Loop Node.
 * Aligns with Python: core/workflow/nodes/loop/loop_node.py
 * Runs inner graph (loop-start -> ... -> loop-end) up to loop_count times,
 * breaking when break_conditions are met (logical_operator and/or).
 */
public class LoopNode extends Node {

    private static final Logger log = LoggerFactory.getLogger(LoopNode.class);
    private static final ObjectMapper OM = new ObjectMapper();

    public static class BreakCondition {
        private final List<String> variableSelector;
        private final String comparisonOperator;
        private final String value;

        public BreakCondition(List<String> variableSelector, String comparisonOperator, String value) {
            this.variableSelector = variableSelector;
            this.comparisonOperator = comparisonOperator != null ? comparisonOperator : "is";
            this.value = value;
        }

        public List<String> getVariableSelector() { return variableSelector; }
        public String getComparisonOperator() { return comparisonOperator; }
        public String getValue() { return value; }
    }

    private final String innerStartNodeId;
    private final Map<String, Node> innerNodes;
    private final Map<String, String> innerEdgeMapping;
    private final List<BreakCondition> breakConditions;
    private final int loopCount;
    private final String logicalOperator;
    private final String nextNodeId;

    public LoopNode(String nodeId, String title, String desc,
                    String innerStartNodeId,
                    Map<String, Node> innerNodes,
                    Map<String, String> innerEdgeMapping,
                    List<BreakCondition> breakConditions,
                    int loopCount,
                    String logicalOperator,
                    String nextNodeId) {
        super(nodeId, "loop", title, desc);
        this.innerStartNodeId = innerStartNodeId;
        this.innerNodes = innerNodes != null ? innerNodes : Map.of();
        this.innerEdgeMapping = innerEdgeMapping != null ? innerEdgeMapping : Map.of();
        this.breakConditions = breakConditions != null ? breakConditions : List.of();
        this.loopCount = Math.max(0, loopCount);
        this.logicalOperator = "or".equalsIgnoreCase(logicalOperator) ? "or" : "and";
        this.nextNodeId = nextNodeId;
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("loop_count", loopCount);
        try {
            nodeExecution.setInputs(OM.writeValueAsString(inputs));
        } catch (Exception e) {
            log.warn("Set loop inputs failed: {}", e.getMessage());
        }

        int completedIterations = 0;
        boolean brokeByCondition = false;

        for (int i = 0; i < loopCount; i++) {
            completedIterations = i + 1;
            String currentId = innerStartNodeId;

            while (currentId != null) {
                Node innerNode = innerNodes.get(currentId);
                if (innerNode == null) {
                    log.warn("Loop inner node not found: {}", currentId);
                    break;
                }

                WorkflowNodeExecution innerExec = createInnerNodeExecution(context.getWorkflowRun(), innerNode, i + 1);
                NodeExecutionResult result = innerNode.execute(context, innerExec);

                if (result.getOutputs() != null) {
                    context.setNodeOutputs(currentId, result.getOutputs());
                    for (Map.Entry<String, Object> entry : result.getOutputs().entrySet()) {
                        if (entry.getValue() != null) {
                            String variableKey = currentId + "." + entry.getKey();
                            context.setVariable(variableKey, entry.getValue());
                        }
                    }
                }

                if (result.isFailed()) {
                    return NodeExecutionResult.failed(result.getError());
                }

                if ("loop-end".equals(innerNode.getNodeType())) {
                    break;
                }

                currentId = result.getNextNodeId();
                if (currentId == null) {
                    currentId = innerEdgeMapping.get(innerNode.getNodeId());
                }
            }

            if (evaluateBreakConditions(context)) {
                brokeByCondition = true;
                break;
            }
        }

        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("loop_round", completedIterations);
        outputs.put("completed_reason", brokeByCondition ? "loop_break" : "loop_completed");

        Map<String, Object> processData = new LinkedHashMap<>();
        processData.put("completed_reason", brokeByCondition ? "loop_break" : "loop_completed");
        processData.put("loop_round", completedIterations);
        try {
            nodeExecution.setProcessData(OM.writeValueAsString(processData));
        } catch (Exception e) {
            log.warn("Set loop process_data failed: {}", e.getMessage());
        }

        return NodeExecutionResult.success(outputs, nextNodeId);
    }

    private WorkflowNodeExecution createInnerNodeExecution(WorkflowRun run, Node node, int index) {
        WorkflowNodeExecution e = new WorkflowNodeExecution();
        e.setId(UUID.randomUUID());
        if (run != null) {
            e.setTenantId(run.getTenantId());
            e.setAppId(run.getAppId());
            e.setWorkflowId(run.getWorkflowId());
            e.setWorkflowRunId(run.getId());
            e.setCreatedByRole(run.getCreatedByRole());
            e.setCreatedBy(run.getCreatedBy());
        }
        e.setNodeId(node.getNodeId());
        e.setNodeType(node.getNodeType());
        e.setTitle(node.getName());
        e.setIndex(index);
        e.setStatus("running");
        e.setTriggeredFrom("workflow-run");
        e.setCreatedAt(java.time.LocalDateTime.now());
        e.setExecutionMetadata("{}");
        return e;
    }

    private boolean evaluateBreakConditions(WorkflowContext context) {
        if (breakConditions.isEmpty()) {
            return false;
        }
        List<Boolean> results = new ArrayList<>();
        for (BreakCondition cond : breakConditions) {
            Object actual = getValueBySelector(context, cond.getVariableSelector());
            String expected = cond.getValue();
            boolean r = evaluateOne(cond.getComparisonOperator(), actual, expected);
            results.add(r);
            if ("or".equals(logicalOperator) && r) {
                return true;
            }
            if ("and".equals(logicalOperator) && !r) {
                return false;
            }
        }
        return "and".equals(logicalOperator) && results.stream().allMatch(Boolean::booleanValue);
    }

    private static Object getValueBySelector(WorkflowContext context, List<String> selector) {
        if (selector == null || selector.size() < 2) return null;
        Map<String, Map<String, Object>> nodeOutputs = context.getNodeOutputs();
        if (nodeOutputs == null) return null;
        Map<String, Object> nodeOut = nodeOutputs.get(selector.get(0));
        if (nodeOut == null) return null;
        return nodeOut.get(selector.get(1));
    }

    private static boolean evaluateOne(String operator, Object actual, String expected) {
        if (operator == null) operator = "is";
        String actualStr = actual != null ? actual.toString() : null;
        switch (operator) {
            case "contains":
                return actualStr != null && expected != null && actualStr.contains(expected);
            case "not contains":
                return actualStr == null || expected == null || !actualStr.contains(expected);
            case "is":
                return Objects.equals(actualStr, expected);
            case "is not":
                return !Objects.equals(actualStr, expected);
            case "empty":
                return actualStr == null || actualStr.isEmpty();
            case "not empty":
                return actualStr != null && !actualStr.isEmpty();
            case "start with":
                return actualStr != null && expected != null && actualStr.startsWith(expected);
            case "end with":
                return actualStr != null && expected != null && actualStr.endsWith(expected);
            default:
                return Objects.equals(actualStr, expected);
        }
    }

    @Override
    public void validate() throws Exception {
        if (innerStartNodeId == null || innerStartNodeId.isEmpty()) {
            throw new IllegalArgumentException("Loop node must have start_node_id");
        }
        if (innerNodes == null || !innerNodes.containsKey(innerStartNodeId)) {
            throw new IllegalArgumentException("Loop inner graph must contain start node: " + innerStartNodeId);
        }
    }
}
