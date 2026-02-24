package com.dify.core.workflow.nodes.llm;

import com.dify.config.PluginDaemonProperties;
import com.dify.core.workflow.nodes.llm.LLMInvoker.LLMInvocationRequest;
import com.dify.core.workflow.nodes.llm.LLMInvoker.LLMInvocationResult;
import com.dify.core.workflow.nodes.llm.LLMNode.PromptMessage;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 通过插件守护进程 HTTP 调用 LLM，与 Python PluginModelClient.invoke_llm 对齐。
 * 流式响应聚合为完整 text / usage / finish_reason。
 */
public class PluginDaemonLLMInvoker implements LLMInvoker {

    private static final Logger log = LoggerFactory.getLogger(PluginDaemonLLMInvoker.class);
    private static final ObjectMapper OM = new ObjectMapper();

    private final PluginDaemonProperties properties;
    private final HttpClient httpClient;

    public PluginDaemonLLMInvoker(PluginDaemonProperties properties) {
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder().build();
    }

    @Override
    public Map<String, Object> getDefaultCredentials() {
        return properties.getDefaultCredentials();
    }

    @Override
    public LLMInvocationResult invoke(LLMInvocationRequest request) {
        if (!properties.isConfigured()) {
            throw new IllegalStateException("插件守护进程未配置: plugin.daemon.url / plugin.daemon.api-key");
        }
        String baseUrl = properties.getUrl().trim().replaceAll("/+$", "");
        String path = "plugin/" + request.getTenantId() + "/dispatch/llm/invoke";
        String url = baseUrl + "/" + path;

        ObjectNode body = OM.createObjectNode();
        body.put("user_id", request.getUserId());
        ObjectNode data = body.putObject("data");
        data.put("provider", request.getProvider());
        data.put("model_type", request.getModelType() != null ? request.getModelType() : "llm");
        data.put("model", request.getModel());
        data.set("credentials", request.getCredentials() != null ? OM.valueToTree(request.getCredentials()) : OM.createObjectNode());
        ArrayNode promptMessages = data.putArray("prompt_messages");
        List<PromptMessage> msgs = request.getPromptMessages();
        if (msgs != null) {
            for (PromptMessage m : msgs) {
                ObjectNode msg = promptMessages.addObject();
                msg.put("role", m.getRole() != null ? m.getRole() : "user");
                msg.put("content", m.getText() != null ? m.getText() : "");
                // 插件要求 prompt_messages 中每条消息的 tool_calls 为列表，不能为 null
                msg.putArray("tool_calls");
            }
        }
        data.set("model_parameters", request.getModelParameters() != null ? OM.valueToTree(request.getModelParameters()) : OM.createObjectNode());
        data.putNull("tools");
        data.set("stop", request.getStop() != null ? OM.valueToTree(request.getStop()) : OM.nullNode());
        data.put("stream", request.isStream());

        String bodyJson;
        try {
            bodyJson = OM.writeValueAsString(body);
            log.info("LLM 请求体: {}", bodyJson);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("序列化 LLM 请求体失败", e);
        }
        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("X-Api-Key", properties.getApiKey())
                .header("X-Plugin-ID", request.getPluginId())
                .header("Content-Type", "application/json")
                .header("Accept-Encoding", "gzip, deflate, br")
                .POST(HttpRequest.BodyPublishers.ofString(bodyJson, StandardCharsets.UTF_8))
                .build();

        StringBuilder fullText = new StringBuilder();
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("prompt_tokens", 0);
        usage.put("completion_tokens", 0);
        usage.put("total_tokens", 0);
        String finishReason = "stop";

        try {
            HttpResponse<java.io.InputStream> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                    String line = r.readLine();
                    throw new RuntimeException("插件守护进程 HTTP " + status + ": " + (line != null ? line : ""));
                }
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.strip();
                    if (line.isEmpty()) continue;
                    if (line.startsWith("data:")) {
                        line = line.substring(5).strip();
                    }
                    if (line.isEmpty()) continue;
                    JsonNode node = OM.readTree(line);
                    int code = node.has("code") ? node.get("code").asInt() : -1;
                    if (code != 0) {
                        String msg = node.has("message") ? node.get("message").asText() : line;
                        throw new RuntimeException("插件守护进程返回错误: code=" + code + ", message=" + msg);
                    }
                    JsonNode dataNode = node.get("data");
                    if (dataNode == null || !dataNode.isObject()) {
                        log.debug("跳过非对象 data 节点");
                        continue;
                    }
                    JsonNode delta = dataNode.get("delta");
                    if (delta == null || !delta.isObject()) {
                        log.debug("跳过无 delta 的数据块");
                        continue;
                    }
                    
                    JsonNode message = delta.get("message");
                    if (message != null && message.has("content")) {
                        JsonNode content = message.get("content");
                        if (content.isTextual()) {
                            String text = content.asText();
                            fullText.append(text);
                            log.debug("追加文本块: {}", text.length() > 50 ? text.substring(0, 50) + "..." : text);
                        } else if (content.isArray()) {
                            for (JsonNode c : content) {
                                if (c.isObject() && c.has("text")) {
                                    String text = c.get("text").asText();
                                    fullText.append(text);
                                    log.debug("追加数组文本: {}", text.length() > 50 ? text.substring(0, 50) + "..." : text);
                                }
                            }
                        } else if (content.isNull() || content.asText().isEmpty()) {
                            log.debug("content 为空，跳过");
                        }
                    }
                    
                    if (delta.has("usage") && delta.get("usage") != null && !delta.get("usage").isNull()) {
                        JsonNode u = delta.get("usage");
                        if (u.has("prompt_tokens")) usage.put("prompt_tokens", u.get("prompt_tokens").asInt());
                        if (u.has("completion_tokens")) usage.put("completion_tokens", u.get("completion_tokens").asInt());
                        if (u.has("total_tokens")) usage.put("total_tokens", u.get("total_tokens").asInt());
                        log.debug("更新 usage: {}", usage);
                    }
                    
                    if (delta.has("finish_reason") && delta.get("finish_reason") != null && !delta.get("finish_reason").isNull()) {
                        finishReason = delta.get("finish_reason").asText();
                        log.debug("finish_reason: {}", finishReason);
                    }
                }
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            log.error("调用插件守护进程 LLM 失败: {}", e.getMessage(), e);
            throw new RuntimeException("调用插件守护进程失败: " + e.getMessage(), e);
        }

        String resultText = fullText.toString();
        log.info("LLM 调用完成: text长度={}, usage={}, finish_reason={}", 
                resultText.length(), usage, finishReason);
        return new LLMInvocationResult(resultText, usage, finishReason);
    }
}
