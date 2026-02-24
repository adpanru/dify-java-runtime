package com.dify.core.workflow.nodes.iteration;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;

import java.util.Collections;

/**
 * Iteration Start Node.
 * 对应 Python: core/workflow/nodes/iteration/iteration_start_node.py
 * 仅作为迭代子图的起点，本身不做任何处理。
 */
public class IterationStartNode extends Node {

    private final String nextNodeId;

    public IterationStartNode(String nodeId, String name, String description, String nextNodeId) {
        super(nodeId, "iteration-start", name, description);
        this.nextNodeId = nextNodeId;
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) {
        // 直接跳到子图中的下一个节点
        return NodeExecutionResult.success(Collections.emptyMap(), nextNodeId);
    }

    @Override
    public void validate() {
        // 无特殊校验
    }
}

