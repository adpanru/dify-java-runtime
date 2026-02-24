package com.dify.core.workflow.nodes.loop;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;

import java.util.Collections;

/**
 * Loop End Node.
 * Aligns with Python: core/workflow/nodes/loop/loop_end_node.py
 * No-op; signals end of one loop iteration (break conditions evaluated after this).
 */
public class LoopEndNode extends Node {

    public LoopEndNode(String nodeId, String name, String description) {
        super(nodeId, "loop-end", name, description);
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        return NodeExecutionResult.success(Collections.emptyMap(), null);
    }

    @Override
    public void validate() throws Exception {
        // no-op
    }
}
