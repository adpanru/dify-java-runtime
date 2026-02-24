package com.dify.model.enums;

/**
 * Workflow node execution triggered from enum
 * Corresponding to Python implementation: WorkflowNodeExecutionTriggeredFrom
 * 注意：数据库中实际值使用连字符 "-" 而不是下划线 "_"
 */
public enum WorkflowNodeExecutionTriggeredFrom {
    WORKFLOW_RUN("workflow-run"),
    DEBUGGING("debugging");

    private final String value;

    WorkflowNodeExecutionTriggeredFrom(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static WorkflowNodeExecutionTriggeredFrom fromValue(String value) {
        for (WorkflowNodeExecutionTriggeredFrom type : WorkflowNodeExecutionTriggeredFrom.values()) {
            if (type.getValue().equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown workflow node execution triggered from value: " + value);
    }
}
