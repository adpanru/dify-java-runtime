package com.dify.core.workflow.nodes.parameter_extractor;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.core.workflow.nodes.llm.LLMInvoker;
import com.dify.core.workflow.nodes.llm.LLMNode;
import com.dify.core.workflow.nodes.llm.ModelProviderID;
import com.dify.model.ProviderModel;
import com.dify.model.WorkflowNodeExecution;
import com.dify.model.WorkflowRun;
import com.dify.repository.ProviderModelRepository;
import com.dify.utils.RsaDecryptUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parameter Extractor Node.
 *
 * 简化实现版本，对齐 Python ParameterExtractorNode 的核心行为：
 * - 从 query 选择器取文本；
 * - 根据 parameters 生成 JSON Schema，构造提示词；
 * - 调用 LLM（通过 PluginDaemonLLMInvoker）让模型返回 JSON；
 * - 解析 JSON，将各参数作为输出字段返回。
 *
 * 当前实现仅支持 reasoning_mode = "prompt"，不支持 vision / memory。
 */
public class ParameterExtractorNode extends Node {

    private static final Logger log = LoggerFactory.getLogger(ParameterExtractorNode.class);
    private static final ObjectMapper OM = new ObjectMapper();

    /** 提取 ```json ... ``` 中的 JSON 部分 */
    private static final Pattern JSON_BLOCK = Pattern.compile("(?s)```(?:json)?\\s*([\\s\\S]*?)```");

    /** system 提示，指导模型只输出 JSON */
    private static final String SYSTEM_PROMPT = """
        You are a helpful assistant that extracts structured parameters from natural language.
        You MUST output only a valid JSON object that matches the given JSON schema.
        Do not output any extra text, markdown code fences or explanations.
        """;

    /** user 提示模板：包含 schema 与待抽取文本 */
    private static final String USER_TEMPLATE = """
        ### Structure
        Here is the JSON schema of the parameters you MUST output.
        <structure>
        %s
        </structure>

        ### Text to extract parameters from
        <text>
        %s
        </text>

        Please output ONLY one JSON object that conforms to the schema above.
        """;

    public static final class ParameterDefinition {
        private final String name;
        private final String type;
        private final String description;
        private final boolean required;
        private final List<String> options;

        public ParameterDefinition(String name, String type, String description, boolean required, List<String> options) {
            this.name = name;
            this.type = type;
            this.description = description != null ? description : "";
            this.required = required;
            this.options = options != null ? options : List.of();
        }

        public String getName() { return name; }
        public String getType() { return type; }
        public String getDescription() { return description; }
        public boolean isRequired() { return required; }
        public List<String> getOptions() { return options; }

        public boolean isArrayType() {
            return type != null && type.startsWith("array[") && type.endsWith("]");
        }
    }

    private final List<String> querySelector;
    private final List<ParameterDefinition> parameters;
    private final String provider;
    private final String modelName;
    private final String mode;
    private final Map<String, Object> completionParams;
    private final String nextNodeId;

    private LLMInvoker invoker;
    private ProviderModelRepository providerModelRepository;
    private RsaDecryptUtil rsaDecryptUtil;

