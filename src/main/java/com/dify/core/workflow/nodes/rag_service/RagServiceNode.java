package com.dify.core.workflow.nodes.rag_service;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RAG 服务节点：调用外部 RAG API，按 query 检索并返回格式化结果（与 Python rag_service_node 一致）。
 */
public class RagServiceNode extends Node {

    private static final Logger log = LoggerFactory.getLogger(RagServiceNode.class);
    private static final ObjectMapper OM = new ObjectMapper();

    private final List<String> queryVariableSelector;
    private final String apiUrl;
    private final String token;
    private final int timeoutSeconds;
    private final int maxRetries;
    private final int retryDelaySeconds;
    private final String nextNodeId;

    public RagServiceNode(String nodeId, String title, String desc,
                          List<String> queryVariableSelector, String apiUrl, String token,
                          int timeoutSeconds, int maxRetries, int retryDelaySeconds,
                          String nextNodeId) {
        super(nodeId, "rag-service", title, desc);
        this.queryVariableSelector = queryVariableSelector != null ? queryVariableSelector : new ArrayList<>();
        this.apiUrl = apiUrl != null ? apiUrl : "";
        this.token = token != null ? token : "";
        this.timeoutSeconds = timeoutSeconds > 0 ? timeoutSeconds : 30;
        this.maxRetries = Math.max(maxRetries, 0);
        this.retryDelaySeconds = retryDelaySeconds >= 0 ? retryDelaySeconds : 1;
        this.nextNodeId = nextNodeId;
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) {
        log.info("执行 RAG 服务节点: {}, apiUrl={}", getNodeId(), apiUrl);

        Map<String, Object> outputs = new LinkedHashMap<>();

        String query;
        try {
            String variableKey = String.join(".", queryVariableSelector);
            Object raw = context.getVariable(variableKey);
            if (raw == null) {
                raw = context.getValue(variableKey);
            }
            if (raw == null) {
                log.error("RAG 服务节点未找到查询变量: {}", variableKey);
                return new NodeExecutionResult("failed", outputs, "查询变量未找到或为空。", null);
            }
            query = raw.toString().trim();
        } catch (Exception e) {
            log.error("RAG 服务节点获取查询变量失败: {}", e.getMessage());
            return new NodeExecutionResult("failed", outputs, "查询变量不是字符串类型。", null);
        }

        if (query.isEmpty()) {
            log.error("RAG 服务节点查询内容为空");
            return new NodeExecutionResult("failed", outputs, "查询内容不能为空。", null);
        }

        List<Map<String, Object>> result;
        try {
            result = callRagService(query);
            outputs.put("result", result);
            log.info("RAG 服务节点执行成功，返回 {} 条结果", result.size());
            return new NodeExecutionResult("succeeded", outputs, null, nextNodeId);
        } catch (RagServiceException e) {
            log.warn("RAG 服务节点执行失败: {}", e.getMessage());
            return new NodeExecutionResult("failed", outputs, e.getMessage(), null);
        } catch (Exception e) {
            log.error("RAG 服务节点未知错误: {}", e.getMessage(), e);
            return new NodeExecutionResult("failed", outputs, "RAG 服务异常: " + e.getMessage(), null);
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> callRagService(String query) throws Exception {
        String body = OM.writeValueAsString(Map.of("query", query));
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(timeoutSeconds))
                .build();

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(apiUrl))
                .header("Content-Type", "application/json")
                .header("token", token)
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = null;
        Exception lastException = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                break;
            } catch (Exception e) {
                lastException = e;
                log.warn("RAG 服务请求失败，第 {} 次重试: {}", attempt + 1, e.getMessage());
                if (attempt < maxRetries && retryDelaySeconds > 0) {
                    try {
                        Thread.sleep(retryDelaySeconds * 1000L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new RagServiceException("RAG 服务请求被中断", ie);
                    }
                }
            }
        }

        if (response == null) {
            throw lastException != null
                    ? new RagServiceException("RAG 服务连接失败: " + lastException.getMessage(), lastException)
                    : new RagServiceException("RAG 服务调用失败");
        }

        int statusCode = response.statusCode();
        if (statusCode == 401) {
            throw new RagServiceException("RAG 服务认证失败，请检查 token");
        }
        if (statusCode == 403) {
            throw new RagServiceException("RAG 服务访问被拒绝，请检查权限");
        }
        if (statusCode < 200 || statusCode >= 300) {
            throw new RagServiceException("RAG 服务 HTTP 错误: " + statusCode);
        }

        String responseBody = response.body();
        Map<String, Object> parsed = OM.readValue(responseBody, Map.class);
        Object respCodeObj = parsed.get("respCode");
        int respCode = respCodeObj instanceof Number ? ((Number) respCodeObj).intValue() : -1;
        if (respCode != 0) {
            String respMsg = parsed.containsKey("respMsg") ? String.valueOf(parsed.get("respMsg")) : "未知错误";
            throw new RagServiceException("RAG 服务返回错误: " + respMsg);
        }

        Object respDataObj = parsed.get("respData");
        List<Map<String, Object>> respData = new ArrayList<>();
        if (respDataObj instanceof List) {
            for (Object item : (List<?>) respDataObj) {
                if (item instanceof Map) {
                    respData.add((Map<String, Object>) item);
                }
            }
        }

        List<Map<String, Object>> formatted = new ArrayList<>();
        for (int i = 0; i < respData.size(); i++) {
            Map<String, Object> item = respData.get(i);
            String content = item.containsKey("content") ? String.valueOf(item.get("content")) : "";
            int pos = i + 1;
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("_source", "knowledge");
            metadata.put("dataset_id", "rag_service_dataset");
            metadata.put("dataset_name", "RAG服务知识库");
            metadata.put("document_id", "rag_doc_" + pos);
            metadata.put("document_name", "RAG服务文档" + pos);
            metadata.put("data_source_type", "external");
            metadata.put("retriever_from", "workflow");
            metadata.put("score", 1.0);
            metadata.put("position", pos);
            Map<String, Object> docMetadata = new LinkedHashMap<>();
            docMetadata.put("source", "rag_service");
            docMetadata.put("api_url", apiUrl);
            metadata.put("doc_metadata", docMetadata);

            Map<String, Object> formattedItem = new LinkedHashMap<>();
            formattedItem.put("metadata", metadata);
            formattedItem.put("title", "RAG服务文档" + pos);
            formattedItem.put("content", content);
            formatted.add(formattedItem);
        }
        return formatted;
    }

    @Override
    public void validate() {
        if (apiUrl == null || apiUrl.isEmpty()) {
            throw new IllegalArgumentException("RAG 服务节点必须配置 api_url");
        }
        if (queryVariableSelector == null || queryVariableSelector.isEmpty()) {
            throw new IllegalArgumentException("RAG 服务节点必须配置 query_variable_selector");
        }
        if (nextNodeId == null || nextNodeId.isEmpty()) {
            throw new IllegalArgumentException("RAG 服务节点必须有下一个节点");
        }
    }

    public static class RagServiceException extends Exception {
        public RagServiceException(String message) {
            super(message);
        }

        public RagServiceException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
