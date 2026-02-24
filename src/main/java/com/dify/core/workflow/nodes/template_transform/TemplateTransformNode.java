package com.dify.core.workflow.nodes.template_transform;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Template Transform Node.
 * 对应 Python: core/workflow/nodes/template_transform/template_transform_node.py
 * 使用简单的 {{ var }} 占位符替换，实现 Jinja2 的基础效果。
 */
public class TemplateTransformNode extends Node {

    private static final Logger log = LoggerFactory.getLogger(TemplateTransformNode.class);
    private static final ObjectMapper OM = new ObjectMapper();
    private static final int MAX_OUTPUT_LENGTH = 80000;
    // 匹配 {{ var }} 占位符
    private static final Pattern VAR_PATTERN = Pattern.compile("\\{\\{\\s*([a-zA-Z_][a-zA-Z0-9_]*)\\s*}}");

    public static class VariableBinding {
        private final String name;
        private final List<String> selector;

        public VariableBinding(String name, List<String> selector) {
            this.name = name;
            this.selector = selector;
        }

        public String getName() {
            return name;
        }

        public List<String> getSelector() {
            return selector;
        }
    }

    private final List<VariableBinding> variables;
    private final String template;
    private final String nextNodeId;

    public TemplateTransformNode(String nodeId, String title, String desc,
                                 List<VariableBinding> variables,
                                 String template,
                                 String nextNodeId) {
        super(nodeId, "template-transform", title, desc);
        this.variables = variables;
        this.template = template != null ? template : "";
        this.nextNodeId = nextNodeId;
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        Map<String, Object> vars = new LinkedHashMap<>();

        // 1. 从上下文读取变量
        for (VariableBinding b : variables) {
            Object value = null;
            if (b.getSelector() != null && b.getSelector().size() >= 2) {
                String key = String.join(".", b.getSelector());
                value = context.getVariable(key);
            }
            vars.put(b.getName(), value);
        }

        // 记录 inputs，方便前端追踪查看
        try {
            nodeExecution.setInputs(OM.writeValueAsString(vars));
        } catch (Exception e) {
            log.warn("TemplateTransformNode 序列化 inputs 失败: {}", e.getMessage());
        }

        // 2. 渲染模板（仅支持 {{ var }} 占位符）
        String rendered = renderTemplate(template, vars);

        if (rendered != null && rendered.length() > MAX_OUTPUT_LENGTH) {
            String msg = "Output length exceeds " + MAX_OUTPUT_LENGTH + " characters";
            log.error("TemplateTransformNode 输出过长: {}", rendered.length());
            return NodeExecutionResult.failed(msg);
        }

        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("output", rendered);

        return NodeExecutionResult.success(outputs, nextNodeId);
    }

    private String renderTemplate(String tpl, Map<String, Object> vars) {
        if (tpl == null || tpl.isEmpty()) {
            return "";
        }
        Matcher m = VAR_PATTERN.matcher(tpl);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String varName = m.group(1);
            Object v = vars.get(varName);
            String replacement;
            if (v == null) {
                replacement = "";
            } else if (v instanceof String) {
                replacement = (String) v;
            } else {
                try {
                    replacement = OM.writeValueAsString(v);
                } catch (Exception e) {
                    replacement = v.toString();
                }
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    @Override
    public void validate() throws Exception {
        if (variables == null || variables.isEmpty()) {
            throw new IllegalArgumentException("Template-transform node must have variables");
        }
    }
}

