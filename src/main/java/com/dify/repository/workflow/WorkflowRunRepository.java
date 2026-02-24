package com.dify.repository.workflow;

import com.dify.model.WorkflowRun;
import com.dify.model.enums.WorkflowRunTriggeredFrom;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Workflow run repository
 * Corresponding to Python implementation: WorkflowRunService.get_paginate_workflow_runs
 */
public interface WorkflowRunRepository extends JpaRepository<WorkflowRun, UUID> {

    /**
     * Get workflow runs by app id and triggered from
     * @param appId app id
     * @param triggeredFrom triggered from
     * @param limit limit
     * @return list of workflow runs
     */
    @Query("SELECT wr FROM WorkflowRun wr WHERE wr.appId = :appId AND wr.triggeredFrom = :triggeredFrom ORDER BY wr.createdAt DESC LIMIT :limit")
    List<WorkflowRun> findByAppIdAndTriggeredFromOrderByCreatedAtDesc(
            @Param("appId") UUID appId,
            @Param("triggeredFrom") String triggeredFrom,
            @Param("limit") int limit
    );

    /**
     * Get workflow runs by app id, triggered from, and created at less than
     * @param appId app id
     * @param triggeredFrom triggered from
     * @param createdAt created at
     * @param id not equal to id
     * @param limit limit
     * @return list of workflow runs
     */
    @Query("SELECT wr FROM WorkflowRun wr WHERE wr.appId = :appId AND wr.triggeredFrom = :triggeredFrom AND wr.createdAt < :createdAt AND wr.id != :id ORDER BY wr.createdAt DESC LIMIT :limit")
    List<WorkflowRun> findByAppIdAndTriggeredFromAndCreatedAtLessThanAndIdNotOrderByCreatedAtDesc(
            @Param("appId") UUID appId,
            @Param("triggeredFrom") String triggeredFrom,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("id") UUID id,
            @Param("limit") int limit
    );

    /**
     * Get workflow run by app id and run id
     * @param appId app id
     * @param runId run id
     * @return optional workflow run
     */
    Optional<WorkflowRun> findByAppIdAndId(UUID appId, UUID runId);

    /**
     * Count workflow runs by app id, triggered from, and created at less than
     * @param appId app id
     * @param triggeredFrom triggered from
     * @param createdAt created at
     * @param id not equal to id
     * @return count
     */
    @Query("SELECT COUNT(wr) FROM WorkflowRun wr WHERE wr.appId = :appId AND wr.triggeredFrom = :triggeredFrom AND wr.createdAt < :createdAt AND wr.id != :id")
    long countByAppIdAndTriggeredFromAndCreatedAtLessThanAndIdNot(
            @Param("appId") UUID appId,
            @Param("triggeredFrom") String triggeredFrom,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("id") UUID id
    );
}
