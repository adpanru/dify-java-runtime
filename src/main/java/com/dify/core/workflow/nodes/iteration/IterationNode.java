package com.dify.core.workflow.nodes.iteration;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;
import com.dify.model.WorkflowRun;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Iteration Node.
 * 对齐 Python: core/workflow/nodes/iteration/iteration_node.py 的核心语义（串行+错误处理）。
 *
 * 目前实现：
 * - 支持 iterator_selector / output_selector
 * - 支持 error_handle_mode: terminated / continue-on-error / remove-abnormal-output
 * - is_parallel=true 时暂时仍按串行执行（功能结果对齐，性能未做并行优化）
 */
public class IterationNode extends Node {

    private static final Logger log = LoggerFactory.getLogger(IterationNode.class);
    private static final ObjectMapper OM = new ObjectMapper();

    public static final String ERROR_MODE_TERMINATED = "terminated";
    public static final String ERROR_MODE_CONTINUE_ON_ERROR = "continue-on-error";
    public static final String ERROR_MODE_REMOVE_ABNORMAL_OUTPUT = "remove-abnormal-output";

    private final List<String> iteratorSelector;
    private final List<String> outputSelector;
    private final String innerStartNodeId;
    private final Map<String, Node> innerNodes;
    private final Map<String, String> innerEdgeMapping;
    private final boolean isParallel;
    private final int parallelNums;
    private final String errorHandleMode;
    private final String nextNodeId;

    public IterationNode(
            String nodeId,
            String title,
            String desc,
            List<String> iteratorSelector,
            List<String> outputSelector,
            String innerStartNodeId,
            Map<String, Node> innerNodes,
            Map<String, String> innerEdgeMapping,
            boolean isParallel,
            int parallelNums,
            String errorHandleMode,
            String nextNodeId
    ) {
        super(nodeId, "iteration", title, desc);
        this.iteratorSelector = iteratorSelector != null ? iteratorSelector : List.of();
        this.outputSelector = outputSelector != null ? outputSelector : List.of();
        this.innerStartNodeId = innerStartNodeId;
        this.innerNodes = innerNodes != null ? innerNodes : Map.of();
        this.innerEdgeMapping = innerEdgeMapping != null ? innerEdgeMapping : Map.of();
        this.isParallel = isParallel;
        this.parallelNums = parallelNums > 0 ? parallelNums : 10;
        this.errorHandleMode = errorHandleMode != null ? errorHandleMode : ERROR_MODE_TERMINATED;
        this.nextNodeId = nextNodeId;
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        Object rawIterator = getValueBySelector(context, iteratorSelector);

        if (rawIterator == null) {
            log.warn("Iteration iterator variable {} not found, treat as empty list.", iteratorSelector);
            Map<String, Object> outputs = Map.of("output", Collections.emptyList());
            context.setNodeOutputs(getNodeId(), outputs);
            context.setVariable(getNodeId() + ".output", Collections.emptyList());
            return NodeExecutionResult.success(outputs, nextNodeId);
        }

        if (!(rawIterator instanceof List<?>)) {
            return NodeExecutionResult.failed("Iteration iterator value must be a list, but got: " + rawIterator.getClass());
        }

        List<?> items = new ArrayList<>((List<?>) rawIterator);
        if (items.isEmpty()) {
            Map<String, Object> outputs = Map.of("output", Collections.emptyList());
            context.setNodeOutputs(getNodeId(), outputs);
            context.setVariable(getNodeId() + ".output", Collections.emptyList());
            return NodeExecutionResult.success(outputs, nextNodeId);
        }

        // 串行实现；若 isParallel=true，仅打印日志，语义保持一致
        if (isParallel) {
            log.warn("Iteration node {} is configured as parallel, but Java implementation currently runs sequentially.", getNodeId());
        }

        List<Object> outputsList = new CopyOnWriteArrayList<>(Arrays.asList(new Object[items.size()]));

        WorkflowRun run = context.getWorkflowRun();

        for (int index = 0; index < items.size(); index++) {
            Object item = items.get(index);
            context.setVariable(getNodeId() + ".index", index);
            context.setVariable(getNodeId() + ".item", item);

            try {
                runSingleIteration(context, run, index);
                Object iterOutput = getValueBySelector(context, outputSelector);
                outputsList.set(index, iterOutput);
            } catch (Exception e) {
                log.error("Iteration {} single run failed at index {}: {}", getNodeId(), index, e.getMessage());
                switch (errorHandleMode) {
                    case ERROR_MODE_CONTINUE_ON_ERROR:
                        outputsList.set(index, null);
                        continue;
                    case ERROR_MODE_REMOVE_ABNORMAL_OUTPUT:
                        outputsList.set(index, null);
                        continue;
                    case ERROR_MODE_TERMINATED:
                    default:
                        return NodeExecutionResult.failed(e.getMessage());
                }
            }
        }

        List<Object> finalOutputs;
        if (ERROR_MODE_REMOVE_ABNORMAL_OUTPUT.equals(errorHandleMode)) {
            finalOutputs = new ArrayList<>();
            for (Object v : outputsList) {
                if (v != null) {
                    finalOutputs.add(v);
                }
            }
        } else {
            finalOutputs = outputsList;
        }

        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("output", finalOutputs);
        context.setNodeOutputs(getNodeId(), outputs);
        context.setVariable(getNodeId() + ".output", finalOutputs);

        try {
            Map<String, Object> processData = new LinkedHashMap<>();
            processData.put("iterator_length", items.size());
            processData.put("error_handle_mode", errorHandleMode);
            nodeExecution.setProcessData(OM.writeValueAsString(processData));
        } catch (Exception e) {
            log.warn("Set iteration process_data failed: {}", e.getMessage());
        }

        return NodeExecutionResult.success(outputs, nextNodeId);
    }

