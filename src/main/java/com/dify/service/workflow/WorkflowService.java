package com.dify.service.workflow;

import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.answer.AnswerNode;
import com.dify.core.workflow.nodes.code.CodeNode;
import com.dify.core.workflow.nodes.end.EndNode;
import com.dify.core.workflow.nodes.http_request.HttpRequestNode;
import com.dify.core.workflow.nodes.if_else.IfElseNode;
import com.dify.core.workflow.nodes.iteration.IterationNode;
import com.dify.core.workflow.nodes.iteration.IterationStartNode;
import com.dify.core.workflow.nodes.loop.LoopNode;
import com.dify.core.workflow.nodes.loop.LoopStartNode;
import com.dify.core.workflow.nodes.loop.LoopEndNode;
import com.dify.core.workflow.nodes.question_classifier.QuestionClassifierNode;
import com.dify.core.workflow.nodes.rag_service.RagServiceNode;
import com.dify.core.workflow.nodes.template_transform.TemplateTransformNode;
import com.dify.core.workflow.nodes.knowledge_retrieval.KnowledgeRetrievalNode;
import com.dify.core.workflow.nodes.llm.LLMInvoker;
import com.dify.core.workflow.nodes.llm.LLMNode;
import com.dify.core.workflow.nodes.start.StartNode;
import com.dify.core.workflow.nodes.code.CodeExecutorConfig;
import com.dify.repository.ProviderModelRepository;
import com.dify.utils.RsaDecryptUtil;
import com.dify.core.workflow.nodes.tool.ToolNode;
import com.dify.core.workflow.nodes.variable_aggregator.VariableAggregatorNode;
import com.dify.core.workflow.nodes.variable_assigner.VariableAssignerNode;
import com.dify.core.workflow.nodes.document_extractor.DocumentExtractorNode;
import com.dify.core.workflow.nodes.parameter_extractor.ParameterExtractorNode;
import com.dify.core.workflow.nodes.list_operator.ListOperatorNode;
import com.dify.model.Workflow;
import com.dify.service.file.LocalFileStorageService;
import com.dify.repository.workflow.WorkflowRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Workflow Service
 * 负责工作流的查询和解析
 */
@Service
public class WorkflowService {

    private static final Logger logger = LoggerFactory.getLogger(WorkflowService.class);

    private final WorkflowRepository workflowRepository;
    private final ObjectMapper objectMapper;
    private final LLMInvoker llmInvoker;
    private final ProviderModelRepository providerModelRepository;
    private final RsaDecryptUtil rsaDecryptUtil;
    private final CodeExecutorConfig codeExecutorConfig;
    private final LocalFileStorageService localFileStorageService;

    @Autowired
    public WorkflowService(WorkflowRepository workflowRepository,
                           LLMInvoker llmInvoker,
                           ProviderModelRepository providerModelRepository,
                           RsaDecryptUtil rsaDecryptUtil,
                           CodeExecutorConfig codeExecutorConfig,
                           LocalFileStorageService localFileStorageService) {
        this.workflowRepository = workflowRepository;
        this.objectMapper = new ObjectMapper();
        this.llmInvoker = llmInvoker;
        this.providerModelRepository = providerModelRepository;
        this.rsaDecryptUtil = rsaDecryptUtil;
        this.codeExecutorConfig = codeExecutorConfig;
        this.localFileStorageService = localFileStorageService;
    }

    /**
     * Get draft workflow
     * @param tenantId tenant id
     * @param appId app id
     * @return workflow
     */
    public Optional<Workflow> getDraftWorkflow(UUID tenantId, UUID appId) {
        return workflowRepository.findByTenantIdAndAppIdAndVersion(
            tenantId, 
            appId, 
            Workflow.VERSION_DRAFT
        );
    }

    /**
     * Parse workflow graph and build node map
     * @param workflow workflow
     * @return map of node id to node
     * @throws Exception if parsing fails
     */
    public Map<String, Node> parseWorkflowNodes(Workflow workflow) throws Exception {
        String graphJson = workflow.getGraph();
        if (graphJson == null || graphJson.isEmpty()) {
            throw new IllegalArgumentException("Workflow graph is empty");
        }

        JsonNode graphNode = objectMapper.readTree(graphJson);
        JsonNode nodesArray = graphNode.get("nodes");
        JsonNode edgesArray = graphNode.get("edges");
        
        if (nodesArray == null || !nodesArray.isArray()) {
            throw new IllegalArgumentException("Nodes not found in workflow graph");
        }

        // Build edge mapping (source node id -> target node id)
        // For if-else nodes, also map sourceHandle (true/false) to target
        Map<String, String> edgeMapping = new HashMap<>();
        Map<String, Map<String, String>> branchEdgeMapping = new HashMap<>(); // nodeId -> {handle -> targetNodeId}
        
        if (edgesArray != null && edgesArray.isArray()) {
            for (JsonNode edgeJson : edgesArray) {
                String source = edgeJson.has("source") ? edgeJson.get("source").asText() : null;
                String target = edgeJson.has("target") ? edgeJson.get("target").asText() : null;
                String sourceHandle = edgeJson.has("sourceHandle") ? edgeJson.get("sourceHandle").asText() : null;
                
                if (source != null && target != null) {
                    // Only treat as branch when sourceHandle is a branch value (true/false or class id), not default "source"
                    if (sourceHandle != null && !"source".equals(sourceHandle)) {
                        branchEdgeMapping.computeIfAbsent(source, k -> new HashMap<>()).put(sourceHandle, target);
                    } else {
                        edgeMapping.put(source, target);
                    }
                }
            }
        }

        Map<String, Node> nodeMap = new HashMap<>();

        for (JsonNode nodeJson : nodesArray) {
            // Skip inner nodes of a loop (they have parentId); they are built inside createLoopNode
            if (nodeJson.has("parentId") && !nodeJson.get("parentId").asText().isEmpty()) {
                continue;
            }
            String nodeId = nodeJson.get("id").asText();
            JsonNode dataNode = nodeJson.get("data");
            String type = dataNode.get("type").asText();
            String title = dataNode.has("title") ? dataNode.get("title").asText() : "";
            String desc = dataNode.has("desc") ? dataNode.get("desc").asText() : "";

            // Get next node id from edge mapping (only when no branch edges for this node)
            Map<String, String> branches = branchEdgeMapping.get(nodeId);
            String nextNodeId = branches != null && !branches.isEmpty() ? null : edgeMapping.get(nodeId);

            Node node = createNodeByType(nodeId, type, title, desc, nextNodeId, dataNode, branches, graphNode, nodesArray, edgesArray);
            nodeMap.put(nodeId, node);
        }

        return nodeMap;
    }