    public ParameterExtractorNode(String nodeId,
                                  String name,
                                  String description,
                                  List<String> querySelector,
                                  List<ParameterDefinition> parameters,
                                  String provider,
                                  String modelName,
                                  String mode,
                                  Map<String, Object> completionParams,
                                  String nextNodeId) {
        super(nodeId, "parameter-extractor", name, description);
        this.querySelector = querySelector != null ? querySelector : List.of();
        this.parameters = parameters != null ? parameters : List.of();
        this.provider = provider;
        this.modelName = modelName;
        this.mode = mode != null ? mode : "chat";
        this.completionParams = completionParams != null ? completionParams : new LinkedHashMap<>();
        this.nextNodeId = nextNodeId;
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        Object queryObj = getValueBySelector(context, querySelector);
        String query = queryObj != null ? queryObj.toString() : "";

        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("query", query);

        // 为了与 Python 的 process_data 大致对齐，记录 prompts / model 信息
        Map<String, Object> processData = new LinkedHashMap<>();

        try {
            nodeExecution.setInputs(OM.writeValueAsString(inputs));

            Map<String, Object> schema = buildParameterJsonSchema();
            String schemaJson = OM.writeValueAsString(schema);

            List<LLMNode.PromptMessage> promptMessages = new ArrayList<>();
            promptMessages.add(new LLMNode.PromptMessage("system", SYSTEM_PROMPT));
            String userText = String.format(USER_TEMPLATE, schemaJson, query);
            promptMessages.add(new LLMNode.PromptMessage("user", userText));

            List<Map<String, Object>> promptsForSave = new ArrayList<>();
            for (LLMNode.PromptMessage m : promptMessages) {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("role", m.getRole());
                p.put("text", m.getText());
                promptsForSave.add(p);
            }
            processData.put("model_mode", mode);
            processData.put("prompts", promptsForSave);
            processData.put("model_provider", provider);
            processData.put("model_name", modelName);
            nodeExecution.setProcessData(OM.writeValueAsString(processData));

            WorkflowRun run = context.getWorkflowRun();
            LLMInvoker.LLMInvocationResult result;
            if (invoker != null) {
                Map<String, Object> credentials = loadCredentials(run);
                String modelType = loadModelType(run);
                ModelProviderID providerId = new ModelProviderID(provider);
                LLMInvoker.LLMInvocationRequest req = new LLMInvoker.LLMInvocationRequest();
                req.setTenantId(run != null && run.getTenantId() != null ? run.getTenantId().toString() : "");
                req.setUserId(run != null && run.getCreatedBy() != null ? run.getCreatedBy().toString() : "");
                req.setPluginId(providerId.getPluginId());
                req.setProvider(providerId.getProviderName());
                req.setModel(modelName);
                req.setModelType(modelType != null ? modelType : "llm");
                String configMode = credentials.containsKey("mode") ? credentials.get("mode").toString() : null;
                req.setMode(configMode != null ? configMode : mode);
                req.setCredentials(credentials);
                req.setPromptMessages(promptMessages);
                req.setModelParameters(completionParams);
                req.setStop(null);
                req.setStream(true);
                result = invoker.invoke(req);
            } else {
                result = invokeStub(promptMessages);
            }

            String text = result != null ? result.getText() : "";
            Map<String, Object> parsed = parseResultJson(text);

            boolean success = parsed != null;
            String errorReason = null;
            if (parsed == null) {
                parsed = new LinkedHashMap<>();
                errorReason = "Failed to parse JSON result from LLM.";
            }

            Map<String, Object> finalResult = transformResult(parsed);

            Map<String, Object> outputs = new LinkedHashMap<>(finalResult);
            outputs.put("__is_success", success ? 1 : 0);
            outputs.put("__reason", errorReason);

            return NodeExecutionResult.success(outputs, nextNodeId);
        } catch (Exception e) {
            log.error("ParameterExtractorNode failed: {}", e.getMessage(), e);
            Map<String, Object> outputs = new LinkedHashMap<>();
            // 失败时也输出默认参数值，方便后续节点使用
            Map<String, Object> defaults = transformResult(Collections.emptyMap());
            outputs.putAll(defaults);
            outputs.put("__is_success", 0);
            outputs.put("__reason", e.getMessage());
            return NodeExecutionResult.success(outputs, nextNodeId);
        }
    }

    private Map<String, Object> buildParameterJsonSchema() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("type", "object");
        Map<String, Object> props = new LinkedHashMap<>();
        List<String> requiredList = new ArrayList<>();

