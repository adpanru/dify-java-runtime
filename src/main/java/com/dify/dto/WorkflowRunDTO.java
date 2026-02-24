package com.dify.dto;

import com.dify.model.WorkflowRun;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * WorkflowRun DTO
 * 用于API响应的WorkflowRun数据传输对象
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WorkflowRunDTO {

    @JsonProperty("id")
    private String id;

    @JsonProperty("version")
    private String version;

    @JsonProperty("status")
    private String status;

    @JsonProperty("elapsed_time")
    private Double elapsedTime;

    @JsonProperty("total_tokens")
    private Long totalTokens;

    @JsonProperty("total_steps")
    private Integer totalSteps;

    @JsonProperty("created_by_account")
    private AccountDTO createdByAccount;

    @JsonProperty("created_at")
    private Long createdAt;

    @JsonProperty("finished_at")
    private Long finishedAt;

    @JsonProperty("exceptions_count")
    private Integer exceptionsCount;

    @JsonProperty("retry_index")
    private Integer retryIndex;

    public static WorkflowRunDTO fromEntity(WorkflowRun workflowRun, AccountDTO account) {
        if (workflowRun == null) {
            return null;
        }
        return WorkflowRunDTO.builder()
            .id(workflowRun.getId().toString())
            .version(workflowRun.getVersion())
            .status(workflowRun.getStatus())
            .elapsedTime(workflowRun.getElapsedTime())
            .totalTokens(workflowRun.getTotalTokens())
            .totalSteps(workflowRun.getTotalSteps())
            .createdByAccount(account)
            .createdAt(workflowRun.getCreatedAt() != null ? 
                java.time.ZoneId.systemDefault().getRules().getOffset(workflowRun.getCreatedAt()).getTotalSeconds() + 
                workflowRun.getCreatedAt().atZone(java.time.ZoneId.systemDefault()).toEpochSecond() : null)
            .finishedAt(workflowRun.getFinishedAt() != null ? 
                java.time.ZoneId.systemDefault().getRules().getOffset(workflowRun.getFinishedAt()).getTotalSeconds() + 
                workflowRun.getFinishedAt().atZone(java.time.ZoneId.systemDefault()).toEpochSecond() : null)
            .exceptionsCount(workflowRun.getExceptionsCount())
            .retryIndex(0)
            .build();
    }
}
