package com.dify.core.workflow.nodes.if_else;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;

import java.util.*;

/**
 * If-Else Node
 * Executes different paths based on conditions
 * Corresponding to Python implementation: IfElseNode
 */
public class IfElseNode extends Node {

    private List<Case> cases;
    private String trueBranchNodeId;
    private String falseBranchNodeId;

    /**
     * Case entity representing a single logical condition group
     */
    public static class Case {
        private String caseId;
        private String logicalOperator; // "and" or "or"
        private List<Condition> conditions;

        public Case(String caseId, String logicalOperator, List<Condition> conditions) {
            this.caseId = caseId;
            this.logicalOperator = logicalOperator;
            this.conditions = conditions;
        }

        public String getCaseId() { return caseId; }
        public String getLogicalOperator() { return logicalOperator; }
        public List<Condition> getConditions() { return conditions; }
        
        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("case_id", caseId);
            map.put("logical_operator", logicalOperator);
            List<Map<String, Object>> conditionsList = new ArrayList<>();
            for (Condition cond : conditions) {
                conditionsList.add(cond.toMap());
            }
            map.put("conditions", conditionsList);
            return map;
        }
    }

    /**
     * Condition entity
     */
    public static class Condition {
        private List<String> variableSelector;
        private String comparisonOperator;
        private String value;

        public Condition(List<String> variableSelector, String comparisonOperator, String value) {
            this.variableSelector = variableSelector;
            this.comparisonOperator = comparisonOperator;
            this.value = value;
        }

        public List<String> getVariableSelector() { return variableSelector; }
        public String getComparisonOperator() { return comparisonOperator; }
        public String getValue() { return value; }
        
        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("variable_selector", variableSelector);
            map.put("comparison_operator", comparisonOperator);
            map.put("value", value);
            map.put("sub_variable_condition", null);
            return map;
        }
    }

    /**
     * Constructor
     * @param nodeId node id
     * @param name node name
     * @param description node description
     * @param cases condition cases
     * @param trueBranchNodeId true branch node id
     * @param falseBranchNodeId false branch node id
     */
    public IfElseNode(String nodeId, String name, String description, List<Case> cases, 
                      String trueBranchNodeId, String falseBranchNodeId) {
        super(nodeId, "if-else", name, description);
        this.cases = cases;
        this.trueBranchNodeId = trueBranchNodeId;
        this.falseBranchNodeId = falseBranchNodeId;
    }

    /**
     * Execute the If-Else node
     * @param context workflow context
     * @param nodeExecution node execution
     * @return node execution result
     * @throws Exception if execution fails
     */
    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        // Build inputs: {"conditions": [...]}
        List<Map<String, Object>> inputConditionsList = new ArrayList<>();
        
        // Build process_data: {"condition_results": [...]}
        List<Map<String, Object>> conditionResults = new ArrayList<>();
        
        boolean finalResult = false;
        String selectedCaseId = null;
        
        try {
            // Process each case
            for (Case caseItem : cases) {
                List<Boolean> groupResults = new ArrayList<>();
                
                // Process each condition in the case
                for (Condition condition : caseItem.getConditions()) {
                    // Get variable value from context
                    Object actualValue = getVariableValue(context, condition.getVariableSelector());
                    String actualValueStr = actualValue != null ? actualValue.toString() : "";
                    String expectedValue = condition.getValue();
                    String operator = condition.getComparisonOperator();
                    
                    // Add to inputs
                    Map<String, Object> inputCondition = new LinkedHashMap<>();
                    inputCondition.put("actual_value", actualValueStr);
                    inputCondition.put("expected_value", expectedValue);
                    inputCondition.put("comparison_operator", operator);
                    inputConditionsList.add(inputCondition);
                    
                    // Evaluate condition
                    boolean result = evaluateCondition(actualValueStr, operator, expectedValue);
                    groupResults.add(result);
                }
                
                // Apply logical operator (and/or) to group results
                boolean groupFinalResult = applyLogicalOperator(groupResults, caseItem.getLogicalOperator());
                
                // Add to process_data
                Map<String, Object> conditionResult = new LinkedHashMap<>();
                conditionResult.put("group", caseItem.toMap());
                conditionResult.put("results", groupResults);
                conditionResult.put("final_result", groupFinalResult);
                conditionResults.add(conditionResult);
                
                // Short-circuit: if a case passes, use it
                if (groupFinalResult) {
                    finalResult = true;
                    selectedCaseId = caseItem.getCaseId();
                    break;
                }
            }
            
            // Determine next node based on result
            String nextNodeId = selectedCaseId != null && selectedCaseId.equals("true") 
                ? trueBranchNodeId 
                : falseBranchNodeId;
            
            // Build outputs
            Map<String, Object> outputs = new LinkedHashMap<>();
            outputs.put("result", finalResult);
            outputs.put("selected_case_id", selectedCaseId);
            
            // Set inputs for node execution record
            Map<String, Object> inputs = new LinkedHashMap<>();
            inputs.put("conditions", inputConditionsList);
            nodeExecution.setInputs(mapToJsonString(inputs));
            
            // Set process_data for node execution record
            Map<String, Object> processData = new LinkedHashMap<>();
            processData.put("condition_results", conditionResults);
            nodeExecution.setProcessData(mapToJsonString(processData));
            
            // Return success result
            return NodeExecutionResult.success(outputs, nextNodeId);
            
        } catch (Exception e) {
            Map<String, Object> inputs = new LinkedHashMap<>();
            inputs.put("conditions", inputConditionsList);
            nodeExecution.setInputs(mapToJsonString(inputs));
            
            Map<String, Object> processData = new LinkedHashMap<>();
            processData.put("condition_results", conditionResults);
            nodeExecution.setProcessData(mapToJsonString(processData));
            
            return NodeExecutionResult.failed(e.getMessage());
        }
    }

    /**
     * Validate node configuration
     * @throws Exception if validation fails
     */
    @Override
    public void validate() throws Exception {
        if (cases == null || cases.isEmpty()) {
            throw new IllegalArgumentException("Cases are required for If-Else node");
        }
        if (trueBranchNodeId == null || trueBranchNodeId.isEmpty()) {
            throw new IllegalArgumentException("True branch node id is required for If-Else node");
        }
        if (falseBranchNodeId == null || falseBranchNodeId.isEmpty()) {
            throw new IllegalArgumentException("False branch node id is required for If-Else node");
        }
    }

    /**
     * Get variable value from context
     * @param context workflow context
     * @param variableSelector variable selector path [nodeId, variableName]
     * @return variable value
     */
    private Object getVariableValue(WorkflowContext context, List<String> variableSelector) {
        if (variableSelector == null || variableSelector.size() < 2) {
            return null;
        }
        
        String nodeId = variableSelector.get(0);
        String variableName = variableSelector.get(1);
        
        // Get node outputs from context
        Map<String, Map<String, Object>> allNodeOutputs = context.getNodeOutputs();
        Map<String, Object> nodeOutputs = allNodeOutputs.get(nodeId);
        if (nodeOutputs == null) {
            return null;
        }
        
        return nodeOutputs.get(variableName);
    }
    
    /**
     * Apply logical operator to a list of boolean results
     * @param results list of condition results
     * @param operator logical operator ("and" or "or")
     * @return combined result
     */
    private boolean applyLogicalOperator(List<Boolean> results, String operator) {
        if (results.isEmpty()) {
            return false;
        }
        
        if ("and".equals(operator)) {
            // All must be true
            for (Boolean result : results) {
                if (!result) {
                    return false;
                }
            }
            return true;
        } else if ("or".equals(operator)) {
            // At least one must be true
            for (Boolean result : results) {
                if (result) {
                    return true;
                }
            }
            return false;
        }
        
        return false;
    }

    /**
     * Evaluate a single condition
     * @param actualValue actual value
     * @param operator comparison operator
     * @param expectedValue expected value
     * @return evaluation result
     */
    private boolean evaluateCondition(String actualValue, String operator, String expectedValue) {
        if (actualValue == null) {
            actualValue = "";
        }
        if (expectedValue == null) {
            expectedValue = "";
        }
        
        switch (operator) {
            case "is":
                return actualValue.equals(expectedValue);
            case "is not":
                return !actualValue.equals(expectedValue);
            case "contains":
                return actualValue.contains(expectedValue);
            case "not contains":
                return !actualValue.contains(expectedValue);
            case "start with":
                return actualValue.startsWith(expectedValue);
            case "end with":
                return actualValue.endsWith(expectedValue);
            case "empty":
                return actualValue.isEmpty();
            case "not empty":
                return !actualValue.isEmpty();
            case "=":
                try {
                    return Double.parseDouble(actualValue) == Double.parseDouble(expectedValue);
                } catch (NumberFormatException e) {
                    return false;
                }
            case "≠":
                try {
                    return Double.parseDouble(actualValue) != Double.parseDouble(expectedValue);
                } catch (NumberFormatException e) {
                    return false;
                }
            case ">":
                try {
                    return Double.parseDouble(actualValue) > Double.parseDouble(expectedValue);
                } catch (NumberFormatException e) {
                    return false;
                }
            case "<":
                try {
                    return Double.parseDouble(actualValue) < Double.parseDouble(expectedValue);
                } catch (NumberFormatException e) {
                    return false;
                }
            case "≥":
                try {
                    return Double.parseDouble(actualValue) >= Double.parseDouble(expectedValue);
                } catch (NumberFormatException e) {
                    return false;
                }
            case "≤":
                try {
                    return Double.parseDouble(actualValue) <= Double.parseDouble(expectedValue);
                } catch (NumberFormatException e) {
                    return false;
                }
            case "null":
                return actualValue == null || actualValue.isEmpty();
            case "not null":
                return actualValue != null && !actualValue.isEmpty();
            default:
                return false;
        }
    }
    
    /**
     * Convert map to JSON string
     * @param map map object
     * @return JSON string
     */
    private String mapToJsonString(Map<String, Object> map) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper objectMapper = new com.fasterxml.jackson.databind.ObjectMapper();
            return objectMapper.writeValueAsString(map);
        } catch (Exception e) {
            return "{}";
        }
    }

    /**
     * Get cases
     * @return cases
     */
    public List<Case> getCases() {
        return cases;
    }

    /**
     * Get true branch node id
     * @return true branch node id
     */
    public String getTrueBranchNodeId() {
        return trueBranchNodeId;
    }

    /**
     * Get false branch node id
     * @return false branch node id
     */
    public String getFalseBranchNodeId() {
        return falseBranchNodeId;
    }
}
