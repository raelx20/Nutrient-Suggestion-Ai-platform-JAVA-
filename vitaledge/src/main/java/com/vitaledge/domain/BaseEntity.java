package com.vitaledge.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * Common identity/timestamp/audit columns for all entities.
 * UUIDs are generated in the application (like the source project's {@code uuid4}),
 * which keeps the schema portable between PostgreSQL and H2.
 *
 * <p>D-49: all timestamps are written as UTC wall-clock values
 * ({@code LocalDateTime.now(ZoneOffset.UTC)}) so they match the {@code timestamptz}
 * columns interpreted with {@code hibernate.jdbc.time_zone: UTC} - previously
 * {@code LocalDateTime.now()} wrote server-zone time while the connection timezone
 * was UTC, silently shifting every stored instant by the server offset.</p>
 *
 * <p>D-49: {@code created_by}/{@code updated_by} are populated by Spring Data JPA
 * auditing (see {@code JpaAuditingConfig}): the authenticated principal's username
 * when a request is in flight, the literal {@code "system"} otherwise (seeds,
 * scheduled jobs, anonymous flows). Nullable - V2/V3 seed rows have no actor.</p>
 */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
public abstract class BaseEntity {

    @Id
    @org.hibernate.annotations.UuidGenerator
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @CreatedBy
    @Column(name = "created_by", updatable = false, length = 255)
    private String createdBy;

    @LastModifiedBy
    @Column(name = "updated_by", length = 255)
    private String updatedBy;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @jakarta.persistence.PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now(ZoneOffset.UTC);
    }
}
