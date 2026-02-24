package com.dify.core.workflow.nodes.document_extractor;

import com.dify.core.workflow.WorkflowContext;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.core.workflow.nodes.base.NodeExecutionResult;
import com.dify.model.WorkflowNodeExecution;
import com.dify.service.file.LocalFileStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Document Extractor Node.
 * Reads file variable (single or array) from context, loads content from local storage by upload_file_id,
 * extracts text by mime/extension, outputs "text" (string or list of strings).
 */
public class DocumentExtractorNode extends Node {

    private static final Logger log = LoggerFactory.getLogger(DocumentExtractorNode.class);

    private final List<String> variableSelector;
    private final boolean isArrayFile;
    private final String nextNodeId;
    private final LocalFileStorageService fileStorage;
    private final DocumentTextExtractor textExtractor;

    public DocumentExtractorNode(String nodeId, String name, String description,
                                 List<String> variableSelector, boolean isArrayFile, String nextNodeId,
                                 LocalFileStorageService fileStorage) {
        super(nodeId, "document-extractor", name, description);
        this.variableSelector = variableSelector != null ? variableSelector : List.of();
        this.isArrayFile = isArrayFile;
        this.nextNodeId = nextNodeId;
        this.fileStorage = fileStorage;
        this.textExtractor = new DocumentTextExtractor();
    }

    @Override
    public NodeExecutionResult execute(WorkflowContext context, WorkflowNodeExecution nodeExecution) throws Exception {
        if (variableSelector.size() < 2) {
            return NodeExecutionResult.failed("Document extractor variable_selector must be [nodeId, variableName]");
        }
        String variableKey = variableSelector.get(0) + "." + variableSelector.get(1);
        Object raw = context.getVariable(variableKey);
        if (raw == null) {
            return NodeExecutionResult.failed("File variable not found for selector: " + variableSelector);
        }

        List<Map<String, Object>> fileMaps = new ArrayList<>();
        if (raw instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) raw;
            fileMaps.add(m);
        } else if (raw instanceof List) {
            for (Object item : (List<?>) raw) {
                if (item instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) item;
                    fileMaps.add(m);
                }
            }
        } else {
            return NodeExecutionResult.failed("Variable " + variableSelector + " is not a file or file list");
        }

        if (fileMaps.isEmpty()) {
            return NodeExecutionResult.failed("No file(s) in variable");
        }

        List<String> extractedTexts = new ArrayList<>();
        for (Map<String, Object> fileMap : fileMaps) {
            String uploadFileId = getString(fileMap, "upload_file_id");
            if (uploadFileId == null) uploadFileId = getString(fileMap, "uploadFileId");
            if (uploadFileId == null || uploadFileId.isBlank()) {
                return NodeExecutionResult.failed("File object missing upload_file_id");
            }
            Optional<LocalFileStorageService.LoadedFile> loaded = fileStorage.load(uploadFileId);
            if (loaded.isEmpty()) {
                return NodeExecutionResult.failed("File not found for upload_file_id: " + uploadFileId);
            }
            LocalFileStorageService.LoadedFile file = loaded.get();
            String text = textExtractor.extract(file.content(), file.mimeType(), file.extension());
            extractedTexts.add(text);
        }

        Map<String, Object> outputs = new HashMap<>();
        if (isArrayFile || extractedTexts.size() > 1) {
            outputs.put("text", extractedTexts);
        } else {
            outputs.put("text", extractedTexts.isEmpty() ? "" : extractedTexts.get(0));
        }
        return NodeExecutionResult.success(outputs, nextNodeId);
    }

    private static String getString(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v != null ? v.toString() : null;
    }

    @Override
    public void validate() throws Exception {
        if (variableSelector == null || variableSelector.size() < 2) {
            throw new IllegalArgumentException("Document extractor requires variable_selector with at least [nodeId, variableName]");
        }
    }

    public List<String> getVariableSelector() { return variableSelector; }
    public boolean isArrayFile() { return isArrayFile; }
    public String getNextNodeId() { return nextNodeId; }
}
