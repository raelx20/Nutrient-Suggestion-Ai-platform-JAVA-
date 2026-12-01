package com.vitaledge.repository;

import com.vitaledge.domain.conversation.Message;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MessageRepository extends JpaRepository<Message, UUID> {

    List<Message> findByConversationIdOrderByCreatedAtAsc(UUID conversationId);

    Page<Message> findByConversationIdOrderByCreatedAtAsc(UUID conversationId,
                                                          Pageable pageable);

    /**
     * D-20: bounded tail load - the chat path must not pull the WHOLE conversation on
     * every turn (the orchestrator only keeps the last {@code MAX_HISTORY_TURNS}
     * anyway). Returns the NEWEST {@code limit} messages, newest-first; the caller
     * reverses them into chronological order.
     */
    List<Message> findTopByConversationIdOrderByCreatedAtDesc(UUID conversationId,
                                                              org.springframework.data.domain.Pageable pageable);
}