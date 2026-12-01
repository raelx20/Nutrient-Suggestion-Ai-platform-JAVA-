package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.vitaledge.common.exception.GlobalExceptionHandler;
import com.vitaledge.domain.conversation.Conversation;
import com.vitaledge.domain.conversation.SessionType;
import com.vitaledge.domain.conversation.ConversationStatus;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.ConversationRepository;
import com.vitaledge.repository.UserRepository;
import com.vitaledge.web.dto.error.ErrorResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * D-16 regression tests: concurrency control.
 *
 * <p>V5 added {@code lock_version} columns and the entities carry {@code @Version}
 * (assessment_sessions, conversations). A stale second writer must fail with an
 * optimistic-locking exception instead of silently overwriting - and both that
 * exception and a constraint violation must map to HTTP 409 in the error contract,
 * never to a 500.</p>
 */
public class ConcurrencyControlTest extends BaseApiTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void staleSecondWriterGetsOptimisticLockingFailure() throws Exception {
        String email = newVerifiedUser();
        User user = userRepository.findByEmail(email).orElseThrow();
        Conversation created = conversationRepository.save(new Conversation(user, SessionType.welcome));

        // two independent reads of the same row (both at version 0)
        Conversation firstWriter = conversationRepository.findById(created.getId()).orElseThrow();
        Conversation secondWriter = conversationRepository.findById(created.getId()).orElseThrow();

        secondWriter.archive();
        conversationRepository.save(secondWriter); // version 0 -> 1

        firstWriter.setStatus(ConversationStatus.completed);
        assertThrows(OptimisticLockingFailureException.class,
                () -> conversationRepository.save(firstWriter),
                "@Version on conversations must reject a stale second writer (V5)");
    }

    @Test
    void optimisticLockFailureMapsTo409Envelope() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        ResponseEntity<ErrorResponse> response = handler.handleOptimisticLock(
                new ObjectOptimisticLockingFailureException(Conversation.class.getName(), "probe-id"),
                new MockHttpServletRequest());
        assertEquals(409, response.getStatusCode().value());
        assertEquals("https://api.vitaledge.local/probs/stale_resource", response.getBody().type().toString());
        assertEquals(409, response.getBody().status());
    }

    @Test
    void dataIntegrityViolationMapsTo409Envelope() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        ResponseEntity<ErrorResponse> response = handler.handleDataIntegrityConflict(
                new DataIntegrityViolationException("ux_products_sku"),
                new MockHttpServletRequest());
        assertEquals(409, response.getStatusCode().value());
        assertEquals("https://api.vitaledge.local/probs/resource_conflict", response.getBody().type().toString());
        assertEquals(409, response.getBody().status());
    }
}