        for (ParameterDefinition p : parameters) {
            Map<String, Object> schema = new LinkedHashMap<>();
            schema.put("description", p.getDescription());

            String t = p.getType();
            if ("string".equals(t) || "select".equals(t)) {
                schema.put("type", "string");
            } else if (t != null && t.startsWith("array[")) {
                schema.put("type", "array");
                String nested = t.substring(6, t.length() - 1);
                Map<String, Object> items = new LinkedHashMap<>();
                items.put("type", nested);
                schema.put("items", items);
            } else if (t != null) {
                schema.put("type", t);
            } else {
                schema.put("type", "string");
            }

            if ("select".equals(t) && !p.getOptions().isEmpty()) {
                schema.put("enum", new ArrayList<>(p.getOptions()));
            }

            props.put(p.getName(), schema);
            if (p.isRequired()) {
                requiredList.add(p.getName());
            }
        }

        root.put("properties", props);
        root.put("required", requiredList);
        return root;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseResultJson(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String candidate = text.trim();
        Matcher m = JSON_BLOCK.matcher(candidate);
        if (m.find()) {
            candidate = m.group(1).trim();
        } else {
            // 如果没有代码块，尝试从第一个 { 或 [ 开始截取
            int idx = Math.max(candidate.indexOf('{'), candidate.indexOf('['));
            if (idx >= 0) {
                candidate = candidate.substring(idx);
            }
        }
        try {
            return OM.readValue(candidate, Map.class);
        } catch (Exception e) {
            try {
                return OM.readValue(text.trim(), Map.class);
            } catch (Exception e2) {
                log.warn("ParameterExtractorNode: failed to parse JSON: {}", text);
                return null;
            }
        }
    }

    private Map<String, Object> transformResult(Map<String, Object> raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (ParameterDefinition p : parameters) {
            String name = p.getName();
            Object v = raw != null ? raw.get(name) : null;
            String type = p.getType();

            if (v == null) {
                // 默认值
                if ("number".equals(type)) {
                    out.put(name, 0);
                } else if ("bool".equals(type)) {
                    out.put(name, false);
                } else if (type != null && type.startsWith("array[")) {
                    out.put(name, new ArrayList<>());
                } else {
                    out.put(name, "");
                }
                continue;
            }

            try {
                if ("number".equals(type)) {
                    if (v instanceof Number) {
                        out.put(name, ((Number) v).doubleValue());
                    } else if (v instanceof String s) {
                        out.put(name, parseNumberOrDefault(s, 0.0));
                    } else {
                        out.put(name, 0);
                    }
                } else if ("bool".equals(type)) {
                    if (v instanceof Boolean) {
                        out.put(name, v);
                    } else if (v instanceof String s) {
                        String ls = s.toLowerCase(Locale.ROOT);
                        if ("true".equals(ls) || "false".equals(ls)) {
                            out.put(name, Boolean.parseBoolean(ls));
                        } else {
                            out.put(name, false);
                        }
                    } else if (v instanceof Number n) {
                        out.put(name, n.intValue() != 0);
                    } else {
                        out.put(name, false);
                    }
                } else if ("string".equals(type) || "select".equals(type)) {
                    out.put(name, v.toString());
                } else if (type != null && type.startsWith("array[")) {
                    if (v instanceof List<?>) {
                        out.put(name, v);
                    } else {
                        out.put(name, new ArrayList<>());
                    }
                } else {
                    // 其它类型直接透传为字符串
                    out.put(name, v.toString());
                }
            } catch (Exception ex) {
                log.warn("ParameterExtractorNode: transform value failed for {}: {}", name, ex.getMessage());
                // 回退到默认值
                if ("number".equals(type)) {
                    out.put(name, 0);
                } else if ("bool".equals(type)) {
                    out.put(name, false);
                } else if (type != null && type.startsWith("array[")) {
                    out.put(name, new ArrayList<>());
                } else {
                    out.put(name, "");
                }
            }
        }
        return out;
    }

    private static Double parseNumberOrDefault(String s, Double def) {
        try {
            return Double.parseDouble(s);
        } catch (Exception e) {
            return def;
        }
    }

