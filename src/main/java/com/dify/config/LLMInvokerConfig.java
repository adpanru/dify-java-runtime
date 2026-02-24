package com.dify.config;

import com.dify.core.workflow.nodes.llm.LLMInvoker;
import com.dify.core.workflow.nodes.llm.PluginDaemonLLMInvoker;
import com.dify.core.workflow.nodes.llm.StubLLMInvoker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 根据 plugin.daemon 是否配置，提供真实 LLM 调用或 Stub。
 */
@Configuration
public class LLMInvokerConfig {

    private static final Logger log = LoggerFactory.getLogger(LLMInvokerConfig.class);

    @Bean
    public LLMInvoker llmInvoker(PluginDaemonProperties properties) {
        log.info("初始化 LLMInvoker - URL: {}, ApiKey: {}, isConfigured: {}",
                properties.getUrl(),
                properties.getApiKey() != null ? "***已设置***" : "null",
                properties.isConfigured());
        if (properties.isConfigured()) {
            log.info("使用 PluginDaemonLLMInvoker（真实调用）");
            return new PluginDaemonLLMInvoker(properties);
        }
        log.warn("插件守护进程未配置，使用 StubLLMInvoker");
        return new StubLLMInvoker();
    }
}