    /**
     * Get start node id from workflow graph
     * @param workflow workflow
     * @return start node id
     * @throws Exception if parsing fails
     */
    public String getStartNodeId(Workflow workflow) throws Exception {
        String graphJson = workflow.getGraph();
        if (graphJson == null || graphJson.isEmpty()) {
            throw new IllegalArgumentException("Workflow graph is empty");
        }

        JsonNode graphNode = objectMapper.readTree(graphJson);
        JsonNode nodesArray = graphNode.get("nodes");
        
        if (nodesArray == null || !nodesArray.isArray()) {
            throw new IllegalArgumentException("Nodes not found in workflow graph");
        }

        for (JsonNode nodeJson : nodesArray) {
            JsonNode dataNode = nodeJson.get("data");
            String type = dataNode.get("type").asText();
            if ("start".equals(type)) {
                return nodeJson.get("id").asText();
            }
        }

        throw new IllegalArgumentException("Start node not found in workflow graph");
    }

    /**
     * Create node by type
     * @param nodeId node id
     * @param type node type
     * @param title node title
     * @param desc node description
     * @param nextNodeId next node id (from edge mapping)
     * @param dataNode node data JSON
     * @param branches branch mapping (for if-else nodes)
     * @return node instance
     */
    private Node createNodeByType(String nodeId, String type, String title, String desc, String nextNodeId,
                                   JsonNode dataNode, Map<String, String> branches,
                                   JsonNode graphNode, JsonNode nodesArray, JsonNode edgesArray) {
        switch (type) {
            case "start":
                return new StartNode(nodeId, title, desc, nextNodeId);
            
            case "end":
                return createEndNode(nodeId, title, desc, dataNode);
            
            case "if-else":
                return createIfElseNode(nodeId, title, desc, dataNode, branches);
            
            case "llm":
                return createLLMNode(nodeId, title, desc, dataNode, nextNodeId);
            
            case "code":
                return createCodeNode(nodeId, title, desc, dataNode, nextNodeId);
            
            case "http-request":
                return createHttpRequestNode(nodeId, title, desc, dataNode, nextNodeId);
            
            case "question-classifier":
                return createQuestionClassifierNode(nodeId, title, desc, dataNode, branches);

            case "loop":
                return createLoopNode(nodeId, title, desc, dataNode, nextNodeId, graphNode, nodesArray, edgesArray);

            case "iteration":
                return createIterationNode(nodeId, title, desc, dataNode, nextNodeId, graphNode, nodesArray, edgesArray);

            case "rag-service":
                return createRagServiceNode(nodeId, title, desc, dataNode, nextNodeId);

            case "template-transform":
                return createTemplateTransformNode(nodeId, title, desc, dataNode, nextNodeId);
            
            case "variable-aggregator":
                return createVariableAggregatorNode(nodeId, title, desc, dataNode, nextNodeId);

            case "document-extractor":
                return createDocumentExtractorNode(nodeId, title, desc, dataNode, nextNodeId);

            case "parameter-extractor":
                return createParameterExtractorNode(nodeId, title, desc, dataNode, nextNodeId);

            case "list-operator":
                return createListOperatorNode(nodeId, title, desc, dataNode, nextNodeId);

            case "assigner":
            case "variable-assigner":
                return createVariableAssignerNode(nodeId, title, desc, dataNode, nextNodeId);
            
            case "knowledge-retrieval":
            case "tool":
            case "answer":
                throw new UnsupportedOperationException("Node type '" + type + "' is not yet supported. Only 'start', 'end', and 'if-else' nodes are currently implemented.");
            
            default:
                logger.warn("Unknown node type: {}", type);
                throw new IllegalArgumentException("Unknown node type: " + type);
        }
    }
    
    /**
     * Create end node with output mappings from graph
     */
    private Node createEndNode(String nodeId, String title, String desc, JsonNode dataNode) {
        List<com.dify.core.workflow.nodes.end.EndNode.OutputMapping> mappings = new ArrayList<>();
        JsonNode outputsArray = dataNode.has("outputs") ? dataNode.get("outputs") : null;
        if (outputsArray != null && outputsArray.isArray()) {
            for (JsonNode out : outputsArray) {
                String variable = out.has("variable") ? out.get("variable").asText() : "";
                List<String> valueSelector = new ArrayList<>();
                JsonNode selArray = out.has("value_selector") ? out.get("value_selector") : null;
                if (selArray != null && selArray.isArray()) {
                    for (JsonNode s : selArray) {
                        valueSelector.add(s.asText());
                    }
                }
                if (!variable.isEmpty() && !valueSelector.isEmpty()) {
                    mappings.add(new com.dify.core.workflow.nodes.end.EndNode.OutputMapping(variable, valueSelector));
                }
            }
        }
        return new EndNode(nodeId, title, desc, mappings);
    }
    
    /**
     * Create if-else node
     * @param nodeId node id
     * @param title node title
     * @param desc node description
     * @param dataNode node data JSON
     * @param branches branch mapping
     * @return if-else node instance
     */
    private Node createIfElseNode(String nodeId, String title, String desc, JsonNode dataNode, 
                                   Map<String, String> branches) {
        // Get true and false branch targets from edges
        String trueBranchNodeId = branches != null ? branches.get("true") : null;
        String falseBranchNodeId = branches != null ? branches.get("false") : null;
        
        if (trueBranchNodeId == null || falseBranchNodeId == null) {
            throw new IllegalArgumentException("If-else node must have both true and false branches");
        }
        
        // Parse cases configuration
        JsonNode casesArray = dataNode.has("cases") ? dataNode.get("cases") : null;
        List<com.dify.core.workflow.nodes.if_else.IfElseNode.Case> cases = parseCases(casesArray);
        
        return new com.dify.core.workflow.nodes.if_else.IfElseNode(
            nodeId, title, desc, cases, trueBranchNodeId, falseBranchNodeId
        );
    }
    
