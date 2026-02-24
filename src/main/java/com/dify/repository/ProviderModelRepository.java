package com.dify.repository;

import com.dify.model.ProviderModel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Provider Model Repository
 */
@Repository
public interface ProviderModelRepository extends JpaRepository<ProviderModel, UUID> {

    /**
     * 根据 tenant_id、provider_name、model_name 查询模型配置
     */
    Optional<ProviderModel> findByTenantIdAndProviderNameAndModelName(
            UUID tenantId, String providerName, String modelName);
}
