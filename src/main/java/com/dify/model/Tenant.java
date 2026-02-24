package com.dify.model;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Tenant 实体，对应数据库表 tenants
 */
@Data
@Entity
@Table(name = "tenants")
public class Tenant {

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "encrypt_public_key", columnDefinition = "text")
    private String encryptPublicKey;

    @Column(name = "encrypt_private_key", columnDefinition = "text")
    private String encryptPrivateKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
