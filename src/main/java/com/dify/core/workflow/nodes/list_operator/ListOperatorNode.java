package com.dify.core.workflow.nodes.list_operator;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * List Operator Node.
 *
 * 简化版对齐 Python ListOperatorNode 的常见用法：
 * - 从 variable selector 读取一个列表（通常是 number/string/file 的数组）
 * - 可选的：
 *   - filter_by：按条件过滤（当前仅对数字/字符串做简单实现）
 *   - extract_by：取第 N 条记录（1-based），将结果变成单元素列表
 *   - order_by：对列表排序（数字或字符串），file 暂时只支持原顺序
 *   - limit：截取前 size 条
 * - 输出：
 *   - result：处理后的列表
 *   - first_record：列表第一条元素或 null
 *   - last_record：列表最后一条元素或 null
 */
public class ListOperatorNode extends Node {

    private static final Logger log = LoggerFactory.getLogger(ListOperatorNode.class);

    public static class FilterCondition {
        private final String key;
        private final String comparisonOperator;
        private final Object value;

        public FilterCondition(String key, String comparisonOperator, Object value) {
            this.key = key != null ? key : "";
            this.comparisonOperator = comparisonOperator != null ? comparisonOperator : "";
            this.value = value;
        }
    }

    public static class FilterBy {
        private final boolean enabled;
        private final List<FilterCondition> conditions;

        public FilterBy(boolean enabled, List<FilterCondition> conditions) {
            this.enabled = enabled;
            this.conditions = conditions != null ? conditions : List.of();
        }
    }

    public static class OrderBy {
        private final boolean enabled;
        private final String key;
        private final String value; // "asc" / "desc"

        public OrderBy(boolean enabled, String key, String value) {
            this.enabled = enabled;
            this.key = key != null ? key : "";
            this.value = value != null ? value : "asc";
        }
    }

    public static class Limit {
        private final boolean enabled;
        private final int size;

        public Limit(boolean enabled, int size) {
            this.enabled = enabled;
            this.size = size;
        }
    }

    public static class ExtractBy {
        private final boolean enabled;
        private final String serial; // 1-based index (string, 可能包含模板)

        public ExtractBy(boolean enabled, String serial) {
            this.enabled = enabled;
            this.serial = serial != null ? serial : "1";
        }
    }

    private final List<String> variableSelector;
    private final FilterBy filterBy;
    private final OrderBy orderBy;
    private final Limit limit;
    private final ExtractBy extractBy;
    private final String varType;
    private final String itemVarType;
    private final String nextNodeId;

    public ListOperatorNode(String nodeId,
                            String name,
                            String description,
                            List<String> variableSelector,
                            FilterBy filterBy,
                            OrderBy orderBy,
                            Limit limit,
                            ExtractBy extractBy,
                            String varType,
                            String itemVarType,
                            String nextNodeId) {
        super(nodeId, "list-operator", name, description);
        this.variableSelector = variableSelector != null ? variableSelector : List.of();
        this.filterBy = filterBy != null ? filterBy : new FilterBy(false, List.of());
        this.orderBy = orderBy != null ? orderBy : new OrderBy(false, "", "asc");
        this.limit = limit != null ? limit : new Limit(false, -1);
        this.extractBy = extractBy != null ? extractBy : new ExtractBy(false, "1");
        this.varType = varType != null ? varType : "";
        this.itemVarType = itemVarType != null ? itemVarType : "";
        this.nextNodeId = nextNodeId;
    }

    @Override
    @SuppressWarnings("unchecked")
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        String key = buildVariableKey(variableSelector);
        Object raw = key != null ? context.getVariable(key) : null;

        List<Object> list;
        if (raw instanceof List<?>) {
            list = new ArrayList<>((List<Object>) raw);
        } else if (raw == null) {
            list = new ArrayList<>();
        } else {
            log.warn("ListOperatorNode: variable {} is not a list, got {} -> treat as empty", key, raw.getClass());
            list = new ArrayList<>();
        }

        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("variable", list);
        nodeExecution.setInputs(toJsonSafe(inputs));

        Map<String, Object> processData = new LinkedHashMap<>();
        processData.put("variable", list);
        nodeExecution.setProcessData(toJsonSafe(processData));

        // 空列表直接返回
        if (list.isEmpty()) {
            Map<String, Object> outputs = new LinkedHashMap<>();
            outputs.put("result", list);
            outputs.put("first_record", null);
            outputs.put("last_record", null);
            return NodeExecutionResult.success(outputs, nextNodeId);
        }

