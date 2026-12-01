package com.vitaledge.service;

import com.vitaledge.common.exception.ApiException;
import com.vitaledge.config.ApplicationProperties;
import com.vitaledge.domain.assessment.HealthProfile;
import com.vitaledge.domain.conversation.Conversation;
import com.vitaledge.domain.conversation.ConversationStatus;
import com.vitaledge.domain.conversation.Message;
import com.vitaledge.domain.conversation.MessageRole;
import com.vitaledge.domain.conversation.MessageType;
import com.vitaledge.domain.conversation.SessionType;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.ConversationRepository;
import com.vitaledge.repository.HealthProfileRepository;
import com.vitaledge.repository.MessageRepository;
import com.vitaledge.repository.UserRepository;
import com.vitaledge.web.dto.conversation.ChatContext;
import com.vitaledge.web.dto.conversation.ChatRequest;
import com.vitaledge.web.dto.conversation.ChatResponse;
import com.vitaledge.web.dto.conversation.ConversationResponse;
import com.vitaledge.web.dto.conversation.MessageResponse;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Conversation/messaging service. Ports the source project's chat router and message
 * persistence: session typing, user + assistant message storage, and AI-driven replies.
 */
@Service
public class ChatService {

    /**
     * D-20: how many of the newest messages are loaded per turn. The orchestrator
     * keeps at most 20 turns; loading 50 leaves headroom (multi-turn trims) while
     * staying bounded regardless of conversation length.
     */
    private static final int MAX_HISTORY_LOAD = 50;

    /**
     * B-1: maximum page size for conversation message retrieval - prevents unbounded
     * result sets on GET /api/v1/chat/conversations/{id}.
     */
    private static final int MAX_PAGE_SIZE = 100;

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final UserRepository userRepository;
    private final HealthProfileRepository healthProfileRepository;
    private final AIOrchestratorService orchestrator;
    private final RateLimitService rateLimitService;
    private final ApplicationProperties properties;

