package com.vitaledge.service;

import com.vitaledge.domain.conversation.Conversation;
import com.vitaledge.domain.conversation.ConversationStatus;
import com.vitaledge.repository.AuditLogRepository;
import com.vitaledge.repository.ConversationRepository;
import com.vitaledge.repository.RefreshTokenRepository;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Periodic maintenance jobs. Ports the source project's Celery maintenance tasks:
 * {@code cleanup_expired_tokens} and {@code cleanup_old_sessions}.
 */
@Service
public class TokenMaintenanceService {

    private static final Logger log = LoggerFactory.getLogger(TokenMaintenanceService.class);

    private final RefreshTokenRepository refreshTokenRepository;
    private final ConversationRepository conversationRepository;
    private final AuditLogRepository auditLogRepository;

    public TokenMaintenanceService(RefreshTokenRepository refreshTokenRepository,
                                   ConversationRepository conversationRepository,
                                   AuditLogRepository auditLogRepository) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.conversationRepository = conversationRepository;
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional
    public long cleanupExpiredRefreshTokens() {
        long before = refreshTokenRepository.count();
        long removed = refreshTokenRepository.deleteByExpiresAtBefore(LocalDateTime.now(ZoneOffset.UTC).minusDays(1));
        long after = before - removed;
        log.info("Refresh token cleanup: removed {}, remaining {}", removed, after);
        return removed;
    }

    @Transactional
    public long archiveOldConversations(int maxActiveDays) {
        // D-31a: bounded fetch — only conversations matching the statuses and
        // updated before the cutoff are loaded from the database, instead of
        // findAll() loading every conversation into memory and filtering in Java.
        LocalDateTime cutoff = LocalDateTime.now(ZoneOffset.UTC).minusDays(maxActiveDays);
        List<Conversation> stale = conversationRepository.findByStatusInAndUpdatedAtBefore(
                List.of(ConversationStatus.active),
                cutoff);
        stale.forEach(c -> {
            c.archive();
            conversationRepository.save(c);
        });
        log.info("Conversation archival: archived {} stale conversations", stale.size());
        return stale.size();
    }

    @Transactional
    public long cleanupOldAuditLogs(int maxAgeDays) {
        long removed = auditLogRepository.deleteByCreatedAtBefore(LocalDateTime.now(ZoneOffset.UTC).minusDays(maxAgeDays));
        log.info("Audit log cleanup: removed {}", removed);
        return removed;
    }
}