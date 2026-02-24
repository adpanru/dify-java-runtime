package com.dify.dto;

import com.dify.model.WorkflowNodeExecution;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.Map;

/**
 * Workflow node execution DTO
 * 与 Python workflow_run_node_execution_fields 一致
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WorkflowNodeExecutionDTO {

    @JsonProperty("id")
    private String id;

    @JsonProperty("index")
    private Integer index;

    @JsonProperty("predecessor_node_id")
    private String predecessorNodeId;

    @JsonProperty("node_id")
    private String nodeId;

    @JsonProperty("node_type")
    private String nodeType;

    @JsonProperty("title")
    private String title;

    @JsonProperty("inputs")
    private Map<String, Object> inputs;

    @JsonProperty("process_data")
    private Map<String, Object> processData;

    @JsonProperty("outputs")
    private Map<String, Object> outputs;

    @JsonProperty("status")
    private String status;

    @JsonProperty("error")
    private String error;

    @JsonProperty("elapsed_time")
    private Double elapsedTime;

    @JsonProperty("execution_metadata")
    private Map<String, Object> executionMetadata;

    @JsonProperty("extras")
    private Map<String, Object> extras;

    @JsonProperty("created_at")
    private Long createdAt;

    @JsonProperty("created_by_role")
    private String createdByRole;

    @JsonProperty("created_by_account")
    private AccountDTO createdByAccount;

    @JsonProperty("created_by_end_user")
    private Object createdByEndUser;

    @JsonProperty("finished_at")
    private Long finishedAt;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static Map<String, Object> parseJsonToMap(String json) {
        if (json == null || json.isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            return MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    private static Long toEpochSecond(java.time.LocalDateTime dateTime) {
        if (dateTime == null) {
            return null;
        }
        return dateTime.atZone(java.time.ZoneId.systemDefault()).toEpochSecond();
    }

    public static WorkflowNodeExecutionDTO fromEntity(WorkflowNodeExecution entity, AccountDTO account) {
        if (entity == null) {
            return null;
        }
        return WorkflowNodeExecutionDTO.builder()
            .id(entity.getId().toString())
            .index(entity.getIndex())
            .predecessorNodeId(entity.getPredecessorNodeId())
            .nodeId(entity.getNodeId())
            .nodeType(entity.getNodeType())
            .title(entity.getTitle())
            .inputs(parseJsonToMap(entity.getInputs()))
            .processData(parseJsonToMap(entity.getProcessData()))
            .outputs(parseJsonToMap(entity.getOutputs()))
            .status(entity.getStatus())
            .error(entity.getError())
            .elapsedTime(entity.getElapsedTime())
            .executionMetadata(parseJsonToMap(entity.getExecutionMetadata()))
            .extras(Collections.emptyMap())
            .createdAt(toEpochSecond(entity.getCreatedAt()))
            .createdByRole(entity.getCreatedByRole())
            .createdByAccount(account)
            .createdByEndUser(null)
            .finishedAt(toEpochSecond(entity.getFinishedAt()))
            .build();
    }
}