    /**
     * Parse cases from JSON array
     * @param casesArray cases JSON array
     * @return list of Case objects
     */
    private List<com.dify.core.workflow.nodes.if_else.IfElseNode.Case> parseCases(JsonNode casesArray) {
        List<com.dify.core.workflow.nodes.if_else.IfElseNode.Case> cases = new ArrayList<>();
        
        if (casesArray == null || !casesArray.isArray()) {
            return cases;
        }
        
        for (JsonNode caseJson : casesArray) {
            String caseId = caseJson.has("case_id") ? caseJson.get("case_id").asText() : "true";
            String logicalOperator = caseJson.has("logical_operator") ? caseJson.get("logical_operator").asText() : "and";
            
            List<com.dify.core.workflow.nodes.if_else.IfElseNode.Condition> conditions = new ArrayList<>();
            JsonNode conditionsArray = caseJson.has("conditions") ? caseJson.get("conditions") : null;
            
            if (conditionsArray != null && conditionsArray.isArray()) {
                for (JsonNode conditionJson : conditionsArray) {
                    // Parse variable selector
                    JsonNode variableSelectorArray = conditionJson.has("variable_selector") ? conditionJson.get("variable_selector") : null;
                    List<String> variableSelector = new ArrayList<>();
                    if (variableSelectorArray != null && variableSelectorArray.isArray()) {
                        for (JsonNode item : variableSelectorArray) {
                            variableSelector.add(item.asText());
                        }
                    }
                    
                    String comparisonOperator = conditionJson.has("comparison_operator") ? conditionJson.get("comparison_operator").asText() : "is";
                    String value = conditionJson.has("value") ? conditionJson.get("value").asText() : "";
                    
                    conditions.add(new com.dify.core.workflow.nodes.if_else.IfElseNode.Condition(
                        variableSelector, comparisonOperator, value
                    ));
                }
            }
            
            cases.add(new com.dify.core.workflow.nodes.if_else.IfElseNode.Case(caseId, logicalOperator, conditions));
        }
        
        return cases;
    }
    
    /**
     * Create LLM node
     * @param nodeId node id
     * @param title node title
     * @param desc node description
     * @param dataNode node data JSON
     * @param nextNodeId next node id from edge
     * @return LLM node instance
     */
    private Node createLLMNode(String nodeId, String title, String desc, JsonNode dataNode, String nextNodeId) {
        if (nextNodeId == null || nextNodeId.isEmpty()) {
            throw new IllegalArgumentException("LLM node must have a next node (single outgoing edge)");
        }
        
        JsonNode modelNode = dataNode.has("model") ? dataNode.get("model") : null;
        if (modelNode == null || !modelNode.has("provider") || !modelNode.has("name")) {
            throw new IllegalArgumentException("LLM node must have model with provider and name");
        }
        
        String provider = modelNode.get("provider").asText();
        String name = modelNode.get("name").asText();
        String mode = modelNode.has("mode") ? modelNode.get("mode").asText() : "chat";
        Map<String, Object> completionParams = new HashMap<>();
        if (modelNode.has("completion_params") && modelNode.get("completion_params").isObject()) {
            JsonNode params = modelNode.get("completion_params");
            params.fields().forEachRemaining(e -> completionParams.put(e.getKey(), jsonNodeToObject(e.getValue())));
        }
        
        List<com.dify.core.workflow.nodes.llm.LLMNode.PromptMessage> promptTemplate = new ArrayList<>();
        JsonNode promptArray = dataNode.has("prompt_template") ? dataNode.get("prompt_template") : null;
        if (promptArray != null && promptArray.isArray()) {
            for (JsonNode msg : promptArray) {
                String role = msg.has("role") ? msg.get("role").asText() : "user";
                String text = msg.has("text") ? msg.get("text").asText() : "";
                promptTemplate.add(new com.dify.core.workflow.nodes.llm.LLMNode.PromptMessage(role, text));
            }
        }
        
        if (promptTemplate.isEmpty()) {
            throw new IllegalArgumentException("LLM node must have at least one prompt_template message");
        }

        LLMNode node = new LLMNode(
            nodeId, title, desc, provider, name, mode, completionParams, promptTemplate, nextNodeId
        );
        node.setLLMInvoker(llmInvoker);
        node.setProviderModelRepository(providerModelRepository);
        node.setRsaDecryptUtil(rsaDecryptUtil);
        return node;
    }

    /**
     * Create code node from graph data
     */
    private Node createCodeNode(String nodeId, String title, String desc, JsonNode dataNode, String nextNodeId) {
        // Parse code language
        String codeLanguage = dataNode.has("code_language") ? dataNode.get("code_language").asText() : "python3";
        
        // Parse code
        String code = dataNode.has("code") ? dataNode.get("code").asText() : "";
        
        // Parse variables
        List<CodeNode.CodeVariable> variables = new ArrayList<>();
        JsonNode variablesArray = dataNode.has("variables") ? dataNode.get("variables") : null;
        if (variablesArray != null && variablesArray.isArray()) {
            for (JsonNode varNode : variablesArray) {
                String variable = varNode.has("variable") ? varNode.get("variable").asText() : "";
                List<String> valueSelector = new ArrayList<>();
                JsonNode selectorArray = varNode.has("value_selector") ? varNode.get("value_selector") : null;
                if (selectorArray != null && selectorArray.isArray()) {
                    for (JsonNode s : selectorArray) {
                        valueSelector.add(s.asText());
                    }
                }
                variables.add(new CodeNode.CodeVariable(variable, valueSelector));
            }
        }
        
        // Parse outputs
        Map<String, CodeNode.OutputConfig> outputs = new HashMap<>();
        JsonNode outputsNode = dataNode.has("outputs") ? dataNode.get("outputs") : null;
        if (outputsNode != null && outputsNode.isObject()) {
            outputsNode.fields().forEachRemaining(entry -> {
                String outputName = entry.getKey();
                JsonNode outputConfigNode = entry.getValue();
                String type = outputConfigNode.has("type") ? outputConfigNode.get("type").asText() : "string";
                outputs.put(outputName, new CodeNode.OutputConfig(type, null));
            });
        }
        
        CodeNode node = new CodeNode(nodeId, title, desc, codeLanguage, code, variables, outputs, nextNodeId);
        node.setCodeExecutorConfig(codeExecutorConfig);
        return node;
    }

