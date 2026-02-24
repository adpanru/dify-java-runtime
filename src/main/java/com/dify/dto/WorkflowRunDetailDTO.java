package com.dify.dto;

import com.dify.model.WorkflowRun;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

/**
 * Workflow run detail DTO
 * For workflow run detail API response
 * Corresponding to Python implementation: workflow_run_detail_fields
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WorkflowRunDetailDTO {

    private UUID id;
    private String version;
    
    // Parse graph JSON string to object
    private Map<String, Object> graph;
    
    // Parse inputs JSON string to object
    private Map<String, Object> inputs;
    
    private String status;
    
    // Parse outputs JSON string to object
    private Map<String, Object> outputs;
    
    private String error;
    
    @JsonProperty("elapsed_time")
    private Double elapsedTime;
    
    @JsonProperty("total_tokens")
    private Long totalTokens;
    
    @JsonProperty("total_steps")
    private Integer totalSteps;
    
    @JsonProperty("created_by_role")
    private String createdByRole;
    
    @JsonProperty("created_by_account")
    private AccountDTO createdByAccount;
    
    @JsonProperty("created_by_end_user")
    private Object createdByEndUser; // null for now
    
    @JsonProperty("created_at")
    private Long createdAt; // Unix timestamp
    
    @JsonProperty("finished_at")
    private Long finishedAt; // Unix timestamp
    
    @JsonProperty("exceptions_count")
    private Integer exceptionsCount;

    /**
     * Convert WorkflowRun entity to detail DTO
     * @param workflowRun workflow run entity
     * @param accountDTO account DTO (nullable)
     * @return detail DTO
     */
    public static WorkflowRunDetailDTO fromEntity(WorkflowRun workflowRun, AccountDTO accountDTO) {
        ObjectMapper objectMapper = new ObjectMapper();
        
        // Parse JSON strings to objects
        Map<String, Object> graphObj = parseJson(objectMapper, workflowRun.getGraph());
        Map<String, Object> inputsObj = parseJson(objectMapper, workflowRun.getInputs());
        Map<String, Object> outputsObj = parseJson(objectMapper, workflowRun.getOutputs());
        
        return WorkflowRunDetailDTO.builder()
                .id(workflowRun.getId())
                .version(workflowRun.getVersion())
                .graph(graphObj)
                .inputs(inputsObj)
                .status(workflowRun.getStatus())
                .outputs(outputsObj)
                .error(workflowRun.getError())
                .elapsedTime(workflowRun.getElapsedTime())
                .totalTokens(workflowRun.getTotalTokens())
                .totalSteps(workflowRun.getTotalSteps())
                .createdByRole(workflowRun.getCreatedByRole())
                .createdByAccount(accountDTO)
                .createdByEndUser(null)
                .createdAt(workflowRun.getCreatedAt() != null 
                    ? workflowRun.getCreatedAt().toEpochSecond(ZoneOffset.UTC) 
                    : null)
                .finishedAt(workflowRun.getFinishedAt() != null 
                    ? workflowRun.getFinishedAt().toEpochSecond(ZoneOffset.UTC) 
                    : null)
                .exceptionsCount(workflowRun.getExceptionsCount())
                .build();
    }
    
    /**
     * Parse JSON string to Map
     * @param objectMapper Jackson ObjectMapper
     * @param jsonString JSON string
     * @return Map object, or empty map if parsing fails
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseJson(ObjectMapper objectMapper, String jsonString) {
        if (jsonString == null || jsonString.trim().isEmpty()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(jsonString, Map.class);
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }
}
