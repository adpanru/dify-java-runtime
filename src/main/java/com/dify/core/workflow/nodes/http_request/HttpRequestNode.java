package com.dify.core.workflow.nodes.http_request;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/**
 * HTTP 请求节点
 */
public class HttpRequestNode extends Node {

    private static final Logger log = LoggerFactory.getLogger(HttpRequestNode.class);

    private final String method;
    private final String url;

    // 授权配置：no-auth / api-key (+ basic / bearer / custom)
    private final String authorizationType;
    private final String authorizationKeyType;
    private final String authorizationHeader;
    private final String authorizationApiKey;

    // 原始 headers / params 文本（多行 "key: value"）
    private final String headersText;
    private final String paramsText;

    // body：none / raw-text / json
    private final String bodyType;
    private final String bodyText;

    private final int connectTimeoutSeconds;
    private final int readTimeoutSeconds;
    private final int writeTimeoutSeconds;
    private final boolean sslVerify;

    private final boolean retryEnabled;
    private final int maxRetries;
    private final long retryIntervalMillis;

    private final String nextNodeId;

    public HttpRequestNode(String nodeId,
                           String title,
                           String desc,
                           String method,
                           String url,
                           String authorizationType,
                           String authorizationKeyType,
                           String authorizationApiKey,
                           String authorizationHeader,
                           String headersText,
                           String paramsText,
                           String bodyType,
                           String bodyText,
                           int connectTimeoutSeconds,
                           int readTimeoutSeconds,
                           int writeTimeoutSeconds,
                           boolean sslVerify,
                           boolean retryEnabled,
                           int maxRetries,
                           long retryIntervalMillis,
                           String nextNodeId) {
        super(nodeId, "http-request", title, desc);
        this.method = method != null ? method : "get";
        this.url = url;
        this.authorizationType = authorizationType != null ? authorizationType : "no-auth";
        this.authorizationKeyType = authorizationKeyType;
        this.authorizationApiKey = authorizationApiKey;
        this.authorizationHeader = authorizationHeader;
        this.headersText = headersText != null ? headersText : "";
        this.paramsText = paramsText != null ? paramsText : "";
        this.bodyType = bodyType != null ? bodyType : "none";
        this.bodyText = bodyText;
        this.connectTimeoutSeconds = connectTimeoutSeconds > 0 ? connectTimeoutSeconds : 30;
        this.readTimeoutSeconds = readTimeoutSeconds > 0 ? readTimeoutSeconds : 30;
        this.writeTimeoutSeconds = writeTimeoutSeconds > 0 ? writeTimeoutSeconds : 30;
        this.sslVerify = sslVerify;
        this.retryEnabled = retryEnabled;
        this.maxRetries = Math.max(maxRetries, 0);
        this.retryIntervalMillis = Math.max(retryIntervalMillis, 0L);
        this.nextNodeId = nextNodeId;
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) {
        log.info("执行 HTTP 请求节点: {} {}, url={}", getNodeId(), method, url);

        Map<String, Object> outputs = new LinkedHashMap<>();

        try {
            HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(connectTimeoutSeconds))
                    .build();

            String finalUrl = buildUrlWithParams(url, paramsText);
            Map<String, String> headers = parseHeaders(headersText);
            applyAuthorization(headers);

            HttpRequest.BodyPublisher bodyPublisher = HttpRequest.BodyPublishers.noBody();
            String contentType = null;

            String upperMethod = method.toUpperCase(Locale.ROOT);
            boolean allowBody = !"GET".equals(upperMethod) && !"HEAD".equals(upperMethod);

            if (allowBody) {
                if ("raw-text".equals(bodyType)) {
                    String text = bodyText != null ? bodyText : "";
                    bodyPublisher = HttpRequest.BodyPublishers.ofString(text, StandardCharsets.UTF_8);
                    contentType = "text/plain; charset=utf-8";
                } else if ("json".equals(bodyType)) {
                    String json = bodyText != null ? bodyText.trim() : "";
                    if (!json.isEmpty()) {
                        bodyPublisher = HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8);
                        contentType = "application/json; charset=utf-8";
                    }
                } else if ("none".equals(bodyType) || bodyType.isEmpty()) {
                    bodyPublisher = HttpRequest.BodyPublishers.noBody();
                } else {
                    throw new IllegalArgumentException("暂不支持的 HTTP 请求体类型: " + bodyType);
                }
            }

            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(finalUrl))
                    .timeout(Duration.ofSeconds(readTimeoutSeconds));

            for (Map.Entry<String, String> entry : headers.entrySet()) {
                builder.header(entry.getKey(), entry.getValue());
            }
            if (contentType != null && headers.keySet().stream().noneMatch(k -> "content-type".equalsIgnoreCase(k))) {
                builder.header("Content-Type", contentType);
            }

            builder.method(upperMethod, bodyPublisher);

            HttpResponse<String> response = sendWithRetry(client, builder.build());

            int statusCode = response.statusCode();
            String responseBody = response.body() != null ? response.body() : "";

            Map<String, String> responseHeaders = new LinkedHashMap<>();
            response.headers().map().forEach((k, v) -> {
                if (v != null && !v.isEmpty()) {
                    responseHeaders.put(k, v.get(0));
                }
            });

            outputs.put("status_code", statusCode);
            outputs.put("body", responseBody);
            outputs.put("headers", responseHeaders);

            if (statusCode >= 200 && statusCode < 300) {
                log.info("HTTP 请求成功: status={}, length={}", statusCode, responseBody.length());
                return new NodeExecutionResult("succeeded", outputs, null, nextNodeId);
            }

            String error = "HTTP 请求失败, 状态码: " + statusCode;
            log.warn("HTTP 请求失败: status={}, url={}", statusCode, finalUrl);
            return new NodeExecutionResult("failed", outputs, error, null);
        } catch (Exception e) {
            String message = e.getMessage() != null ? e.getMessage() : e.toString();
            log.error("HTTP 请求节点执行异常: {}", message, e);
            return new NodeExecutionResult("failed", outputs.isEmpty() ? null : outputs, "HTTP 请求异常: " + message, null);
        }
    }

    private HttpResponse<String> sendWithRetry(HttpClient client, HttpRequest request) throws IOException, InterruptedException {
        int attempts = retryEnabled ? (maxRetries + 1) : 1;
        IOException lastIoException = null;
        InterruptedException lastInterrupted = null;

        for (int i = 0; i < attempts; i++) {
            try {
                return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            } catch (IOException e) {
                lastIoException = e;
                log.warn("HTTP 请求失败, 第 {} 次重试: {}", i + 1, e.getMessage());
            } catch (InterruptedException e) {
                lastInterrupted = e;
                Thread.currentThread().interrupt();
                break;
            }

            if (retryIntervalMillis > 0 && i < attempts - 1) {
                try {
                    Thread.sleep(retryIntervalMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    lastInterrupted = e;
                    break;
                }
            }
        }

        if (lastInterrupted != null) {
            throw lastInterrupted;
        }
        if (lastIoException != null) {
            throw lastIoException;
        }
        throw new IOException("HTTP 请求失败");
    }

    private Map<String, String> parseHeaders(String text) {
        Map<String, String> result = new LinkedHashMap<>();
        if (text == null || text.isEmpty()) {
            return result;
        }

        String[] lines = text.split("\\r?\\n");
        for (String line : lines) {
            String trim = line.trim();
            if (trim.isEmpty()) {
                continue;
            }
            String[] parts = trim.split(":", 2);
            String key = parts[0].trim();
            String value = parts.length > 1 ? parts[1].trim() : "";
            if (!key.isEmpty()) {
                result.put(key, value);
            }
        }
        return result;
    }

    private String buildUrlWithParams(String baseUrl, String paramsText) {
        if (paramsText == null || paramsText.isEmpty()) {
            return baseUrl;
        }

        List<String> pairs = new ArrayList<>();
        String[] lines = paramsText.split("\\r?\\n");
        for (String line : lines) {
            String trim = line.trim();
            if (trim.isEmpty()) {
                continue;
            }
            String[] parts = trim.split(":", 2);
            String key = parts[0].trim();
            String value = parts.length > 1 ? parts[1].trim() : "";
            if (!key.isEmpty()) {
                String encodedKey = urlEncode(key);
                String encodedValue = urlEncode(value);
                pairs.add(encodedKey + "=" + encodedValue);
            }
        }

        if (pairs.isEmpty()) {
            return baseUrl;
        }

        String queryString = String.join("&", pairs);
        if (baseUrl.contains("?")) {
            return baseUrl + "&" + queryString;
        }
        return baseUrl + "?" + queryString;
    }

    private void applyAuthorization(Map<String, String> headers) {
        if (!"api-key".equals(authorizationType)) {
            return;
        }
        if (authorizationApiKey == null || authorizationApiKey.isEmpty()) {
            return;
        }

        String headerName = authorizationHeader == null || authorizationHeader.isEmpty()
                ? "Authorization"
                : authorizationHeader;

        String lowerType = authorizationKeyType != null
                ? authorizationKeyType.toLowerCase(Locale.ROOT)
                : "bearer";

        switch (lowerType) {
            case "bearer":
                headers.put(headerName, "Bearer " + authorizationApiKey);
                break;
            case "basic":
                String credentials = authorizationApiKey;
                String encoded;
                if (credentials.contains(":")) {
                    encoded = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
                } else {
                    encoded = credentials;
                }
                headers.put(headerName, "Basic " + encoded);
                break;
            case "custom":
            default:
                headers.put(headerName, authorizationApiKey);
                break;
        }
    }

    private String urlEncode(String value) {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return value;
        }
    }

    @Override
    public void validate() {
        if (url == null || url.isEmpty()) {
            throw new IllegalArgumentException("HTTP 请求节点必须配置 url");
        }
        if (method == null || method.isEmpty()) {
            throw new IllegalArgumentException("HTTP 请求节点必须配置 method");
        }
        if (nextNodeId == null || nextNodeId.isEmpty()) {
            throw new IllegalArgumentException("HTTP 请求节点必须有下一个节点");
        }
    }
}