    /**
     * Create HTTP request node from graph data
     */
    private Node createHttpRequestNode(String nodeId, String title, String desc, JsonNode dataNode, String nextNodeId) {
        if (nextNodeId == null || nextNodeId.isEmpty()) {
            throw new IllegalArgumentException("HTTP 请求节点必须有下一个节点");
        }

        String method = dataNode.has("method") ? dataNode.get("method").asText("get") : "get";
        String url = dataNode.has("url") ? dataNode.get("url").asText() : null;
        if (url == null || url.isEmpty()) {
            throw new IllegalArgumentException("HTTP 请求节点必须配置 url");
        }

        // authorization
        String authType = "no-auth";
        String authConfigType = null;
        String authApiKey = null;
        String authHeader = null;
        JsonNode authNode = dataNode.has("authorization") ? dataNode.get("authorization") : null;
        if (authNode != null && authNode.isObject()) {
            authType = authNode.has("type") ? authNode.get("type").asText("no-auth") : "no-auth";
            if ("api-key".equals(authType)) {
                JsonNode cfg = authNode.has("config") ? authNode.get("config") : null;
                if (cfg != null && cfg.isObject()) {
                    authConfigType = cfg.has("type") ? cfg.get("type").asText(null) : null;
                    authApiKey = cfg.has("api_key") ? cfg.get("api_key").asText(null) : null;
                    authHeader = cfg.has("header") ? cfg.get("header").asText(null) : null;
                }
            }
        }

        String headers = dataNode.has("headers") ? dataNode.get("headers").asText("") : "";
        String params = dataNode.has("params") ? dataNode.get("params").asText("") : "";

        String bodyType = "none";
        String bodyText = null;
        JsonNode bodyNode = dataNode.has("body") ? dataNode.get("body") : null;
        if (bodyNode != null && bodyNode.isObject()) {
            bodyType = bodyNode.has("type") ? bodyNode.get("type").asText("none") : "none";
            JsonNode dataArray = bodyNode.has("data") ? bodyNode.get("data") : null;
            if (dataArray != null && dataArray.isArray() && dataArray.size() > 0) {
                JsonNode first = dataArray.get(0);
                if (first.has("value")) {
                    bodyText = first.get("value").asText("");
                }
            }
        }

        int connectTimeout = 30;
        int readTimeout = 30;
        int writeTimeout = 30;
        JsonNode timeoutNode = dataNode.has("timeout") ? dataNode.get("timeout") : null;
        if (timeoutNode != null && timeoutNode.isObject()) {
            if (timeoutNode.has("max_connect_timeout")) {
                connectTimeout = timeoutNode.get("max_connect_timeout").asInt(connectTimeout);
            }
            if (timeoutNode.has("max_read_timeout")) {
                readTimeout = timeoutNode.get("max_read_timeout").asInt(readTimeout);
            }
            if (timeoutNode.has("max_write_timeout")) {
                writeTimeout = timeoutNode.get("max_write_timeout").asInt(writeTimeout);
            }
        }

        boolean sslVerify = dataNode.has("ssl_verify") ? dataNode.get("ssl_verify").asBoolean(true) : true;

        boolean retryEnabled = false;
        int maxRetries = 0;
        long retryIntervalMillis = 0L;
        JsonNode retryNode = dataNode.has("retry_config") ? dataNode.get("retry_config") : null;
        if (retryNode != null && retryNode.isObject()) {
            if (retryNode.has("retry_enabled")) {
                retryEnabled = retryNode.get("retry_enabled").asBoolean(false);
            }
            if (retryNode.has("max_retries")) {
                maxRetries = retryNode.get("max_retries").asInt(0);
            }
            if (retryNode.has("retry_interval")) {
                retryIntervalMillis = retryNode.get("retry_interval").asLong(0L);
            }
        }

        return new HttpRequestNode(
                nodeId,
                title,
                desc,
                method,
                url,
                authType,
                authConfigType,
                authApiKey,
                authHeader,
                headers,
                params,
                bodyType,
                bodyText,
                connectTimeout,
                readTimeout,
                writeTimeout,
                sslVerify,
                retryEnabled,
                maxRetries,
                retryIntervalMillis,
                nextNodeId
        );
    }

