package com.dify.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 插件守护进程配置，用于 LLM 真实调用。
 * 对应 Python: dify_config.PLUGIN_DAEMON_URL, PLUGIN_DAEMON_KEY
 */
@Component
@ConfigurationProperties(prefix = "plugin.daemon")
public class PluginDaemonProperties {

    private String url;
    private String apiKey;
    private java.util.Map<String, Object> defaultCredentials;

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public java.util.Map<String, Object> getDefaultCredentials() {
        return defaultCredentials != null ? defaultCredentials : java.util.Collections.emptyMap();
    }

    public void setDefaultCredentials(java.util.Map<String, Object> defaultCredentials) {
        this.defaultCredentials = defaultCredentials;
    }

    public boolean isConfigured() {
        return url != null && !url.isBlank() && apiKey != null && !apiKey.isBlank();
    }
}
