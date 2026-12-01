package com.vitaledge.service;

import com.vitaledge.domain.operations.AuditLog;
import com.vitaledge.repository.AuditLogRepository;
import com.vitaledge.repository.UserRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Non-blocking audit logging. Ports the source project's {@code AuditLogMiddleware}.
 * Failures never propagate to the caller.
 *
 * <p>Work is submitted to the {@code auditLogExecutor} thread pool explicitly rather than
 * through {@code @Async}: a self-invocation ({@code this.recordAsync(...)}) bypasses the
 * Spring proxy, so the write used to run synchronously on the request thread inside the
 * caller's transaction. The {@code User} lookup also happens here, off the request thread.</p>
 */
@Service
public class AuditLogService {

    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);

    private final AuditLogRepository repository;
    private final UserRepository userRepository;
    private final Executor auditLogExecutor;

    public AuditLogService(AuditLogRepository repository, UserRepository userRepository,
                           @Qualifier("auditLogExecutor") Executor auditLogExecutor) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.auditLogExecutor = auditLogExecutor;
    }

    public void record(String action, String resourceType, UUID resourceId,
                       Map<String, Object> metadata, String ipAddress, String userAgent,
                       UUID userId) {
        Map<String, Object> safeMetadata = metadata == null ? new LinkedHashMap<>() : metadata;
        Runnable task = () -> write(action, resourceType, resourceId, safeMetadata,
                ipAddress, userAgent, userId);
        try {
            // Callers such as AuthService.record are @Transactional. Handing the work to
            // another thread before the transaction commits would make the User lookup
            // miss rows that are not visible yet, so wait for the commit.
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(
                        new TransactionSynchronization() {
                            @Override
                            public void afterCommit() {
                                submit(task, action);
                            }
                        });
            } else {
                submit(task, action);
            }
        } catch (Exception e) {
            log.warn("Audit log enqueue failed for action {}: {}", action, e.getMessage());
        }
    }

    private void submit(Runnable task, String action) {
        try {
            auditLogExecutor.execute(task);
        } catch (Exception e) {
            log.warn("Audit log enqueue failed for action {}: {}", action, e.getMessage());
        }
    }

    private void write(String action, String resourceType, UUID resourceId,
                       Map<String, Object> metadata, String ipAddress, String userAgent,
                       UUID userId) {
        try {
            // D-32c: use getReferenceById (lazy proxy) instead of findById to avoid
            // loading the full User entity just to set a foreign key.
            repository.save(new AuditLog(
                    userId == null ? null : userRepository.getReferenceById(userId),
                    action, resourceType, resourceId, metadata, ipAddress, truncate(userAgent, 255)));
        } catch (Exception e) {
            log.warn("Audit log write failed for action {}: {}", action, e.getMessage());
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
