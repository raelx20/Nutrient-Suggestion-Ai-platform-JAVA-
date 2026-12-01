package com.vitaledge.web.dto.conversation;

import com.vitaledge.domain.assessment.HealthProfile;
import com.vitaledge.domain.conversation.Conversation;
import com.vitaledge.domain.conversation.Message;
import com.vitaledge.domain.conversation.SessionType;
import java.util.List;
import java.util.UUID;

/**
 * Context object passed between transactional phases of {@code sendMessage}.
 * Holds all data needed for the LLM call and subsequent write phase, so the
 * LLM call can execute outside any database transaction (B5).
 */
public record ChatContext(
        UUID conversationId,
        SessionType sessionType,
        List<Message> history,
        HealthProfile healthProfile,
        Conversation conversation
) {
}
