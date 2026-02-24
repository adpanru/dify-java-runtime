package com.dify.model.enums;

/**
 * Workflow run triggered from enum
 * Corresponding to Python implementation: WorkflowRunTriggeredFrom
 */
public enum WorkflowRunTriggeredFrom {
    DEBUGGING("debugging"),
    ADVANCED_CHAT("advanced_chat"),
    WEBHOOK("webhook"),
    API("api");

    private final String value;

    WorkflowRunTriggeredFrom(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static WorkflowRunTriggeredFrom fromValue(String value) {
        for (WorkflowRunTriggeredFrom type : WorkflowRunTriggeredFrom.values()) {
            if (type.getValue().equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown workflow run triggered from value: " + value);
    }
}