    /**
     * Create loop node from graph data.
     * Inner nodes (parentId = loop node id) are built from graph; loop runs inner graph up to loop_count, breaking when break_conditions are met.
     */
    private Node createLoopNode(String nodeId, String title, String desc, JsonNode dataNode, String nextNodeId,
                                JsonNode graphNode, JsonNode nodesArray, JsonNode edgesArray) {
        String startNodeId = dataNode.has("start_node_id") ? dataNode.get("start_node_id").asText() : null;
        if (startNodeId == null || startNodeId.isEmpty()) {
            throw new IllegalArgumentException("Loop node must have start_node_id");
        }
        int loopCount = dataNode.has("loop_count") ? dataNode.get("loop_count").asInt(10) : 10;
        String logicalOperator = dataNode.has("logical_operator") ? dataNode.get("logical_operator").asText("and") : "and";

        // Collect inner node ids (nodes with parentId = this loop node)
        List<String> innerNodeIds = new ArrayList<>();
        Map<String, JsonNode> innerNodeConfigs = new HashMap<>();
        if (nodesArray != null && nodesArray.isArray()) {
            for (JsonNode n : nodesArray) {
                if (n.has("parentId") && nodeId.equals(n.get("parentId").asText())) {
                    String id = n.get("id").asText();
                    innerNodeIds.add(id);
                    innerNodeConfigs.put(id, n);
                }
            }
        }
        if (innerNodeIds.isEmpty() || !innerNodeIds.contains(startNodeId)) {
            throw new IllegalArgumentException("Loop node must have inner nodes with parentId=" + nodeId + " including start_node_id=" + startNodeId);
        }

        // Build inner edge mapping (source -> target for edges inside the loop)
        Map<String, String> innerEdgeMapping = new HashMap<>();
        if (edgesArray != null && edgesArray.isArray()) {
            for (JsonNode e : edgesArray) {
                String src = e.has("source") ? e.get("source").asText() : null;
                String tar = e.has("target") ? e.get("target").asText() : null;
                if (src != null && tar != null && innerNodeIds.contains(src) && innerNodeIds.contains(tar)) {
                    innerEdgeMapping.put(src, tar);
                }
            }
        }

        // Parse break_conditions
        List<LoopNode.BreakCondition> breakConditions = new ArrayList<>();
        JsonNode breakArray = dataNode.has("break_conditions") ? dataNode.get("break_conditions") : null;
        if (breakArray != null && breakArray.isArray()) {
            for (JsonNode c : breakArray) {
                List<String> variableSelector = new ArrayList<>();
                JsonNode sel = c.has("variable_selector") ? c.get("variable_selector") : null;
                if (sel != null && sel.isArray()) {
                    for (JsonNode s : sel) {
                        variableSelector.add(s.asText());
                    }
                }
                String comparisonOperator = c.has("comparison_operator") ? c.get("comparison_operator").asText("is") : "is";
                String value = c.has("value") ? c.get("value").asText() : null;
                breakConditions.add(new LoopNode.BreakCondition(variableSelector, comparisonOperator, value));
            }
        }

        // Build inner nodes
        Map<String, Node> innerNodes = new HashMap<>();
        for (String innerId : innerNodeIds) {
            JsonNode innerJson = innerNodeConfigs.get(innerId);
            if (innerJson == null) continue;
            JsonNode innerData = innerJson.get("data");
            String innerType = innerData.get("type").asText();
            String innerTitle = innerData.has("title") ? innerData.get("title").asText() : "";
            String innerDesc = innerData.has("desc") ? innerData.get("desc").asText() : "";
            String innerNext = innerEdgeMapping.get(innerId);

            if ("loop-start".equals(innerType)) {
                innerNodes.put(innerId, new LoopStartNode(innerId, innerTitle, innerDesc, innerNext));
            } else if ("loop-end".equals(innerType)) {
                innerNodes.put(innerId, new LoopEndNode(innerId, innerTitle, innerDesc));
            } else if ("code".equals(innerType)) {
                Node codeNode = createCodeNode(innerId, innerTitle, innerDesc, innerData, innerNext);
                innerNodes.put(innerId, codeNode);
            }
            // other inner node types (e.g. http-request, llm) could be added here if needed
        }

        return new LoopNode(
                nodeId, title, desc,
                startNodeId,
                innerNodes,
                innerEdgeMapping,
                breakConditions,
                loopCount,
                logicalOperator,
                nextNodeId
        );
    }

    /**
     * Create iteration node from graph data.
     * 内部子图（parentId = iteration 节点 id）将作为每次迭代要执行的流程。
     */
    private Node createIterationNode(String nodeId, String title, String desc, JsonNode dataNode, String nextNodeId,
                                     JsonNode graphNode, JsonNode nodesArray, JsonNode edgesArray) {
        // iterator_selector
        List<String> iteratorSelector = new ArrayList<>();
        JsonNode iterSel = dataNode.has("iterator_selector") ? dataNode.get("iterator_selector") : null;
        if (iterSel != null && iterSel.isArray()) {
            for (JsonNode s : iterSel) {
                iteratorSelector.add(s.asText());
            }
        }
        if (iteratorSelector.size() < 2) {
            throw new IllegalArgumentException("Iteration node must have iterator_selector");
        }

        // output_selector
        List<String> outputSelector = new ArrayList<>();
        JsonNode outSel = dataNode.has("output_selector") ? dataNode.get("output_selector") : null;
        if (outSel != null && outSel.isArray()) {
            for (JsonNode s : outSel) {
                outputSelector.add(s.asText());
            }
        }
        if (outputSelector.size() < 2) {
            throw new IllegalArgumentException("Iteration node must have output_selector");
        }

        String startNodeId = dataNode.has("start_node_id") ? dataNode.get("start_node_id").asText() : null;
        if (startNodeId == null || startNodeId.isEmpty()) {
            throw new IllegalArgumentException("Iteration node must have start_node_id");
        }

        boolean isParallel = dataNode.has("is_parallel") && dataNode.get("is_parallel").asBoolean(false);
        int parallelNums = dataNode.has("parallel_nums") ? dataNode.get("parallel_nums").asInt(10) : 10;
        String errorMode = dataNode.has("error_handle_mode")
                ? dataNode.get("error_handle_mode").asText(IterationNode.ERROR_MODE_TERMINATED)
                : IterationNode.ERROR_MODE_TERMINATED;

        // Collect inner nodes (parentId = iteration node id)
        List<String> innerNodeIds = new ArrayList<>();
        Map<String, JsonNode> innerNodeConfigs = new HashMap<>();
        if (nodesArray != null && nodesArray.isArray()) {
            for (JsonNode n : nodesArray) {
                if (n.has("parentId") && nodeId.equals(n.get("parentId").asText())) {
                    String id = n.get("id").asText();
                    innerNodeIds.add(id);
                    innerNodeConfigs.put(id, n);
                }
            }
        }
        if (innerNodeIds.isEmpty() || !innerNodeIds.contains(startNodeId)) {
            throw new IllegalArgumentException("Iteration node must have inner nodes with parentId=" + nodeId + " including start_node_id=" + startNodeId);
        }

        // Build inner edge mapping (source -> target inside iteration)
        Map<String, String> innerEdgeMapping = new HashMap<>();
        if (edgesArray != null && edgesArray.isArray()) {
            for (JsonNode e : edgesArray) {
                String src = e.has("source") ? e.get("source").asText() : null;
                String tar = e.has("target") ? e.get("target").asText() : null;
                if (src != null && tar != null && innerNodeIds.contains(src) && innerNodeIds.contains(tar)) {
                    innerEdgeMapping.put(src, tar);
                }
            }
        }

        // Build inner nodes
        Map<String, Node> innerNodes = new HashMap<>();
        for (String innerId : innerNodeIds) {
            JsonNode innerJson = innerNodeConfigs.get(innerId);
            if (innerJson == null) continue;
            JsonNode innerData = innerJson.get("data");
            String innerType = innerData.get("type").asText();
            String innerTitle = innerData.has("title") ? innerData.get("title").asText() : "";
            String innerDesc = innerData.has("desc") ? innerData.get("desc").asText() : "";
            String innerNext = innerEdgeMapping.get(innerId);

            if ("iteration-start".equals(innerType)) {
                innerNodes.put(innerId, new IterationStartNode(innerId, innerTitle, innerDesc, innerNext));
            } else if ("code".equals(innerType)) {
                Node codeNode = createCodeNode(innerId, innerTitle, innerDesc, innerData, innerNext);
                innerNodes.put(innerId, codeNode);
            } else if ("assigner".equals(innerType) || "variable-assigner".equals(innerType)) {
                Node assignNode = createVariableAssignerNode(innerId, innerTitle, innerDesc, innerData, innerNext);
                innerNodes.put(innerId, assignNode);
            } else {
                throw new IllegalArgumentException("Unsupported inner node type in iteration: " + innerType);
            }
        }

        return new IterationNode(
                nodeId,
                title,
                desc,
                iteratorSelector,
                outputSelector,
                startNodeId,
                innerNodes,
                innerEdgeMapping,
                isParallel,
                parallelNums,
                errorMode,
                nextNodeId
        );
    }

