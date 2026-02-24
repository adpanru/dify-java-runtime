package com.dify.core.workflow.nodes.base;

import com.dify.core.workflow.WorkflowContext;
import com.dify.model.WorkflowNodeExecution;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Node base class
 * All workflow nodes must extend this class
 */
@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.EXISTING_PROPERTY,
    property = "type",
    visible = true
)
@JsonSubTypes({
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.start.StartNode.class, name = "start"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.end.EndNode.class, name = "end"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.llm.LLMNode.class, name = "llm"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.code.CodeNode.class, name = "code"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.template_transform.TemplateTransformNode.class, name = "template-transform"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.iteration.IterationNode.class, name = "iteration"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.answer.AnswerNode.class, name = "answer"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.http_request.HttpRequestNode.class, name = "http-request"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.rag_service.RagServiceNode.class, name = "rag-service"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.if_else.IfElseNode.class, name = "if-else"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.question_classifier.QuestionClassifierNode.class, name = "question-classifier"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.loop.LoopNode.class, name = "loop"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.knowledge_retrieval.KnowledgeRetrievalNode.class, name = "knowledge-retrieval"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.tool.ToolNode.class, name = "tool"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.variable_aggregator.VariableAggregatorNode.class, name = "variable-aggregator"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.variable_assigner.VariableAssignerNode.class, name = "variable-assigner"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.document_extractor.DocumentExtractorNode.class, name = "document-extractor"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.parameter_extractor.ParameterExtractorNode.class, name = "parameter-extractor"),
    @JsonSubTypes.Type(value = com.dify.core.workflow.nodes.list_operator.ListOperatorNode.class, name = "list-operator")
})
public abstract class Node {

    protected String nodeId;
    protected String nodeType;
    protected String name;
    protected String description;

    /**
     * Constructor
     * @param nodeId node id
     * @param nodeType node type
     * @param name node name
     * @param description node description
     */
    public Node(String nodeId, String nodeType, String name, String description) {
        this.nodeId = nodeId;
        this.nodeType = nodeType;
        this.name = name;
        this.description = description;
    }

    /**
     * Execute the node
     * @param context workflow context
     * @param nodeExecution node execution
     * @return node execution result
     * @throws Exception if execution fails
     */
    public abstract NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception;

    /**
     * Get node id
     * @return node id
     */
    public String getNodeId() {
        return nodeId;
    }

    /**
     * Get node type
     * @return node type
     */
    public String getNodeType() {
        return nodeType;
    }

    /**
     * Get node name
     * @return node name
     */
    public String getName() {
        return name;
    }

    /**
     * Get node description
     * @return node description
     */
    public String getDescription() {
        return description;
    }

    /**
     * Validate node configuration
     * @throws Exception if validation fails
     */
    public abstract void validate() throws Exception;

    /**
     * Initialize node
     * @throws Exception if initialization fails
     */
    public void initialize() throws Exception {
        // Default implementation - override if needed
    }

    /**
     * Cleanup node resources
     */
    public void cleanup() {
        // Default implementation - override if needed
    }
}
