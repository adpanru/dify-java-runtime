package com.dify.repository;

import com.dify.model.Tenant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * Tenant Repository
 */
@Repository
public interface TenantRepository extends JpaRepository<Tenant, UUID> {
}
