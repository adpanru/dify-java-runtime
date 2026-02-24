package com.dify.core.workflow.nodes.llm;

import com.dify.core.workflow.nodes.llm.LLMInvoker.LLMInvocationRequest;
import com.dify.core.workflow.nodes.llm.LLMInvoker.LLMInvocationResult;
import com.dify.core.workflow.nodes.llm.LLMNode.PromptMessage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * LLM 调用 Stub 实现，不发起真实 HTTP 请求，用于未配置插件守护进程或测试。
 */
public class StubLLMInvoker implements LLMInvoker {

    @Override
    public LLMInvocationResult invoke(LLMInvocationRequest request) {
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("prompt_tokens", 0);
        usage.put("completion_tokens", 0);
        usage.put("total_tokens", 0);
        String promptPreview = "";
        List<PromptMessage> msgs = request != null ? request.getPromptMessages() : null;
        if (msgs != null && !msgs.isEmpty()) {
            String first = msgs.get(0).getText();
            promptPreview = first != null && first.length() > 80 ? first.substring(0, 80) + "..." : (first != null ? first : "");
        }
        String text = "[LLM Stub] Response to: " + promptPreview;
        return new LLMInvocationResult(text, usage, "stop");
    }
}