    private static Object getValueBySelector(WorkflowContext context, List<String> selector) {
        if (selector == null || selector.size() < 2) {
            return null;
        }
        Map<String, Map<String, Object>> nodeOutputs = context.getNodeOutputs();
        if (nodeOutputs == null) {
            return null;
        }
        Map<String, Object> nodeOut = nodeOutputs.get(selector.get(0));
        if (nodeOut == null) {
            return null;
        }
        return nodeOut.get(selector.get(1));
    }

    private Map<String, Object> loadCredentials(WorkflowRun run) {
        if (providerModelRepository == null || run == null || run.getTenantId() == null) {
            return invoker != null ? invoker.getDefaultCredentials() : Collections.emptyMap();
        }
        try {
            ProviderModel model = providerModelRepository
                    .findByTenantIdAndProviderNameAndModelName(run.getTenantId(), provider, modelName)
                    .orElse(null);
            if (model == null || model.getEncryptedConfig() == null) {
                return invoker != null ? invoker.getDefaultCredentials() : Collections.emptyMap();
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> config = OM.readValue(model.getEncryptedConfig(), Map.class);
            if (rsaDecryptUtil != null && config.containsKey("api_key")) {
                try {
                    String encrypted = config.get("api_key").toString();
                    String decrypted = rsaDecryptUtil.decrypt(encrypted, run.getTenantId());
                    config.put("api_key", decrypted);
                } catch (Exception e) {
                    log.error("ParameterExtractorNode api_key decrypt failed: {}", e.getMessage());
                }
            }
            return config;
        } catch (Exception e) {
            log.error("ParameterExtractorNode load credentials failed: {}", e.getMessage());
            return invoker != null ? invoker.getDefaultCredentials() : Collections.emptyMap();
        }
    }

    private String loadModelType(WorkflowRun run) {
        if (providerModelRepository == null || run == null || run.getTenantId() == null) {
            return "llm";
        }
        try {
            ProviderModel model = providerModelRepository
                    .findByTenantIdAndProviderNameAndModelName(run.getTenantId(), provider, modelName)
                    .orElse(null);
            if (model != null && model.getModelType() != null) {
                String t = model.getModelType();
                if ("text-generation".equals(t)) return "llm";
                if ("embeddings".equals(t)) return "text-embedding";
                return t;
            }
        } catch (Exception e) {
            log.error("ParameterExtractorNode load model_type failed: {}", e.getMessage());
        }
        return "llm";
    }

    private LLMInvoker.LLMInvocationResult invokeStub(List<LLMNode.PromptMessage> messages) {
        StringBuilder sb = new StringBuilder();
        for (LLMNode.PromptMessage m : messages) {
            sb.append("[").append(m.getRole()).append("] ").append(m.getText()).append("\n");
        }
        String stubText = "[LLM Stub] Parameter extractor: " +
                (sb.length() > 80 ? sb.substring(0, 80) + "..." : sb.toString());
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("prompt_tokens", 0);
        usage.put("completion_tokens", 0);
        usage.put("total_tokens", 0);
        return new LLMInvoker.LLMInvocationResult(stubText, usage, "stop");
    }

    @Override
    public void validate() throws Exception {
        if (querySelector == null || querySelector.isEmpty()) {
            throw new IllegalArgumentException("Parameter-extractor node must have query selector");
        }
        if (parameters == null || parameters.isEmpty()) {
            throw new IllegalArgumentException("Parameter-extractor node must have parameters");
        }
        if (provider == null || provider.isEmpty()) {
            throw new IllegalArgumentException("Parameter-extractor node model provider is required");
        }
        if (modelName == null || modelName.isEmpty()) {
            throw new IllegalArgumentException("Parameter-extractor node model name is required");
        }
        if (nextNodeId == null || nextNodeId.isEmpty()) {
            throw new IllegalArgumentException("Parameter-extractor node must have next node id");
        }
    }

    public void setLLMInvoker(LLMInvoker invoker) {
        this.invoker = invoker;
    }

    public void setProviderModelRepository(ProviderModelRepository repository) {
        this.providerModelRepository = repository;
    }

    public void setRsaDecryptUtil(RsaDecryptUtil util) {
        this.rsaDecryptUtil = util;
    }
}

