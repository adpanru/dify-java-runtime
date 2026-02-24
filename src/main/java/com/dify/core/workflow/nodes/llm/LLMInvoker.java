package com.dify.core.workflow.nodes.llm;

import com.dify.core.workflow.nodes.llm.LLMNode.PromptMessage;

import java.util.List;
import java.util.Map;

/**
 * LLM 调用接口。可实现为插件守护进程 HTTP 调用或 Stub。
 * 对应 Python: model_instance.invoke_llm(...)
 */
public interface LLMInvoker {

    /**
     * 调用 LLM，返回完整文本与用量信息（非流式聚合结果）。
     *
     * @param request 请求参数（tenant_id, user_id, plugin_id, provider, model, prompt_messages 等）
     * @return 聚合后的结果：text, usage, finish_reason
     */
    LLMInvocationResult invoke(LLMInvocationRequest request);

    /**
     * 获取默认 credentials（如果数据库中没有配置）。
     */
    default Map<String, Object> getDefaultCredentials() {
        return java.util.Collections.emptyMap();
    }

    /**
     * 请求 DTO，与 Python plugin invoke_llm 参数对齐。
     */
    class LLMInvocationRequest {
        private String tenantId;
        private String userId;
        private String pluginId;
        private String provider;
        private String model;
        private String modelType;
        private String mode;
        private Map<String, Object> credentials;
        private List<PromptMessage> promptMessages;
        private Map<String, Object> modelParameters;
        private List<String> stop;
        private boolean stream = true;

        public String getTenantId() { return tenantId; }
        public void setTenantId(String tenantId) { this.tenantId = tenantId; }
        public String getUserId() { return userId; }
        public void setUserId(String userId) { this.userId = userId; }
        public String getPluginId() { return pluginId; }
        public void setPluginId(String pluginId) { this.pluginId = pluginId; }
        public String getProvider() { return provider; }
        public void setProvider(String provider) { this.provider = provider; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public String getModelType() { return modelType; }
        public void setModelType(String modelType) { this.modelType = modelType; }
        public String getMode() { return mode; }
        public void setMode(String mode) { this.mode = mode; }
        public Map<String, Object> getCredentials() { return credentials; }
        public void setCredentials(Map<String, Object> credentials) { this.credentials = credentials; }
        public List<PromptMessage> getPromptMessages() { return promptMessages; }
        public void setPromptMessages(List<PromptMessage> promptMessages) { this.promptMessages = promptMessages; }
        public Map<String, Object> getModelParameters() { return modelParameters; }
        public void setModelParameters(Map<String, Object> modelParameters) { this.modelParameters = modelParameters; }
        public List<String> getStop() { return stop; }
        public void setStop(List<String> stop) { this.stop = stop; }
        public boolean isStream() { return stream; }
        public void setStream(boolean stream) { this.stream = stream; }
    }

    /**
     * 结果 DTO，与 Python LLMResult / 流式聚合结果对齐。
     */
    class LLMInvocationResult {
        private final String text;
        private final Map<String, Object> usage;
        private final String finishReason;

        public LLMInvocationResult(String text, Map<String, Object> usage, String finishReason) {
            this.text = text != null ? text : "";
            this.usage = usage != null ? usage : java.util.Collections.emptyMap();
            this.finishReason = finishReason != null ? finishReason : "stop";
        }

        public String getText() { return text; }
        public Map<String, Object> getUsage() { return usage; }
        public String getFinishReason() { return finishReason; }
    }
}
