package com.dify.core.workflow.nodes.loop;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;

import java.util.Collections;

/**
 * Loop Start Node.
 * Aligns with Python: core/workflow/nodes/loop/loop_start_node.py
 * No-op; signals start of one loop iteration.
 */
public class LoopStartNode extends Node {

    private final String nextNodeId;

    public LoopStartNode(String nodeId, String name, String description, String nextNodeId) {
        super(nodeId, "loop-start", name, description);
        this.nextNodeId = nextNodeId;
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        return NodeExecutionResult.success(Collections.emptyMap(), nextNodeId);
    }

    @Override
    public void validate() throws Exception {
        // no-op
    }
}