    /**
     * Create question classifier node from graph data.
     * Branches map class_id (e.g. "1", "2") to next node id.
     */
    private Node createQuestionClassifierNode(String nodeId, String title, String desc, JsonNode dataNode,
                                                Map<String, String> branches) {
        if (branches == null || branches.isEmpty()) {
            throw new IllegalArgumentException("问题分类器节点必须至少有一条分类边（sourceHandle 为 class id）");
        }

        List<String> queryVariableSelector = new ArrayList<>();
        JsonNode selectorArray = dataNode.has("query_variable_selector") ? dataNode.get("query_variable_selector") : null;
        if (selectorArray != null && selectorArray.isArray()) {
            for (JsonNode s : selectorArray) {
                queryVariableSelector.add(s.asText());
            }
        }
        if (queryVariableSelector.isEmpty()) {
            throw new IllegalArgumentException("问题分类器节点必须配置 query_variable_selector");
        }

        List<QuestionClassifierNode.ClassItem> classes = new ArrayList<>();
        JsonNode classesArray = dataNode.has("classes") ? dataNode.get("classes") : null;
        if (classesArray != null && classesArray.isArray()) {
            for (JsonNode c : classesArray) {
                String id = c.has("id") ? c.get("id").asText() : "";
                String name = c.has("name") ? c.get("name").asText() : "";
                classes.add(new QuestionClassifierNode.ClassItem(id, name));
            }
        }
        if (classes.isEmpty()) {
            throw new IllegalArgumentException("问题分类器节点必须配置 classes");
        }

        String instruction = dataNode.has("instructions") ? dataNode.get("instructions").asText("") : "";

        JsonNode modelNode = dataNode.has("model") ? dataNode.get("model") : null;
        if (modelNode == null || !modelNode.has("provider") || !modelNode.has("name")) {
            throw new IllegalArgumentException("问题分类器节点必须配置 model (provider, name)");
        }
        String provider = modelNode.get("provider").asText();
        String modelName = modelNode.get("name").asText();
        String mode = modelNode.has("mode") ? modelNode.get("mode").asText() : "chat";
        Map<String, Object> completionParams = new HashMap<>();
        if (modelNode.has("completion_params") && modelNode.get("completion_params").isObject()) {
            JsonNode params = modelNode.get("completion_params");
            params.fields().forEachRemaining(e -> completionParams.put(e.getKey(), jsonNodeToObject(e.getValue())));
        }

        QuestionClassifierNode node = new QuestionClassifierNode(
                nodeId, title, desc,
                queryVariableSelector,
                classes,
                instruction,
                provider, modelName, mode, completionParams,
                branches
        );
        node.setLLMInvoker(llmInvoker);
        node.setProviderModelRepository(providerModelRepository);
        node.setRsaDecryptUtil(rsaDecryptUtil);
        return node;
    }

    /**
     * Create RAG service node from graph data
     */
    private Node createRagServiceNode(String nodeId, String title, String desc, JsonNode dataNode, String nextNodeId) {
        if (nextNodeId == null || nextNodeId.isEmpty()) {
            throw new IllegalArgumentException("RAG 服务节点必须有下一个节点");
        }

        List<String> queryVariableSelector = new ArrayList<>();
        JsonNode selectorArray = dataNode.has("query_variable_selector") ? dataNode.get("query_variable_selector") : null;
        if (selectorArray != null && selectorArray.isArray()) {
            for (JsonNode s : selectorArray) {
                queryVariableSelector.add(s.asText());
            }
        }
        if (queryVariableSelector.isEmpty()) {
            throw new IllegalArgumentException("RAG 服务节点必须配置 query_variable_selector");
        }

        String apiUrl = dataNode.has("api_url") ? dataNode.get("api_url").asText() : null;
        if (apiUrl == null || apiUrl.isEmpty()) {
            throw new IllegalArgumentException("RAG 服务节点必须配置 api_url");
        }
        String token = dataNode.has("token") ? dataNode.get("token").asText("") : "";
        int timeout = dataNode.has("timeout") ? dataNode.get("timeout").asInt(30) : 30;
        int maxRetries = dataNode.has("max_retries") ? dataNode.get("max_retries").asInt(3) : 3;
        int retryDelay = dataNode.has("retry_delay") ? dataNode.get("retry_delay").asInt(1) : 1;

        return new RagServiceNode(
                nodeId,
                title,
                desc,
                queryVariableSelector,
                apiUrl,
                token,
                timeout,
                maxRetries,
                retryDelay,
                nextNodeId
        );
    }