    public ChatService(ConversationRepository conversationRepository,
                       MessageRepository messageRepository,
                       UserRepository userRepository,
                       HealthProfileRepository healthProfileRepository,
                       AIOrchestratorService orchestrator,
                       RateLimitService rateLimitService,
                       ApplicationProperties properties) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.userRepository = userRepository;
        this.healthProfileRepository = healthProfileRepository;
        this.orchestrator = orchestrator;
        this.rateLimitService = rateLimitService;
        this.properties = properties;
    }

    /**
     * Send a chat message across three transactional phases so the LLM call
     * (phase 2) never holds a database connection (B5).
     *
     * Phase 1 (read-only tx): load user, conversation, history, health profile.
     * Phase 2 (no tx): save user message, call LLM.
     * Phase 3 (write tx): save assistant message, update conversation.
     */
    public ChatResponse sendMessage(UUID userId, UUID conversationId, ChatRequest request) {
        // D-20: every message costs a provider call - cap per USER (not per IP, which
        // one attacker could rotate) before touching any state.
        rateLimitService.check("chat", userId.toString(),
                properties.getRateLimit().getChatPerUserPerHour(), 3600);

        // Phase 1: read-only transaction - load all context needed for the LLM call.
        ChatContext context = loadChatContext(userId, conversationId, request,
                parseSessionType(request.sessionType()));

        // Phase 2 (no transaction): save user message, then call LLM. The DB
        // connection is returned to the pool before the LLM call so it is not
        // held during potentially slow external network I/O (B5).
        Message userMessage = saveUserMessage(context, request);
        List<Message> historyWithUserMessage = new ArrayList<>(context.history());
        historyWithUserMessage.add(userMessage);

        String reply = orchestrator.handle(context.sessionType(), historyWithUserMessage,
                context.healthProfile(), List.of());

        // Phase 3: write transaction - save assistant message, update conversation.
        return saveAssistantMessage(context, userMessage, reply);
    }

    /**
     * Phase 1: read-only transaction. Loads user, conversation, bounded history,
     * and health profile. No writes, no external calls - returns quickly.
     */
    @Transactional(readOnly = true)
    ChatContext loadChatContext(UUID userId, UUID conversationId, ChatRequest request,
                                SessionType sessionType) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found."));

        Conversation conversation;
        if (conversationId != null) {
            conversation = requireOwned(userId, conversationId);
        } else {
            conversation = findOrCreateConversation(user, sessionType);
        }

        List<Message> history = new ArrayList<>(messageRepository
                .findTopByConversationIdOrderByCreatedAtDesc(conversation.getId(),
                        PageRequest.ofSize(MAX_HISTORY_LOAD))
        );
        Collections.reverse(history);

        HealthProfile latestProfile = healthProfileRepository
                .findFirstByUserIdOrderByVersionDesc(userId).orElse(null);

        return new ChatContext(conversation.getId(), sessionType, history, latestProfile, conversation);
    }

    /**
     * Phase 2a (short write transaction): persist the user message.
     */
    @Transactional
    Message saveUserMessage(ChatContext context, ChatRequest request) {
        Conversation conversation = conversationRepository.findById(context.conversationId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND",
                        "Conversation not found."));
        return messageRepository.save(
                new Message(conversation, MessageRole.user, sanitize(request.message()), MessageType.text));
    }

    /**
     * Phase 3 (write transaction): persist assistant message, update conversation.
     */
    @Transactional
    ChatResponse saveAssistantMessage(ChatContext context, Message userMessage, String reply) {
        Conversation conversation = conversationRepository.findById(context.conversationId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND",
                        "Conversation not found."));

        Message assistantMessage = messageRepository.save(
                new Message(conversation, MessageRole.assistant, reply, MessageType.text));
        conversation.setUpdatedAt(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC));
        conversation.setSessionType(context.sessionType());
        conversationRepository.save(conversation);

        return new ChatResponse(
                conversation.getId(),
                MessageResponse.from(userMessage),
                MessageResponse.from(assistantMessage),
                context.sessionType().name(),
                suggestedActions(context.sessionType()));
    }

    @Transactional(readOnly = true)
    public ConversationResponse getConversation(UUID userId, UUID conversationId,
                                                int page, int size) {
        Conversation conversation = requireOwned(userId, conversationId);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        Page<Message> messagePage = messageRepository
                .findByConversationIdOrderByCreatedAtAsc(conversationId,
                        org.springframework.data.domain.PageRequest.of(safePage, safeSize));
        List<MessageResponse> messages = messagePage.getContent().stream()
                .map(MessageResponse::from)
                .collect(Collectors.toList());
        return new ConversationResponse(
                conversation.getId(),
                conversation.getStatus().name(),
                conversation.getSessionType().name(),
                conversation.getStartedAt(),
                conversation.getUpdatedAt(),
                messages,
                (int) messagePage.getTotalElements(),
                messagePage.getTotalPages(),
                messagePage.getNumber(),
                messagePage.getSize());
    }

    @Transactional(readOnly = true)
    public Page<ConversationResponse> listConversations(UUID userId, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        Page<Conversation> conversationPage = conversationRepository
                .findByUserIdOrderByUpdatedAtDesc(userId,
                        org.springframework.data.domain.PageRequest.of(safePage, safeSize));
        List<ConversationResponse> responses = conversationPage.getContent().stream()
                .map(c -> new ConversationResponse(
                        c.getId(), c.getStatus().name(), c.getSessionType().name(),
                        c.getStartedAt(), c.getUpdatedAt(), List.of(),
                        0, 0, 0, 0))
                .collect(Collectors.toList());
        return new PageImpl<>(responses,
                org.springframework.data.domain.PageRequest.of(safePage, safeSize),
                conversationPage.getTotalElements());
    }

    private Conversation findOrCreateConversation(User user, SessionType sessionType) {
        Optional<Conversation> active = conversationRepository.findFirstByUserIdAndStatusInOrderByUpdatedAtDesc(
                user.getId(), List.of(ConversationStatus.active));
        return active.orElseGet(() -> {
            Conversation created = new Conversation(user, sessionType);
            created.setUpdatedAt(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC));
            return conversationRepository.save(created);
        });
    }

    private Conversation requireOwned(UUID userId, UUID conversationId) {
        return conversationRepository.findByIdAndUserId(conversationId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND",
                        "Conversation not found."));
    }

    private SessionType parseSessionType(String value) {
        if (value == null || value.isBlank()) {
            return SessionType.general;
        }
        try {
            return SessionType.valueOf(value);
        } catch (IllegalArgumentException e) {
            return SessionType.general;
        }
    }

    private String sanitize(String message) {
        String trimmed = message == null ? "" : message.trim();
        return trimmed.length() > 4000 ? trimmed.substring(0, 4000) : trimmed;
    }

    private List<ChatResponse.Action> suggestedActions(SessionType sessionType) {
        return switch (sessionType) {
            case welcome -> List.of(
                    new ChatResponse.Action("start_assessment", "Start an assessment",
                            Map.of("url", "/api/v1/assessments/start")));
            case recommendation -> List.of(
                    new ChatResponse.Action("view_recommendations", "View my recommendations",
                            Map.of()));
            default -> List.of();
        };
    }
}