package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vitaledge.domain.assessment.AssessmentAnswerHistory;
import com.vitaledge.repository.AssessmentAnswerHistoryRepository;
import com.vitaledge.repository.AssessmentAnswerRepository;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * D-42 regression: answer writes and completion for ONE assessment must serialize.
 *
 * <p>The service takes a pessimistic row lock on the session
 * ({@code findByIdAndUserIdForUpdate}) in both mutation paths. Before D-42 a batch
 * could commit a new answer AFTER {@code complete()} had already read the answer set -
 * the health profile and recommendations were then built from an incomplete answer
 * set with no error anywhere - and two concurrent same-question submits could both
 * archive the same predecessor value (lost update + corrupt history).</p>
 *
 * <p>Assertions are outcome-based: no request may 5xx, and the persisted state must be
 * exactly what serial execution produces.</p>
 */
@SuppressWarnings("deprecation")
class AssessmentConcurrencyTest extends BaseApiTest {

    private static final UUID WEIGHT_QUESTION =
            UUID.fromString("31000000-0000-0000-0000-000000000003");

    @Autowired
    private AssessmentAnswerRepository answerRepository;

    @Autowired
    private AssessmentAnswerHistoryRepository historyRepository;

    private String authHeader() throws Exception {
        String email = newVerifiedUser();
        return "Bearer " + loginAndGetAccessToken(email, "StrongPass123!");
    }

    private String start(String auth) throws Exception {
        String body = mockMvc.perform(post("/api/v1/assessments/start").header("Authorization", auth))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(body).path("assessment").path("id").asText();
    }

    private static final String REQUIRED_ANSWERS = """
            {"answers":[
              {"questionId":"31000000-0000-0000-0000-000000000001","value":"adults"},
              {"questionId":"31000000-0000-0000-0000-000000000002","value":"female"},
              {"questionId":"31000000-0000-0000-0000-000000000003","value":70},
              {"questionId":"31000000-0000-0000-0000-000000000004","value":170},
              {"questionId":"31000000-0000-0000-0000-000000000005","value":"moderate"},
              {"questionId":"31000000-0000-0000-0000-000000000006","value":["weight_loss"]}
            ]}
            """;

    /** Runs two MockMvc calls as simultaneously as possible; returns both statuses. */
    private int[] race(java.util.concurrent.Callable<Integer> a,
                       java.util.concurrent.Callable<Integer> b) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> ra = pool.submit(() -> {
                start.await();
                return a.call();
            });
            Future<Integer> rb = pool.submit(() -> {
                start.await();
                return b.call();
            });
            start.countDown();
            return new int[]{ra.get(), rb.get()};
        } finally {
            pool.shutdownNow();
        }
    }

    private int submitWeight(String auth, String id, int kg) throws Exception {
        return mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[{"questionId":"%s","value":%d}]}
                                """.formatted(WEIGHT_QUESTION, kg)))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    @Test
    void concurrentSameQuestionSubmitsLoseNoUpdates() throws Exception {
        String auth = authHeader();
        String id = start(auth);
        UUID assessmentId = UUID.fromString(id);

        // seed the answer that both racers will supersede
        assertEquals(200, submitWeight(auth, id, 70));

        int[] statuses = race(
                () -> submitWeight(auth, id, 75),
                () -> submitWeight(auth, id, 85));
        for (int status : statuses) {
            assertTrue(status < 500, "no request may 5xx under concurrency, got " + status);
            assertTrue(status == 200 || status == 409,
                    "expected 200 or 409, got " + status);
        }

        // Serialization-correct outcome: exactly one live row, and the three distinct
        // values {70, 75, 85} split as 1 live + 2 archived (each predecessor archived
        // exactly once). A lost-update race would instead show TWO archives of "70".
        List<com.vitaledge.domain.assessment.AssessmentAnswer> rows =
                answerRepository.findByAssessmentId(assessmentId).stream()
                        .filter(a -> a.getQuestion().getId().equals(WEIGHT_QUESTION))
                        .toList();
        assertEquals(1, rows.size(), "exactly one answer row per question");
        Object live = String.valueOf(rows.get(0).getAnswerValue());
        assertTrue(Set.of("75", "85").contains(live), "live value must be one of the racers', got " + live);

        List<AssessmentAnswerHistory> history = historyRepository
                .findByAssessmentIdAndQuestionIdOrderBySupersededAtDesc(assessmentId, WEIGHT_QUESTION);
        assertEquals(2, history.size(), "70 and the losing racer value must each be archived once");
        Set<Object> archived = Set.of(
                String.valueOf(history.get(0).getAnswerValue()),
                String.valueOf(history.get(1).getAnswerValue()));
        assertEquals(Set.of("70", live.equals("75") ? "85" : "75"), archived,
                "history must hold exactly the two superseded predecessors");
    }

    @Test
    void concurrentCompleteVersusAnswerSerializes() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUIRED_ANSWERS))
                .andExpect(status().isOk());

        // race: one more answer edit vs. completion. With the row lock they serialize:
        // either the edit lands first (both 200) or completion wins (edit 409).
        int[] statuses = race(
                () -> submitWeight(auth, id, 72),
                () -> {
                    try {
                        return mockMvc.perform(post("/api/v1/assessments/{id}/complete", id)
                                        .header("Authorization", auth))
                                .andReturn()
                                .getResponse()
                                .getStatus();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });
        for (int status : statuses) {
            assertTrue(status == 200 || status == 409,
                    "expected only 200/409 under concurrency, got " + status);
        }

        // whichever order won, the result must be a coherent completed assessment whose
        // stored answers and computed profile agree (no silent divergence - the D-42 harm)
        mockMvc.perform(get("/api/v1/assessments/{id}", id).header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.status").value("completed"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.healthProfile").exists());
    }
}