    /**
     * Create template-transform node from graph data.
     */
    private Node createTemplateTransformNode(String nodeId, String title, String desc, JsonNode dataNode, String nextNodeId) {
        // variables
        List<TemplateTransformNode.VariableBinding> vars = new ArrayList<>();
        JsonNode varsArray = dataNode.has("variables") ? dataNode.get("variables") : null;
        if (varsArray != null && varsArray.isArray()) {
            for (JsonNode v : varsArray) {
                String name = v.has("variable") ? v.get("variable").asText() : "";
                List<String> selector = new ArrayList<>();
                JsonNode sel = v.has("value_selector") ? v.get("value_selector") : null;
                if (sel != null && sel.isArray()) {
                    for (JsonNode s : sel) {
                        selector.add(s.asText());
                    }
                }
                if (!name.isEmpty()) {
                    vars.add(new TemplateTransformNode.VariableBinding(name, selector));
                }
            }
        }
        if (vars.isEmpty()) {
            throw new IllegalArgumentException("Template-transform node must have variables");
        }

        String template = dataNode.has("template") ? dataNode.get("template").asText("{{ arg1 }}") : "{{ arg1 }}";

        return new TemplateTransformNode(nodeId, title, desc, vars, template, nextNodeId);
    }

    /**
     * Create variable-aggregator node from graph data.
     * variables: list of selectors [nodeId, outputName]; outputs first available as "output".
     */
    private Node createVariableAggregatorNode(String nodeId, String title, String desc, JsonNode dataNode, String nextNodeId) {
        List<List<String>> variables = new ArrayList<>();
        JsonNode varsArray = dataNode.has("variables") ? dataNode.get("variables") : null;
        if (varsArray != null && varsArray.isArray()) {
            for (JsonNode v : varsArray) {
                List<String> selector = new ArrayList<>();
                if (v.isArray()) {
                    for (JsonNode s : v) {
                        selector.add(s.asText());
                    }
                }
                if (!selector.isEmpty()) {
                    variables.add(selector);
                }
            }
        }
        String outputType = dataNode.has("output_type") ? dataNode.get("output_type").asText("any") : "any";
        return new VariableAggregatorNode(nodeId, title, desc, variables, outputType, nextNodeId);
    }

    /**
     * Create variable-assigner node from graph data (v2).
     * items: [{ variable_selector, input_type, operation, value }]
     */
    private Node createVariableAssignerNode(String nodeId, String title, String desc, JsonNode dataNode, String nextNodeId) {
        List<VariableAssignerNode.OperationItem> items = new ArrayList<>();
        JsonNode itemsArray = dataNode.has("items") ? dataNode.get("items") : null;
        if (itemsArray != null && itemsArray.isArray()) {
            for (JsonNode itemNode : itemsArray) {
                // variable_selector
                List<String> variableSelector = new ArrayList<>();
                JsonNode vs = itemNode.has("variable_selector") ? itemNode.get("variable_selector") : null;
                if (vs != null && vs.isArray()) {
                    for (JsonNode s : vs) {
                        variableSelector.add(s.asText());
                    }
                }

                String inputType = itemNode.has("input_type") ? itemNode.get("input_type").asText("variable") : "variable";
                String operation = itemNode.has("operation") ? itemNode.get("operation").asText("over-write") : "over-write";

                Object valueObj = null;
                JsonNode valueNode = itemNode.has("value") ? itemNode.get("value") : null;
                if ("variable".equalsIgnoreCase(inputType)) {
                    // value is a selector array
                    List<String> valueSelector = new ArrayList<>();
                    if (valueNode != null && valueNode.isArray()) {
                        for (JsonNode s : valueNode) {
                            valueSelector.add(s.asText());
                        }
                    }
                    valueObj = valueSelector;
                } else {
                    // constant: use primitive JSON value
                    if (valueNode != null && !valueNode.isNull()) {
                        valueObj = jsonNodeToObject(valueNode);
                    }
                }

                items.add(new VariableAssignerNode.OperationItem(variableSelector, inputType, operation, valueObj));
            }
        }
        if (items.isEmpty()) {
            throw new IllegalArgumentException("Variable-assigner node must have items");
        }
        return new VariableAssignerNode(nodeId, title, desc, items, nextNodeId);
    }

    /**
     * Create document-extractor node from graph data.
     * variable_selector: [nodeId, variableName], e.g. ["1769671695341", "file"]
     */
    private Node createDocumentExtractorNode(String nodeId, String title, String desc, JsonNode dataNode, String nextNodeId) {
        List<String> variableSelector = new ArrayList<>();
        JsonNode selArray = dataNode.has("variable_selector") ? dataNode.get("variable_selector") : null;
        if (selArray != null && selArray.isArray()) {
            for (JsonNode s : selArray) {
                variableSelector.add(s.asText());
            }
        }
        if (variableSelector.size() < 2) {
            throw new IllegalArgumentException("Document-extractor node must have variable_selector with at least [nodeId, variableName]");
        }
        boolean isArrayFile = dataNode.has("is_array_file") && dataNode.get("is_array_file").asBoolean(false);
        return new DocumentExtractorNode(nodeId, title, desc, variableSelector, isArrayFile, nextNodeId, localFileStorageService);
    }

