package com.dify.core.workflow.nodes.question_classifier;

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
 * Question Classifier Node.
 * Aligns with Python: core/workflow/nodes/question_classifier/question_classifier_node.py
 * - Gets query from query_variable_selector, calls LLM with classifier prompt, parses category_id.
 * - Outputs: class_name, class_id; next node is chosen by edge sourceHandle = category_id.
 */
public class QuestionClassifierNode extends Node {

    private static final Logger log = LoggerFactory.getLogger(QuestionClassifierNode.class);
    private static final ObjectMapper OM = new ObjectMapper();

    /** Extract JSON from markdown code block if present */
    private static final Pattern JSON_BLOCK = Pattern.compile("(?s)```(?:json)?\\s*([\\s\\S]*?)```");

    // Prompts aligned with Python template_prompts.py
    private static final String SYSTEM_PROMPT = """
        ### Job Description',
        You are a text classification engine that analyzes text data and assigns categories based on user input or automatically determined categories.
        ### Task
        Your task is to assign one categories ONLY to the input text and only one category may be assigned returned in the output. Additionally, you need to extract the key words from the text that are related to the classification.
        ### Format
        The input text is in the variable input_text. Categories are specified as a category list with two filed category_id and category_name in the variable categories. Classification instructions may be included to improve the classification accuracy.
        ### Constraint
        DO NOT include anything other than the JSON array in your response.
        ### Memory
        Here are the chat histories between human and assistant, inside <histories></histories> XML tags.
        <histories>
        {histories}
        </histories>
        """;

    private static final String USER_PROMPT_1 = """
        {"input_text": ["I recently had a great experience with your company. The service was prompt and the staff was very friendly."],
        "categories": [{"category_id":"f5660049-284f-41a7-b301-fd24176a711c","category_name":"Customer Service"},{"category_id":"8d007d06-f2c9-4be5-8ff6-cd4381c13c60","category_name":"Satisfaction"},{"category_id":"5fbbbb18-9843-466d-9b8e-b9bfbb9482c8","category_name":"Sales"},{"category_id":"23623c75-7184-4a2e-8226-466c2e4631e4","category_name":"Product"}],
        "classification_instructions": ["classify the text based on the feedback provided by customer"]}
        """;

    private static final String ASSISTANT_PROMPT_1 = """
        ```json
        {"keywords": ["recently", "great experience", "company", "service", "prompt", "staff", "friendly"],
        "category_id": "f5660049-284f-41a7-b301-fd24176a711c",
        "category_name": "Customer Service"}
        ```
        """;

    private static final String USER_PROMPT_2 = """
        {"input_text": ["bad service, slow to bring the food"],
        "categories": [{"category_id":"80fb86a0-4454-4bf5-924c-f253fdd83c02","category_name":"Food Quality"},{"category_id":"f6ff5bc3-aca0-4e4a-8627-e760d0aca78f","category_name":"Experience"},{"category_id":"cc771f63-74e7-4c61-882e-3eda9d8ba5d7","category_name":"Price"}],
        "classification_instructions": []}
        """;

    private static final String ASSISTANT_PROMPT_2 = """
        ```json
        {"keywords": ["bad service", "slow", "food", "tip", "terrible", "waitresses"],
        "category_id": "f6ff5bc3-aca0-4e4a-8627-e760d0aca78f",
        "category_name": "Experience"}
        ```
        """;

    public static final class ClassItem {
        private final String id;
        private final String name;

        public ClassItem(String id, String name) {
            this.id = id;
            this.name = name;
        }

        public String getId() { return id; }
        public String getName() { return name; }
    }

    private final List<String> queryVariableSelector;
    private final List<ClassItem> classes;
    private final String instruction;
    private final String provider;
    private final String modelName;
    private final String mode;
    private final Map<String, Object> completionParams;
    /** class_id -> next node id */
    private final Map<String, String> branches;

    private LLMInvoker invoker;
    private ProviderModelRepository providerModelRepository;
    private RsaDecryptUtil rsaDecryptUtil;

