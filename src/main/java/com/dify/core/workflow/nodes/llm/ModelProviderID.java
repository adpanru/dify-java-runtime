package com.dify.core.workflow.nodes.llm;

/**
 * 从 LLM 节点的 provider 字符串解析 plugin_id 与 provider_name。
 * 对应 Python: core.plugin.entities.plugin.ModelProviderID
 * 格式: "organization/plugin_name/provider_name" 例如 "panjiye/zz-onellm/zz-onellm"
 */
public final class ModelProviderID {

    private final String pluginId;
    private final String providerName;

    public ModelProviderID(String provider) {
        if (provider == null || provider.isBlank()) {
            this.pluginId = "";
            this.providerName = "";
            return;
        }
        String[] parts = provider.split("/");
        if (parts.length >= 3) {
            this.pluginId = parts[0] + "/" + parts[1];
            this.providerName = parts[2];
        } else if (parts.length == 2) {
            this.pluginId = parts[0];
            this.providerName = parts[1];
        } else {
            this.pluginId = "";
            this.providerName = parts.length == 1 ? parts[0] : "";
        }
    }

    public String getPluginId() {
        return pluginId;
    }

    public String getProviderName() {
        return providerName;
    }
}