    /**
     * Create list-operator node from graph data.
     */
    private Node createListOperatorNode(String nodeId, String title, String desc, JsonNode dataNode, String nextNodeId) {
        // variable selector
        List<String> variableSelector = new ArrayList<>();
        JsonNode varSel = dataNode.has("variable") ? dataNode.get("variable") : null;
        if (varSel != null && varSel.isArray()) {
            for (JsonNode s : varSel) {
                variableSelector.add(s.asText());
            }
        }
        if (variableSelector.size() < 2) {
            throw new IllegalArgumentException("List-operator node must have variable selector");
        }

        // filter_by
        ListOperatorNode.FilterBy filterBy = null;
        JsonNode filterNode = dataNode.has("filter_by") ? dataNode.get("filter_by") : null;
        if (filterNode != null && filterNode.isObject()) {
            boolean enabled = filterNode.has("enabled") && filterNode.get("enabled").asBoolean(false);
            List<ListOperatorNode.FilterCondition> conditions = new ArrayList<>();
            JsonNode condArray = filterNode.has("conditions") ? filterNode.get("conditions") : null;
            if (condArray != null && condArray.isArray()) {
                for (JsonNode c : condArray) {
                    String key = c.has("key") ? c.get("key").asText("") : "";
                    String op = c.has("comparison_operator") ? c.get("comparison_operator").asText("") : "";
                    Object value = null;
                    JsonNode v = c.get("value");
                    if (v != null && !v.isNull()) {
                        if (v.isArray()) {
                            List<String> vs = new ArrayList<>();
                            v.forEach(n -> vs.add(n.asText()));
                            value = vs;
                        } else {
                            value = jsonNodeToObject(v);
                        }
                    }
                    conditions.add(new ListOperatorNode.FilterCondition(key, op, value));
                }
            }
            filterBy = new ListOperatorNode.FilterBy(enabled, conditions);
        }

        // order_by
        ListOperatorNode.OrderBy orderBy = null;
        JsonNode orderNode = dataNode.has("order_by") ? dataNode.get("order_by") : null;
        if (orderNode != null && orderNode.isObject()) {
            boolean enabled = orderNode.has("enabled") && orderNode.get("enabled").asBoolean(false);
            String key = orderNode.has("key") ? orderNode.get("key").asText("") : "";
            String value = orderNode.has("value") ? orderNode.get("value").asText("asc") : "asc";
            orderBy = new ListOperatorNode.OrderBy(enabled, key, value);
        }

        // limit
        ListOperatorNode.Limit limit = null;
        JsonNode limitNode = dataNode.has("limit") ? dataNode.get("limit") : null;
        if (limitNode != null && limitNode.isObject()) {
            boolean enabled = limitNode.has("enabled") && limitNode.get("enabled").asBoolean(false);
            int size = limitNode.has("size") ? limitNode.get("size").asInt(-1) : -1;
            limit = new ListOperatorNode.Limit(enabled, size);
        }

        // extract_by
        ListOperatorNode.ExtractBy extractBy = null;
        JsonNode extractNode = dataNode.has("extract_by") ? dataNode.get("extract_by") : null;
        if (extractNode != null && extractNode.isObject()) {
            boolean enabled = extractNode.has("enabled") && extractNode.get("enabled").asBoolean(false);
            String serial = extractNode.has("serial") ? extractNode.get("serial").asText("1") : "1";
            extractBy = new ListOperatorNode.ExtractBy(enabled, serial);
        }

        String varType = dataNode.has("var_type") ? dataNode.get("var_type").asText("") : "";
        String itemVarType = dataNode.has("item_var_type") ? dataNode.get("item_var_type").asText("") : "";

        return new ListOperatorNode(
                nodeId,
                title,
                desc,
                variableSelector,
                filterBy,
                orderBy,
                limit,
                extractBy,
                varType,
                itemVarType,
                nextNodeId
        );
    }

    /**
     * Create parameter-extractor node from graph data.
     */
    private Node createParameterExtractorNode(String nodeId, String title, String desc, JsonNode dataNode, String nextNodeId) {
        // query selector
        List<String> querySelector = new ArrayList<>();
        JsonNode queryArray = dataNode.has("query") ? dataNode.get("query") : null;
        if (queryArray != null && queryArray.isArray()) {
            for (JsonNode s : queryArray) {
                querySelector.add(s.asText());
            }
        }
        if (querySelector.size() < 2) {
            throw new IllegalArgumentException("Parameter-extractor node must have query selector");
        }

        // model
        JsonNode modelNode = dataNode.has("model") ? dataNode.get("model") : null;
        if (modelNode == null || !modelNode.has("provider") || !modelNode.has("name")) {
            throw new IllegalArgumentException("Parameter-extractor node must have model with provider and name");
        }
        String provider = modelNode.get("provider").asText();
        String modelName = modelNode.get("name").asText();
        String mode = modelNode.has("mode") ? modelNode.get("mode").asText() : "chat";
        Map<String, Object> completionParams = new HashMap<>();
        if (modelNode.has("completion_params") && modelNode.get("completion_params").isObject()) {
            JsonNode params = modelNode.get("completion_params");
            params.fields().forEachRemaining(e -> completionParams.put(e.getKey(), jsonNodeToObject(e.getValue())));
        }

        // parameters
        List<ParameterExtractorNode.ParameterDefinition> params = new ArrayList<>();
        JsonNode paramsArray = dataNode.has("parameters") ? dataNode.get("parameters") : null;
        if (paramsArray != null && paramsArray.isArray()) {
            for (JsonNode p : paramsArray) {
                String name = p.has("name") ? p.get("name").asText() : null;
                String type = p.has("type") ? p.get("type").asText() : "string";
                String description = p.has("description") ? p.get("description").asText() : "";
                boolean required = p.has("required") && p.get("required").asBoolean(false);
                List<String> options = new ArrayList<>();
                JsonNode optArray = p.has("options") ? p.get("options") : null;
                if (optArray != null && optArray.isArray()) {
                    for (JsonNode o : optArray) {
                        options.add(o.asText());
                    }
                }
                if (name != null && !name.isEmpty()) {
                    params.add(new ParameterExtractorNode.ParameterDefinition(name, type, description, required, options));
                }
            }
        }
        if (params.isEmpty()) {
            throw new IllegalArgumentException("Parameter-extractor node must have parameters");
        }

        ParameterExtractorNode node = new ParameterExtractorNode(
                nodeId,
                title,
                desc,
                querySelector,
                params,
                provider,
                modelName,
                mode,
                completionParams,
                nextNodeId
        );
        node.setLLMInvoker(llmInvoker);
        node.setProviderModelRepository(providerModelRepository);
        node.setRsaDecryptUtil(rsaDecryptUtil);
        return node;
    }

    private static Object jsonNodeToObject(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isInt()) {
            return node.asInt();
        }
        if (node.isLong()) {
            return node.asLong();
        }
        if (node.isDouble() || node.isFloat()) {
            return node.asDouble();
        }
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        return node.asText();
    }
}
