package com.dify.repository.workflow;

import com.dify.model.Workflow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Workflow Repository
 */
@Repository
public interface WorkflowRepository extends JpaRepository<Workflow, UUID> {

    /**
     * Find draft workflow by tenant_id and app_id
     * @param tenantId tenant id
     * @param appId app id
     * @param version version (draft)
     * @return workflow
     */
    Optional<Workflow> findByTenantIdAndAppIdAndVersion(UUID tenantId, UUID appId, String version);
}
