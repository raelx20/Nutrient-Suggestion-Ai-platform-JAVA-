package com.vitaledge.repository;

import com.vitaledge.domain.conversation.Conversation;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ConversationRepository extends JpaRepository<Conversation, UUID> {

    Optional<Conversation> findByIdAndUserId(UUID id, UUID userId);

    Page<Conversation> findByUserIdOrderByUpdatedAtDesc(UUID userId, Pageable pageable);

    Optional<Conversation> findFirstByUserIdAndStatusInOrderByUpdatedAtDesc(
            UUID userId, java.util.Collection<com.vitaledge.domain.conversation.ConversationStatus> statuses);

    /**
     * D-31a: bounded fetch for conversation archival — replaces unbounded
     * {@code findAll()} + in-memory filtering. Only fetches conversations that
     * match the given statuses and were updated before the cutoff timestamp.
     */
    List<Conversation> findByStatusInAndUpdatedAtBefore(
            java.util.Collection<com.vitaledge.domain.conversation.ConversationStatus> statuses,
            java.time.LocalDateTime before);
}