        try {
            // Filter
            if (filterBy.enabled && !filterBy.conditions.isEmpty()) {
                list = applyFilter(list);
            }

            // Extract
            if (extractBy.enabled) {
                list = applyExtract(list);
            }

            // Order
            if (orderBy.enabled) {
                list = applyOrder(list);
            }

            // Limit
            if (limit.enabled && limit.size >= 0) {
                list = applyLimit(list);
            }

            Map<String, Object> outputs = new LinkedHashMap<>();
            outputs.put("result", list);
            outputs.put("first_record", list.isEmpty() ? null : list.get(0));
            outputs.put("last_record", list.isEmpty() ? null : list.get(list.size() - 1));
            return NodeExecutionResult.success(outputs, nextNodeId);
        } catch (Exception e) {
            log.error("ListOperatorNode execute failed: {}", e.getMessage(), e);
            return NodeExecutionResult.failed(e.getMessage());
        }
    }

    private String buildVariableKey(List<String> selector) {
        if (selector == null || selector.size() < 2) {
            return null;
        }
        return selector.get(0) + "." + selector.get(1);
    }

    private List<Object> applyFilter(List<Object> list) {
        // 当前仅实现对 number/string 的简单过滤；file 类型暂不支持高级条件
        if (list.isEmpty()) return list;

        List<Object> current = new ArrayList<>(list);
        boolean isNumber = isNumberItem(current.get(0));
        boolean isString = current.get(0) instanceof String;

        for (FilterCondition cond : filterBy.conditions) {
            if (isNumber) {
                current = filterNumbers(current, cond);
            } else if (isString) {
                current = filterStrings(current, cond);
            } else {
                // 其它类型暂不处理
                log.debug("ListOperatorNode: skip filter for unsupported item type {}", current.get(0).getClass());
            }
        }
        return current;
    }

    private List<Object> filterNumbers(List<Object> src, FilterCondition cond) {
        String op = cond.comparisonOperator;
        double value;
        try {
            value = cond.value instanceof Number
                    ? ((Number) cond.value).doubleValue()
                    : Double.parseDouble(String.valueOf(cond.value));
        } catch (Exception e) {
            log.warn("ListOperatorNode: invalid numeric filter value '{}'", cond.value);
            return src;
        }
        List<Object> out = new ArrayList<>();
        for (Object o : src) {
            if (!isNumberItem(o)) continue;
            double v = ((Number) o).doubleValue();
            boolean keep = switch (op) {
                case "=" -> v == value;
                case "≠" -> v != value;
                case "<" -> v < value;
                case "≤" -> v <= value;
                case ">" -> v > value;
                case "≥" -> v >= value;
                default -> true;
            };
            if (keep) out.add(o);
        }
        return out;
    }

    private List<Object> filterStrings(List<Object> src, FilterCondition cond) {
        String op = cond.comparisonOperator;
        Object val = cond.value;
        List<Object> out = new ArrayList<>();
        for (Object o : src) {
            String s = String.valueOf(o);
            boolean keep;
            switch (op) {
                case "contains" -> keep = val != null && s.contains(String.valueOf(val));
                case "start with" -> keep = val != null && s.startsWith(String.valueOf(val));
                case "end with" -> keep = val != null && s.endsWith(String.valueOf(val));
                case "is" -> keep = Objects.equals(s, String.valueOf(val));
                case "empty" -> keep = s.isEmpty();
                case "not contains" -> keep = val == null || !s.contains(String.valueOf(val));
                case "is not" -> keep = !Objects.equals(s, String.valueOf(val));
                case "not empty" -> keep = !s.isEmpty();
                case "in" -> {
                    if (val instanceof Collection<?> coll) {
                        keep = coll.stream().anyMatch(x -> Objects.equals(s, String.valueOf(x)));
                    } else {
                        keep = Objects.equals(s, String.valueOf(val));
                    }
                }
                case "not in" -> {
                    if (val instanceof Collection<?> coll) {
                        keep = coll.stream().noneMatch(x -> Objects.equals(s, String.valueOf(x)));
                    } else {
                        keep = !Objects.equals(s, String.valueOf(val));
                    }
                }
                default -> keep = true;
            }
            if (keep) out.add(o);
        }
        return out;
    }

    private List<Object> applyExtract(List<Object> list) {
        int idx;
        try {
            idx = Integer.parseInt(extractBy.serial.trim());
        } catch (Exception e) {
            idx = 1;
        }
        if (idx < 1) idx = 1;
        idx = idx - 1; // 1-based -> 0-based

        if (idx >= 0 && idx < list.size()) {
            return new ArrayList<>(List.of(list.get(idx)));
        }
        // 超出范围时返回空列表
        return new ArrayList<>();
    }

    private List<Object> applyOrder(List<Object> list) {
        if (list.isEmpty()) return list;
        boolean desc = "desc".equalsIgnoreCase(orderBy.value);
        Object first = list.get(0);
        List<Object> out = new ArrayList<>(list);

        if (isNumberItem(first)) {
            out.sort(Comparator.comparingDouble(o -> ((Number) o).doubleValue()));
            if (desc) Collections.reverse(out);
        } else if (first instanceof String) {
            out.sort(Comparator.comparing(Object::toString));
            if (desc) Collections.reverse(out);
        } else {
            // file 或其它复杂对象暂不支持 key 排序，保持原顺序
            log.debug("ListOperatorNode: skip order for unsupported item type {}", first.getClass());
        }
        return out;
    }

    private List<Object> applyLimit(List<Object> list) {
        if (limit.size < 0 || list.isEmpty()) return list;
        int size = Math.min(limit.size, list.size());
        return new ArrayList<>(list.subList(0, size));
    }

    private boolean isNumberItem(Object o) {
        return o instanceof Byte || o instanceof Short || o instanceof Integer
                || o instanceof Long || o instanceof Float || o instanceof Double;
    }

    private String toJsonSafe(Object obj) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    @Override
    public void validate() throws Exception {
        if (variableSelector == null || variableSelector.size() < 2) {
            throw new IllegalArgumentException("List-operator node must have variable selector [nodeId, outputName]");
        }
        if (nextNodeId == null || nextNodeId.isEmpty()) {
            throw new IllegalArgumentException("List-operator node must have next node id");
        }
    }
}

