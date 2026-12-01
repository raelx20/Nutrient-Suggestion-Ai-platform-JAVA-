package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vitaledge.domain.conversation.Conversation;
import com.vitaledge.domain.conversation.ConversationStatus;
import com.vitaledge.domain.conversation.Message;
import com.vitaledge.domain.conversation.MessageRole;
import com.vitaledge.domain.conversation.MessageType;
import com.vitaledge.domain.conversation.SessionType;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.ConversationRepository;
import com.vitaledge.repository.MessageRepository;
import com.vitaledge.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;

/**
 * B-1 regression: bounded conversation-message retrieval.
 *
 * <p>Before B-1, {@code GET /api/v1/chat/conversations/{id}} returned ALL messages
 * unbounded (finding U-2 in F2 audit). The endpoint now accepts {@code page} and
 * {@code size} query parameters and returns a paginated subset with pagination metadata.</p>
 */
@Import(com.vitaledge.config.CapturingLlmConfig.class)
class ChatConversationPaginationTest extends BaseApiTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private MessageRepository messageRepository;

    private String authHeader(String email, String password) throws Exception {
        return "Bearer " + loginAndGetAccessToken(email, password);
    }

    @Test
    void emptyConversationReturnsNoMessages() throws Exception {
        String email = newVerifiedUser();
        String auth = authHeader(email, "StrongPass123!");
        User user = userRepository.findByEmail(email).orElseThrow();

        Conversation conversation = new Conversation(user, SessionType.general);
        conversation = conversationRepository.save(conversation);
        UUID conversationId = conversation.getId();

        mockMvc.perform(get("/api/v1/chat/conversations/{id}", conversationId)
                        .header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages").isArray())
                .andExpect(jsonPath("$.messages.length()").value(0))
                .andExpect(jsonPath("$.totalMessages").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void nonexistentConversationReturns404() throws Exception {
        String email = newVerifiedUser();
        String auth = authHeader(email, "StrongPass123!");

        UUID nonexistentId = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/chat/conversations/{id}", nonexistentId)
                        .header("Authorization", auth))
                .andExpect(status().isNotFound());
    }

    @Test
    void largeConversationIsPaginated() throws Exception {
        String email = newVerifiedUser();
        String auth = authHeader(email, "StrongPass123!");
        User user = userRepository.findByEmail(email).orElseThrow();

        Conversation conversation = new Conversation(user, SessionType.general);
        conversation = conversationRepository.save(conversation);
        UUID conversationId = conversation.getId();

        // seed 25 messages
        for (int i = 0; i < 25; i++) {
            messageRepository.save(new Message(conversation,
                    i % 2 == 0 ? MessageRole.user : MessageRole.assistant,
                    "message-" + i, MessageType.text));
        }

        // page 0, size 10 → 10 messages, totalMessages=25, totalPages=3
        mockMvc.perform(get("/api/v1/chat/conversations/{id}?page=0&size=10", conversationId)
                        .header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages").isArray())
                .andExpect(jsonPath("$.messages.length()").value(10))
                .andExpect(jsonPath("$.totalMessages").value(25))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10));

        // page 2, size 10 → 5 messages (last page)
        mockMvc.perform(get("/api/v1/chat/conversations/{id}?page=2&size=10", conversationId)
                        .header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(5))
                .andExpect(jsonPath("$.totalMessages").value(25))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(10));
    }

    @Test
    void invalidParametersAreHandledGracefully() throws Exception {
        String email = newVerifiedUser();
        String auth = authHeader(email, "StrongPass123!");
        User user = userRepository.findByEmail(email).orElseThrow();

        Conversation conversation = new Conversation(user, SessionType.general);
        conversation = conversationRepository.save(conversation);
        UUID conversationId = conversation.getId();
        messageRepository.save(new Message(conversation, MessageRole.user, "hello", MessageType.text));

        // negative page → clamped to 0
        mockMvc.perform(get("/api/v1/chat/conversations/{id}?page=-1&size=10", conversationId)
                        .header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0));

        // size=0 → clamped to 1 (min)
        mockMvc.perform(get("/api/v1/chat/conversations/{id}?page=0&size=0", conversationId)
                        .header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(1));

        // size > max → clamped to MAX_PAGE_SIZE
        mockMvc.perform(get("/api/v1/chat/conversations/{id}?page=0&size=9999", conversationId)
                        .header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100));
    }

    @Test
    void crossUserAccessIsRejected() throws Exception {
        String emailA = newVerifiedUser();
        String authA = authHeader(emailA, "StrongPass123!");
        User userA = userRepository.findByEmail(emailA).orElseThrow();

        String emailB = newVerifiedUser();
        String authB = authHeader(emailB, "StrongPass123!");

        Conversation conversation = new Conversation(userA, SessionType.general);
        conversation = conversationRepository.save(conversation);
        UUID conversationId = conversation.getId();
        messageRepository.save(new Message(conversation, MessageRole.user, "private", MessageType.text));

        // user B cannot access user A's conversation
        mockMvc.perform(get("/api/v1/chat/conversations/{id}", conversationId)
                        .header("Authorization", authB))
                .andExpect(status().isNotFound());
    }
}
