package com.dify.core.workflow.nodes.llm;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.ProviderModel;
import com.dify.model.WorkflowNodeExecution;
import com.dify.model.WorkflowRun;
import com.dify.repository.ProviderModelRepository;
import com.dify.utils.RsaDecryptUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LLM Node
 * Aligns with Python: core/workflow/nodes/llm/node.py
 * - Parses prompt_template (chat messages), substitutes {{#nodeId.var#}}
 * - Outputs: text, usage, finish_reason; process_data: model_mode, prompts, model_provider, model_name
 */
public class LLMNode extends Node {

    private static final Logger log = LoggerFactory.getLogger(LLMNode.class);
    private static final Pattern VARIABLE_PATTERN = Pattern.compile("\\{\\{(#[a-zA-Z0-9_.]+#)\\}\\}");
    private static final ObjectMapper OM = new ObjectMapper();

    private final String provider;
    private final String modelName;
    private final String mode;
    private final Map<String, Object> completionParams;
    private final List<PromptMessage> promptTemplate;
    private final String nextNodeId;
    private LLMInvoker invoker;
    private ProviderModelRepository providerModelRepository;
    private RsaDecryptUtil rsaDecryptUtil;

    public static class PromptMessage {
        private final String role;
        private final String text;

        public PromptMessage(String role, String text) {
            this.role = role;
            this.text = text;
        }

        public String getRole() {
            return role;
        }

        public String getText() {
            return text;
        }
    }

    public LLMNode(String nodeId, String name, String description,
                   String provider, String modelName, String mode,
                   Map<String, Object> completionParams,
                   List<PromptMessage> promptTemplate, String nextNodeId) {
        super(nodeId, "llm", name, description);
        this.provider = provider;
        this.modelName = modelName;
        this.mode = mode;
        this.completionParams = completionParams != null ? completionParams : new LinkedHashMap<>();
        this.promptTemplate = promptTemplate != null ? promptTemplate : new ArrayList<>();
        this.nextNodeId = nextNodeId;
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        Map<String, Object> nodeInputs = new LinkedHashMap<>();
        Map<String, Object> processData = new LinkedHashMap<>();
        List<Map<String, Object>> promptsForSave = new ArrayList<>();

        try {
            List<PromptMessage> resolvedMessages = new ArrayList<>();
            for (PromptMessage msg : promptTemplate) {
                String resolvedText = substituteVariables(msg.getText(), context);
                resolvedMessages.add(new PromptMessage(msg.getRole(), resolvedText));
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("role", msg.getRole());
                p.put("text", resolvedText);
                promptsForSave.add(p);
            }

            processData.put("model_mode", mode);
            processData.put("prompts", promptsForSave);
            processData.put("model_provider", provider);
            processData.put("model_name", modelName);

            nodeExecution.setProcessData(mapToJsonString(processData));
            if (!nodeInputs.isEmpty()) {
                nodeExecution.setInputs(mapToJsonString(nodeInputs));
            }

            LLMInvoker.LLMInvocationResult result;
            if (invoker != null) {
                WorkflowRun run = context.getWorkflowRun();
                Map<String, Object> credentials = loadCredentialsFromDatabase(run);
                String modelType = loadModelTypeFromDatabase(run);
                
                LLMInvoker.LLMInvocationRequest req = new LLMInvoker.LLMInvocationRequest();
                req.setTenantId(run != null && run.getTenantId() != null ? run.getTenantId().toString() : "");
                req.setUserId(run != null && run.getCreatedBy() != null ? run.getCreatedBy().toString() : "");
                ModelProviderID providerId = new ModelProviderID(provider);
                req.setPluginId(providerId.getPluginId());
                req.setProvider(providerId.getProviderName());
                req.setModel(modelName);
                req.setModelType(modelType != null ? modelType : "llm");
                String configMode = credentials.containsKey("mode") ? credentials.get("mode").toString() : null;
                req.setMode(configMode != null ? configMode : (mode != null ? mode : "chat"));
                req.setCredentials(credentials);
                req.setPromptMessages(resolvedMessages);
                req.setModelParameters(completionParams);
                req.setStop(null);
                req.setStream(true);
                result = invoker.invoke(req);
            } else {
                result = invokeLLMStub(buildFullPrompt(resolvedMessages));
            }

            Map<String, Object> outputs = new LinkedHashMap<>();
            outputs.put("text", result.getText());
            outputs.put("usage", result.getUsage());
            outputs.put("finish_reason", result.getFinishReason());

            return NodeExecutionResult.success(outputs, nextNodeId);
        } catch (Exception e) {
            nodeExecution.setProcessData(mapToJsonString(processData));
            return NodeExecutionResult.failed(e.getMessage());
        }
    }

    /**
     * Substitute {{#nodeId.var#}} with values from context.getNodeOutputs()
     */
    private String substituteVariables(String template, WorkflowContext context) {
        if (template == null) {
            return "";
        }
        Map<String, Map<String, Object>> nodeOutputs = context.getNodeOutputs();
        if (nodeOutputs == null) {
            return template;
        }
        StringBuffer sb = new StringBuffer();
        Matcher m = VARIABLE_PATTERN.matcher(template);
        while (m.find()) {
            String key = m.group(1);
            String inner = key.substring(1, key.length() - 1);
            String[] parts = inner.split("\\.");
            String value = "";
            if (parts.length >= 2) {
                Map<String, Object> nodeOut = nodeOutputs.get(parts[0]);
                if (nodeOut != null && nodeOut.containsKey(parts[1])) {
                    Object v = nodeOut.get(parts[1]);
                    value = v != null ? v.toString() : "";
                }
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(value));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String buildFullPrompt(List<PromptMessage> messages) {
        StringBuilder sb = new StringBuilder();
        for (PromptMessage m : messages) {
            sb.append("[").append(m.getRole()).append("] ").append(m.getText()).append("\n");
        }
        return sb.toString().trim();
    }

    private LLMInvoker.LLMInvocationResult invokeLLMStub(String fullPrompt) {
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("prompt_tokens", 0);
        usage.put("completion_tokens", 0);
        usage.put("total_tokens", 0);
        String text = "[LLM Stub] Response to: " + (fullPrompt.length() > 100 ? fullPrompt.substring(0, 100) + "..." : fullPrompt);
        return new LLMInvoker.LLMInvocationResult(text, usage, "stop");
    }

    private String mapToJsonString(Map<String, Object> map) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
            return om.writeValueAsString(map);
        } catch (Exception e) {
            return "{}";
        }
    }

    @Override
    public void validate() throws Exception {
        if (provider == null || provider.isEmpty()) {
            throw new IllegalArgumentException("LLM node model provider is required");
        }
        if (modelName == null || modelName.isEmpty()) {
            throw new IllegalArgumentException("LLM node model name is required");
        }
        if (promptTemplate == null || promptTemplate.isEmpty()) {
            throw new IllegalArgumentException("LLM node must have at least one prompt_template message");
        }
        if (nextNodeId == null || nextNodeId.isEmpty()) {
            throw new IllegalArgumentException("LLM node next node id is required");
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

    private Map<String, Object> loadCredentialsFromDatabase(WorkflowRun run) {
        if (providerModelRepository == null || run == null || run.getTenantId() == null) {
            log.warn("无法从数据库加载 credentials: repository={}, tenantId={}", 
                    providerModelRepository != null, run != null ? run.getTenantId() : null);
            return invoker != null ? invoker.getDefaultCredentials() : Collections.emptyMap();
        }
        try {
            ProviderModel model = providerModelRepository.findByTenantIdAndProviderNameAndModelName(
                    run.getTenantId(), provider, modelName).orElse(null);
            if (model == null || model.getEncryptedConfig() == null) {
                log.warn("数据库中未找到模型配置: provider={}, model={}", provider, modelName);
                return invoker != null ? invoker.getDefaultCredentials() : Collections.emptyMap();
            }
            Map<String, Object> config = OM.readValue(model.getEncryptedConfig(), Map.class);
            
            if (rsaDecryptUtil != null && config.containsKey("api_key")) {
                try {
                    String encryptedApiKey = config.get("api_key").toString();
                    String decryptedApiKey = rsaDecryptUtil.decrypt(encryptedApiKey, run.getTenantId());
                    config.put("api_key", decryptedApiKey);
                    log.info("api_key 解密成功");
                } catch (Exception e) {
                    log.error("api_key 解密失败: {}", e.getMessage());
                }
            }
            
            log.info("从数据库加载 credentials 成功: provider={}, model={}, keys={}", 
                    provider, modelName, config.keySet());
            return config;
        } catch (Exception e) {
            log.error("加载数据库 credentials 失败: {}", e.getMessage(), e);
            return invoker != null ? invoker.getDefaultCredentials() : Collections.emptyMap();
        }
    }

    private String loadModelTypeFromDatabase(WorkflowRun run) {
        if (providerModelRepository == null || run == null || run.getTenantId() == null) {
            return "llm";
        }
        try {
            ProviderModel model = providerModelRepository.findByTenantIdAndProviderNameAndModelName(
                    run.getTenantId(), provider, modelName).orElse(null);
            if (model != null && model.getModelType() != null) {
                String dbType = model.getModelType();
                log.info("从数据库加载 model_type: {}", dbType);
                return mapModelTypeToPluginFormat(dbType);
            }
        } catch (Exception e) {
            log.error("加载数据库 model_type 失败: {}", e.getMessage());
        }
        return "llm";
    }

    /**
     * 将数据库的 model_type 映射为插件守护进程期望的格式。
     * 对应 Python: ModelType.value_of() 和 ModelType.value
     */
    private String mapModelTypeToPluginFormat(String dbModelType) {
        if (dbModelType == null) {
            return "llm";
        }
        switch (dbModelType) {
            case "text-generation":
                return "llm";
            case "embeddings":
                return "text-embedding";
            case "reranking":
                return "rerank";
            case "speech2text":
                return "speech2text";
            case "tts":
                return "tts";
            case "moderation":
                return "moderation";
            default:
                log.warn("未知的 model_type: {}，使用默认值 llm", dbModelType);
                return dbModelType;
        }
    }

    public String getProvider() { return provider; }
    public String getModelName() { return modelName; }
    public String getMode() { return mode; }
    public List<PromptMessage> getPromptTemplate() { return promptTemplate; }
    public String getNextNodeId() { return nextNodeId; }
}
