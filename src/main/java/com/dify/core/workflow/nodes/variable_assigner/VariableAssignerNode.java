package com.dify.core.workflow.nodes.variable_assigner;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Variable Assigner Node (v2 simplified).
 *
 * Mirrors Python VariableAssigner v2 for the common case:
 * - items: [{ variable_selector, input_type, operation, value }]
 * - supports operation \"over-write\" / \"set\" with input_type \"variable\" or \"constant\".
 *
 * This is enough to support configs like:
 *   variable_selector: [iterationId, \"item\"]
 *   input_type: \"variable\"
 *   operation: \"over-write\"
 *   value: [iterationId, \"index\"]
 */
public class VariableAssignerNode extends Node {

    private static final Logger log = LoggerFactory.getLogger(VariableAssignerNode.class);

    public static class OperationItem {
        private final List<String> variableSelector;
        private final String inputType;
        private final String operation;
        private final Object value; // selector (List<String>) when inputType=variable, literal otherwise

        public OperationItem(List<String> variableSelector, String inputType, String operation, Object value) {
            this.variableSelector = variableSelector != null ? variableSelector : List.of();
            this.inputType = inputType != null ? inputType : "variable";
            this.operation = operation != null ? operation : "over-write";
            this.value = value;
        }

        public List<String> getVariableSelector() { return variableSelector; }
        public String getInputType() { return inputType; }
        public String getOperation() { return operation; }
        public Object getValue() { return value; }
    }

    private final List<OperationItem> items;
    private final String nextNodeId;

    public VariableAssignerNode(String nodeId, String name, String description,
                                List<OperationItem> items, String nextNodeId) {
        super(nodeId, "variable-assigner", name, description);
        this.items = items != null ? items : Collections.emptyList();
        this.nextNodeId = nextNodeId;
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        if (items.isEmpty()) {
            return NodeExecutionResult.success(Collections.emptyMap(), nextNodeId);
        }

        try {
            for (OperationItem item : items) {
                applyItem(item, context);
            }
            return NodeExecutionResult.success(Collections.emptyMap(), nextNodeId);
        } catch (Exception e) {
            log.error("VariableAssignerNode execution failed: {}", e.getMessage(), e);
            return NodeExecutionResult.failed("VariableAssignerNode failed: " + e.getMessage());
        }
    }

    private void applyItem(OperationItem item, WorkflowContext context) {
        if (item.getVariableSelector().size() < 2) {
            throw new IllegalArgumentException("variable_selector must be at least [nodeId, name]");
        }

        String targetKey = String.join(".", item.getVariableSelector());
        String op = normalize(item.getOperation());
        String inputType = item.getInputType() != null ? item.getInputType().toLowerCase(Locale.ROOT) : "variable";

        // Resolve source value
        Object sourceValue = null;
        if ("variable".equals(inputType)) {
            // For clear/remove-first/remove-last, Python 版不会把 value 当成 selector 使用
            if (!"clear".equals(op) && !"remove-first".equals(op) && !"remove-last".equals(op) && item.getValue() != null) {
                if (!(item.getValue() instanceof List<?> valueSelectorList)) {
                    throw new IllegalArgumentException("Variable input expects value as selector list, got: " + item.getValue());
                }
                List<String> selector = new ArrayList<>();
                for (Object o : valueSelectorList) {
                    selector.add(Objects.toString(o, null));
                }
                if (selector.size() < 2) {
                    throw new IllegalArgumentException("Source selector must be at least [nodeId, name]");
                }
                String sourceKey = String.join(".", selector);
                sourceValue = context.getVariable(sourceKey);
                if (sourceValue == null) {
                    throw new IllegalStateException("Source variable not found for selector: " + selector);
                }
            }
        } else if ("constant".equals(inputType)) {
            sourceValue = item.getValue();
        } else {
            throw new IllegalArgumentException("Unsupported input_type for variable-assigner: " + inputType);
        }

        // Current target value (for operations like clear, +=, -=, etc.)
        Object currentTargetValue = context.getVariable(targetKey);

        Object newValue;
        switch (op) {
            case "over-write":
            case "overwrite":
            case "set":
                newValue = sourceValue;
                break;
            case "clear":
                newValue = emptyValue(currentTargetValue);
                break;
            case "+=":
                if (currentTargetValue instanceof Number && sourceValue instanceof Number) {
                    Number cur = (Number) currentTargetValue;
                    Number src = (Number) sourceValue;
                    // follow Python semantics: numeric add, keep integer when possible
                    double sum = cur.doubleValue() + src.doubleValue();
                    if (cur instanceof Integer && src instanceof Integer) {
                        newValue = (int) sum;
                    } else if (cur instanceof Long && src instanceof Long) {
                        newValue = (long) sum;
                    } else {
                        newValue = sum;
                    }
                } else {
                    throw new IllegalArgumentException("Unsupported '+=' types for variable-assigner: "
                            + (currentTargetValue == null ? "null" : currentTargetValue.getClass().getSimpleName())
                            + " and "
                            + (sourceValue == null ? "null" : sourceValue.getClass().getSimpleName()));
                }
                break;
            case "-=":
                if (currentTargetValue instanceof Number && sourceValue instanceof Number) {
                    Number cur = (Number) currentTargetValue;
                    Number src = (Number) sourceValue;
                    double diff = cur.doubleValue() - src.doubleValue();
                    if (cur instanceof Integer && src instanceof Integer) {
                        newValue = (int) diff;
                    } else if (cur instanceof Long && src instanceof Long) {
                        newValue = (long) diff;
                    } else {
                        newValue = diff;
                    }
                } else {
                    throw new IllegalArgumentException("Unsupported '-=' types for variable-assigner: "
                            + (currentTargetValue == null ? "null" : currentTargetValue.getClass().getSimpleName())
                            + " and "
                            + (sourceValue == null ? "null" : sourceValue.getClass().getSimpleName()));
                }
                break;
            case "*=":
                if (currentTargetValue instanceof Number && sourceValue instanceof Number) {
                    Number cur = (Number) currentTargetValue;
                    Number src = (Number) sourceValue;
                    double prod = cur.doubleValue() * src.doubleValue();
                    if (cur instanceof Integer && src instanceof Integer) {
                        newValue = (int) prod;
                    } else if (cur instanceof Long && src instanceof Long) {
                        newValue = (long) prod;
                    } else {
                        newValue = prod;
                    }
                } else {
                    throw new IllegalArgumentException("Unsupported '*=' types for variable-assigner: "
                            + (currentTargetValue == null ? "null" : currentTargetValue.getClass().getSimpleName())
                            + " and "
                            + (sourceValue == null ? "null" : sourceValue.getClass().getSimpleName()));
                }
                break;
            case "/=":
                if (currentTargetValue instanceof Number && sourceValue instanceof Number) {
                    Number cur = (Number) currentTargetValue;
                    Number src = (Number) sourceValue;
                    double divisor = src.doubleValue();
                    if (divisor == 0.0d) {
                        throw new IllegalArgumentException("Division by zero in '/=' operation for variable-assigner");
                    }
                    // follow Python true-division semantics: always double
                    newValue = cur.doubleValue() / divisor;
                } else {
                    throw new IllegalArgumentException("Unsupported '/=' types for variable-assigner: "
                            + (currentTargetValue == null ? "null" : currentTargetValue.getClass().getSimpleName())
                            + " and "
                            + (sourceValue == null ? "null" : sourceValue.getClass().getSimpleName()));
                }
                break;
            case "remove-first":
                if (currentTargetValue instanceof List<?> list) {
                    if (list.isEmpty()) {
                        newValue = list;
                    } else {
                        newValue = new ArrayList<>(list).subList(1, list.size());
                    }
                } else {
                    // 非数组就保持不变，尽量容错
                    newValue = currentTargetValue;
                }
                break;
            case "remove-last":
                if (currentTargetValue instanceof List<?> list) {
                    if (list.isEmpty()) {
                        newValue = list;
                    } else {
                        newValue = new ArrayList<>(list).subList(0, list.size() - 1);
                    }
                } else {
                    newValue = currentTargetValue;
                }
                break;
            default:
                throw new IllegalArgumentException("Unsupported operation for variable-assigner: " + item.getOperation());
        }

        context.setVariable(targetKey, newValue);
        log.debug("VariableAssignerNode set {} = {}", targetKey, newValue);
    }

    /**
     * Approximate EMPTY_VALUE_MAPPING in Python:
     * - List -> empty list
     * - Map  -> empty map
     * - String -> ""
     * - Number -> 0 or 0.0
     * - Boolean -> false
     * - Others / null -> null
     */
    private static Object emptyValue(Object current) {
        if (current == null) {
            return null;
        }
        if (current instanceof List) {
            return Collections.emptyList();
        }
        if (current instanceof Map) {
            return Collections.emptyMap();
        }
        if (current instanceof String) {
            return "";
        }
        if (current instanceof Number) {
            return (current instanceof Float || current instanceof Double) ? 0.0d : 0;
        }
        if (current instanceof Boolean) {
            return false;
        }
        return null;
    }

    private static String normalize(String op) {
        if (op == null) return "over-write";
        return op.toLowerCase(Locale.ROOT).replace('_', '-');
    }

    @Override
    public void validate() throws Exception {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Variable-assigner must have at least one item");
        }
    }

    public List<OperationItem> getItems() {
        return items;
    }

    public String getNextNodeId() {
        return nextNodeId;
    }
}