    /**
     * 执行一次内部子图（从 iteration-start 开始），直到无后继节点。
     */
    private void runSingleIteration(WorkflowContext context, WorkflowRun run, int iterIndex) throws Exception {
        String currentId = innerStartNodeId;

        while (currentId != null) {
            Node innerNode = innerNodes.get(currentId);
            if (innerNode == null) {
                throw new IllegalStateException("Iteration inner node not found: " + currentId);
            }

            WorkflowNodeExecution innerExec = createInnerNodeExecution(run, innerNode, iterIndex + 1);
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
                throw new RuntimeException("Iteration inner node failed: " + result.getError());
            }

            String nextId = result.getNextNodeId();
            if (nextId == null) {
                nextId = innerEdgeMapping.get(innerNode.getNodeId());
            }
            currentId = nextId;
        }
    }

    private static Object getValueBySelector(WorkflowContext context, List<String> selector) {
        if (selector == null || selector.size() < 2) return null;
        Map<String, Map<String, Object>> nodeOutputs = context.getNodeOutputs();
        if (nodeOutputs == null) return null;
        Map<String, Object> nodeOut = nodeOutputs.get(selector.get(0));
        if (nodeOut == null) return null;
        return nodeOut.get(selector.get(1));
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
        e.setCreatedAt(LocalDateTime.now());
        e.setExecutionMetadata("{}");
        return e;
    }

    @Override
    public void validate() throws Exception {
        if (iteratorSelector == null || iteratorSelector.size() < 2) {
            throw new IllegalArgumentException("Iteration node must have iterator_selector");
        }
        if (outputSelector == null || outputSelector.size() < 2) {
            throw new IllegalArgumentException("Iteration node must have output_selector");
        }
        if (innerStartNodeId == null || innerStartNodeId.isEmpty()) {
            throw new IllegalArgumentException("Iteration node must have start_node_id");
        }
        if (innerNodes == null || !innerNodes.containsKey(innerStartNodeId)) {
            throw new IllegalArgumentException("Iteration inner graph must contain start node: " + innerStartNodeId);
        }
    }
}

