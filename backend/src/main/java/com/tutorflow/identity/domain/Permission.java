package com.tutorflow.identity.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "permissions")
public class Permission {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "code", nullable = false, unique = true, length = 96)
    private String code;

    @Column(name = "permission_group", nullable = false, length = 48)
    private String permissionGroup;

    @Column(name = "description", nullable = false, length = 255)
    private String description;

    public UUID getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getPermissionGroup() {
        return permissionGroup;
    }

    public String getDescription() {
        return description;
    }
}