    public QuestionClassifierNode(String nodeId, String title, String desc,
                                   List<String> queryVariableSelector,
                                   List<ClassItem> classes,
                                   String instruction,
                                   String provider, String modelName, String mode,
                                   Map<String, Object> completionParams,
                                   Map<String, String> branches) {
        super(nodeId, "question-classifier", title, desc);
        this.queryVariableSelector = queryVariableSelector != null ? queryVariableSelector : List.of();
        this.classes = classes != null ? classes : List.of();
        this.instruction = instruction != null ? instruction : "";
        this.provider = provider;
        this.modelName = modelName;
        this.mode = mode;
        this.completionParams = completionParams != null ? completionParams : new LinkedHashMap<>();
        this.branches = branches != null ? branches : Map.of();
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        Object queryObj = getValueBySelector(context, queryVariableSelector);
        String query = queryObj != null ? queryObj.toString() : "";

        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("query", query);

        try {
            nodeExecution.setInputs(OM.writeValueAsString(inputs));

            List<LLMNode.PromptMessage> promptMessages = buildPromptMessages(query);
            Map<String, Object> processData = new LinkedHashMap<>();
            processData.put("model_mode", mode);
            List<Map<String, Object>> promptsForSave = new ArrayList<>();
            for (LLMNode.PromptMessage m : promptMessages) {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("role", m.getRole());
                p.put("text", m.getText());
                promptsForSave.add(p);
            }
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
                req.setMode(configMode != null ? configMode : (mode != null ? mode : "chat"));
                req.setCredentials(credentials);
                req.setPromptMessages(promptMessages);
                req.setModelParameters(completionParams);
                req.setStop(null);
                req.setStream(true);
                result = invoker.invoke(req);
            } else {
                result = invokeStub(promptMessages);
            }

            String resultText = result != null ? result.getText() : "";
            @SuppressWarnings("unchecked")
            Map<String, Object> parsed = parseClassifierResponse(resultText);
            String categoryId = parsed != null && parsed.containsKey("category_id")
                    ? String.valueOf(parsed.get("category_id"))
                    : (classes.isEmpty() ? null : classes.get(0).id);

            if (categoryId == null || !branches.containsKey(categoryId)) {
                log.warn("Question classifier category_id {} not in branches {}, using first class", categoryId, branches.keySet());
                if (!classes.isEmpty()) {
                    categoryId = classes.get(0).id;
                }
            }

            final String finalCategoryId = categoryId;
            String categoryName = classes.stream()
                    .filter(c -> c.id.equals(finalCategoryId))
                    .map(ClassItem::getName)
                    .findFirst()
                    .orElse(classes.isEmpty() ? "" : classes.get(0).name);

            String nextNodeId = branches.get(categoryId);
            Map<String, Object> outputs = new LinkedHashMap<>();
            outputs.put("class_name", categoryName);
            outputs.put("class_id", categoryId);

            return NodeExecutionResult.success(outputs, nextNodeId);
        } catch (Exception e) {
            log.error("Question classifier failed: {}", e.getMessage(), e);
            return NodeExecutionResult.failed(e.getMessage());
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

    private List<LLMNode.PromptMessage> buildPromptMessages(String inputText) {
        String histories = "";
        String instructionText = instruction != null ? instruction : "";
        List<Map<String, Object>> categories = new ArrayList<>();
        for (ClassItem c : classes) {
            Map<String, Object> cat = new LinkedHashMap<>();
            cat.put("category_id", c.id);
            cat.put("category_name", c.name);
            categories.add(cat);
        }
        String categoriesJson;
        try {
            categoriesJson = OM.writeValueAsString(categories);
        } catch (Exception e) {
            categoriesJson = "[]";
        }

        List<LLMNode.PromptMessage> messages = new ArrayList<>();
        messages.add(new LLMNode.PromptMessage("system", SYSTEM_PROMPT.replace("{histories}", histories)));
        messages.add(new LLMNode.PromptMessage("user", USER_PROMPT_1));
        messages.add(new LLMNode.PromptMessage("assistant", ASSISTANT_PROMPT_1));
        messages.add(new LLMNode.PromptMessage("user", USER_PROMPT_2));
        messages.add(new LLMNode.PromptMessage("assistant", ASSISTANT_PROMPT_2));
        String user3 = "    {{\"input_text\": [\"" + escapeJson(inputText) + "\"],\n    \"categories\": " + categoriesJson + ",\n    \"classification_instructions\": [\"" + escapeJson(instructionText) + "\"]}}";
        messages.add(new LLMNode.PromptMessage("user", user3));
        return messages;
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseClassifierResponse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String json = text.trim();
        Matcher m = JSON_BLOCK.matcher(json);
        if (m.find()) {
            json = m.group(1).trim();
        }
        try {
            return OM.readValue(json, Map.class);
        } catch (Exception e) {
            try {
                return OM.readValue(text.trim(), Map.class);
            } catch (Exception e2) {
                log.warn("Failed to parse classifier JSON: {}", text);
                return null;
            }
        }
    }

    private Map<String, Object> loadCredentials(WorkflowRun run) {
        if (providerModelRepository == null || run == null || run.getTenantId() == null) {
            return invoker != null ? invoker.getDefaultCredentials() : Collections.emptyMap();
        }
        try {
            ProviderModel model = providerModelRepository.findByTenantIdAndProviderNameAndModelName(
                    run.getTenantId(), provider, modelName).orElse(null);
            if (model == null || model.getEncryptedConfig() == null) {
                return invoker != null ? invoker.getDefaultCredentials() : Collections.emptyMap();
            }
            Map<String, Object> config = OM.readValue(model.getEncryptedConfig(), Map.class);
            if (rsaDecryptUtil != null && config.containsKey("api_key")) {
                try {
                    String encrypted = config.get("api_key").toString();
                    String decrypted = rsaDecryptUtil.decrypt(encrypted, run.getTenantId());
                    config.put("api_key", decrypted);
                } catch (Exception e) {
                    log.error("api_key decrypt failed: {}", e.getMessage());
                }
            }
            return config;
        } catch (Exception e) {
            log.error("Load credentials failed: {}", e.getMessage());
            return invoker != null ? invoker.getDefaultCredentials() : Collections.emptyMap();
        }
    }

    private String loadModelType(WorkflowRun run) {
        if (providerModelRepository == null || run == null || run.getTenantId() == null) {
            return "llm";
        }
        try {
            ProviderModel model = providerModelRepository.findByTenantIdAndProviderNameAndModelName(
                    run.getTenantId(), provider, modelName).orElse(null);
            if (model != null && model.getModelType() != null) {
                String t = model.getModelType();
                if ("text-generation".equals(t)) return "llm";
                if ("embeddings".equals(t)) return "text-embedding";
                return t;
            }
        } catch (Exception e) {
            log.error("Load model_type failed: {}", e.getMessage());
        }
        return "llm";
    }

    private LLMInvoker.LLMInvocationResult invokeStub(List<LLMNode.PromptMessage> messages) {
        StringBuilder sb = new StringBuilder();
        for (LLMNode.PromptMessage m : messages) {
            sb.append("[").append(m.getRole()).append("] ").append(m.getText()).append("\n");
        }
        String full = sb.toString();
        String stubText = "[LLM Stub] Question classifier: " + (full.length() > 80 ? full.substring(0, 80) + "..." : full);
        if (!classes.isEmpty()) {
            stubText = "{\"category_id\": \"" + classes.get(0).id + "\", \"category_name\": \"" + classes.get(0).name + "\"}";
        }
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("prompt_tokens", 0);
        usage.put("completion_tokens", 0);
        usage.put("total_tokens", 0);
        return new LLMInvoker.LLMInvocationResult(stubText, usage, "stop");
    }

    @Override
    public void validate() throws Exception {
        if (queryVariableSelector == null || queryVariableSelector.isEmpty()) {
            throw new IllegalArgumentException("问题分类器必须配置 query_variable_selector");
        }
        if (classes == null || classes.isEmpty()) {
            throw new IllegalArgumentException("问题分类器必须配置 classes");
        }
        if (branches == null || branches.isEmpty()) {
            throw new IllegalArgumentException("问题分类器必须至少有一条分类边");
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
