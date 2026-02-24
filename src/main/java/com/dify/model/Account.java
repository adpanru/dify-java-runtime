package com.dify.model;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Account model
 * 对应数据库表: accounts
 */
@Data
@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "email", nullable = false, unique = true)
    private String email;

    @Column(name = "password")
    private String password;

    @Column(name = "password_salt")
    private String passwordSalt;

    @Column(name = "avatar")
    private String avatar;

    @Column(name = "interface_language")
    private String interfaceLanguage;

    @Column(name = "interface_theme")
    private String interfaceTheme;

    @Column(name = "timezone")
    private String timezone;

    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    @Column(name = "last_login_ip")
    private String lastLoginIp;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "initialized_at")
    private LocalDateTime initializedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "last_active_at", nullable = false)
    private LocalDateTime lastActiveAt;
}
