package com.dify.core.workflow.nodes.code;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;
import com.dify.model.WorkflowRun;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 代码执行节点
 */
public class CodeNode extends Node {
    private static final Logger log = LoggerFactory.getLogger(CodeNode.class);
    private static final ObjectMapper OM = new ObjectMapper();

    private final String codeLanguage;
    private final String code;
    private final List<CodeVariable> variables;
    private final Map<String, OutputConfig> outputs;
    private final String nextNodeId;
    
    private CodeExecutorConfig executorConfig;

    public CodeNode(String nodeId, String title, String desc, String codeLanguage, String code,
                    List<CodeVariable> variables, Map<String, OutputConfig> outputs, String nextNodeId) {
        super(nodeId, "code", title, desc);
        this.codeLanguage = codeLanguage;
        this.code = code;
        this.variables = variables;
        this.outputs = outputs;
        this.nextNodeId = nextNodeId;
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        log.info("执行代码节点: {}, 语言: {}", getNodeId(), codeLanguage);

        // 1. 获取输入变量
        Map<String, Object> inputs = new LinkedHashMap<>();
        for (CodeVariable var : variables) {
            String variableKey = String.join(".", var.getValueSelector());
            Object value = context.getVariable(variableKey);
            inputs.put(var.getVariable(), value);
            log.debug("代码输入变量: {} = {}", var.getVariable(), value);
        }

        // 2. 执行代码
        Map<String, Object> result;
        try {
            result = executeCode(inputs);
            log.info("代码执行成功，输出: {}", result.keySet());
        } catch (Exception e) {
            log.error("代码执行失败: {}", e.getMessage());
            return new NodeExecutionResult("failed", Collections.emptyMap(), "代码执行失败: " + e.getMessage(), null);
        }

        // 3. 保存输出到上下文
        for (String key : result.keySet()) {
            String variableKey = getNodeId() + "." + key;
            context.setVariable(variableKey, result.get(key));
        }

        return new NodeExecutionResult("succeeded", result, null, nextNodeId);
    }

    /**
     * 执行代码
     */
    private Map<String, Object> executeCode(Map<String, Object> inputs) throws Exception {
        if (executorConfig == null || !executorConfig.isConfigured()) {
            throw new IllegalStateException("代码执行服务未配置");
        }

        // 转换代码语言格式
        String runningLanguage = convertLanguage(codeLanguage);
        
        // 包装代码为可执行模板
        String wrappedCode = wrapCode(code, inputs);
        
        // 构造请求
        String url = executorConfig.getEndpoint() + "/v1/sandbox/run";
        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("language", runningLanguage);
        requestBody.put("code", wrappedCode);
        requestBody.put("preload", "");
        requestBody.put("enable_network", true);

        String requestJson = OM.writeValueAsString(requestBody);
        log.debug("代码执行请求: {}", requestJson);

        // 发送 HTTP 请求
        HttpClient httpClient = HttpClient.newHttpClient();
        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/json")
                .header("X-Api-Key", executorConfig.getApiKey())
                .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8));

        HttpResponse<String> response = httpClient.send(
                requestBuilder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
        );

        if (response.statusCode() != 200) {
            throw new RuntimeException("代码执行服务返回错误: " + response.statusCode() + " - " + response.body());
        }

        // 解析响应
        Map<String, Object> responseMap = OM.readValue(response.body(), Map.class);
        int code = (int) responseMap.getOrDefault("code", -1);
        if (code != 0) {
            String message = (String) responseMap.getOrDefault("message", "Unknown error");
            throw new RuntimeException("代码执行失败: " + message);
        }

        Map<String, Object> data = (Map<String, Object>) responseMap.get("data");
        String error = (String) data.get("error");
        if (error != null && !error.isEmpty()) {
            throw new RuntimeException("代码执行错误: " + error);
        }

        String stdout = (String) data.get("stdout");
        if (stdout == null || stdout.isEmpty()) {
            return Collections.emptyMap();
        }

        // 解析输出（假设输出为 JSON）
        return OM.readValue(stdout, Map.class);
    }

    /**
     * 包装代码为可执行模板
     */
    private String wrapCode(String code, Map<String, Object> inputs) throws Exception {
        if ("python3".equalsIgnoreCase(codeLanguage)) {
            // Python3 模板
            StringBuilder sb = new StringBuilder();
            sb.append("import json\n");
            sb.append("import sys\n\n");
            
            // 注入输入变量
            for (Map.Entry<String, Object> entry : inputs.entrySet()) {
                String varName = entry.getKey();
                Object varValue = entry.getValue();
                String jsonValue = OM.writeValueAsString(varValue);
                sb.append(varName).append(" = json.loads('''").append(jsonValue).append("''')\n");
            }
            
            sb.append("\n");
            sb.append(code);
            sb.append("\n\n");
            
            // 调用 main 函数并输出结果
            sb.append("if __name__ == '__main__':\n");
            sb.append("    result = main(");
            sb.append(String.join(", ", inputs.keySet()));
            sb.append(")\n");
            sb.append("    print(json.dumps(result, ensure_ascii=False))\n");
            
            return sb.toString();
        } else if ("javascript".equalsIgnoreCase(codeLanguage)) {
            // JavaScript/Node.js 模板
            StringBuilder sb = new StringBuilder();
            
            // 注入输入变量
            for (Map.Entry<String, Object> entry : inputs.entrySet()) {
                String varName = entry.getKey();
                Object varValue = entry.getValue();
                String jsonValue = OM.writeValueAsString(varValue);
                sb.append("const ").append(varName).append(" = ").append(jsonValue).append(";\n");
            }
            
            sb.append("\n");
            sb.append(code);
            sb.append("\n\n");
            
            // 调用 main 函数并输出结果
            sb.append("const result = main(");
            sb.append(String.join(", ", inputs.keySet()));
            sb.append(");\n");
            sb.append("console.log(JSON.stringify(result));\n");
            
            return sb.toString();
        } else {
            throw new IllegalArgumentException("不支持的代码语言: " + codeLanguage);
        }
    }

    /**
     * 转换代码语言格式
     */
    private String convertLanguage(String language) {
        if ("python3".equalsIgnoreCase(language)) {
            return "python3";
        } else if ("javascript".equalsIgnoreCase(language)) {
            return "nodejs";
        }
        return language;
    }

    public void setCodeExecutorConfig(CodeExecutorConfig config) {
        this.executorConfig = config;
    }

    @Override
    public void validate() throws IllegalArgumentException {
        if (code == null || code.isEmpty()) {
            throw new IllegalArgumentException("代码不能为空");
        }
        if (codeLanguage == null || codeLanguage.isEmpty()) {
            throw new IllegalArgumentException("代码语言不能为空");
        }
    }

    /**
     * 代码变量
     */
    public static class CodeVariable {
        private final String variable;
        private final List<String> valueSelector;

        public CodeVariable(String variable, List<String> valueSelector) {
            this.variable = variable;
            this.valueSelector = valueSelector;
        }

        public String getVariable() {
            return variable;
        }

        public List<String> getValueSelector() {
            return valueSelector;
        }
    }

    /**
     * 输出配置
     */
    public static class OutputConfig {
        private final String type;
        private final Map<String, OutputConfig> children;

        public OutputConfig(String type, Map<String, OutputConfig> children) {
            this.type = type;
            this.children = children;
        }

        public String getType() {
            return type;
        }

        public Map<String, OutputConfig> getChildren() {
            return children;
        }
    }
}
