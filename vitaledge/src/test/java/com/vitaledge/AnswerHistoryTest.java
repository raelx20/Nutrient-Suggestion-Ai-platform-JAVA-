package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vitaledge.domain.assessment.AssessmentAnswerHistory;
import com.vitaledge.repository.AssessmentAnswerHistoryRepository;
import com.vitaledge.repository.AssessmentAnswerRepository;
import com.vitaledge.repository.AssessmentSessionRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * D-14 regression: answer history + questionnaire version snapshot (V9).
 *
 * <p>Answers used to be upserted in place (previous value silently destroyed) and
 * sessions never recorded which questionnaire version they were answered against.
 * Now every changed value is archived with the session's version snapshot, and an
 * identical resubmission is an idempotent no-op that writes no history row.</p>
 */
@SuppressWarnings("deprecation")
class AnswerHistoryTest extends BaseApiTest {

    private static final UUID WEIGHT_QUESTION =
            UUID.fromString("31000000-0000-0000-0000-000000000003");

    @Autowired
    private AssessmentAnswerHistoryRepository historyRepository;

    @Autowired
    private AssessmentAnswerRepository answerRepository;

    @Autowired
    private AssessmentSessionRepository sessionRepository;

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

    private void submitWeight(String auth, String id, int kg) throws Exception {
        mockMvc.perform(post("/api/v1/assessments/{id}/answers", id)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers":[{"questionId":"%s","value":%d}]}
                                """.formatted(WEIGHT_QUESTION, kg)))
                .andExpect(status().isOk());
    }

    @Test
    void startSnapshotsQuestionnaireVersion() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        var session = sessionRepository.findById(UUID.fromString(id)).orElseThrow();
        assertEquals(1, session.getQuestionnaireVersion(),
                "start() must snapshot questionnaires.version (seeded = 1)");
    }

    @Test
    void changedAnswerArchivesTheSupersededValue() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        submitWeight(auth, id, 70);
        submitWeight(auth, id, 80);

        UUID assessmentId = UUID.fromString(id);
        List<AssessmentAnswerHistory> history =
                historyRepository.findByAssessmentIdAndQuestionIdOrderBySupersededAtDesc(
                        assessmentId, WEIGHT_QUESTION);
        assertEquals(1, history.size(), "the edit must archive exactly the previous value");
        AssessmentAnswerHistory row = history.get(0);
        assertEquals("70", String.valueOf(row.getAnswerValue()), "history must hold the OLD value");
        assertEquals(1, row.getQuestionnaireVersion(),
                "archive rows must carry the session's questionnaire version snapshot");
        assertNotNull(row.getSupersededAt(), "superseded_at must be set");

        // the live row now holds the new value
        var current = answerRepository.findByAssessmentIdAndQuestionId(assessmentId, WEIGHT_QUESTION)
                .orElseThrow();
        assertEquals("80", String.valueOf(current.getAnswerValue()));
    }

    @Test
    void identicalResubmissionIsIdempotentAndWritesNoHistory() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        submitWeight(auth, id, 70);
        submitWeight(auth, id, 70); // replay of the same value

        UUID assessmentId = UUID.fromString(id);
        assertTrue(historyRepository
                .findByAssessmentIdAndQuestionIdOrderBySupersededAtDesc(assessmentId, WEIGHT_QUESTION)
                .isEmpty(), "an identical replay must NOT create a history row (idempotent)");
        assertEquals(1, answerRepository.countByAssessmentId(assessmentId),
                "replay must not duplicate the answer row");
    }

    @Test
    void multipleEditsProduceOneRowPerSupersession() throws Exception {
        String auth = authHeader();
        String id = start(auth);

        submitWeight(auth, id, 70);
        submitWeight(auth, id, 80);
        submitWeight(auth, id, 90);

        List<AssessmentAnswerHistory> history = historyRepository
                .findByAssessmentIdAndQuestionIdOrderBySupersededAtDesc(
                        UUID.fromString(id), WEIGHT_QUESTION);
        assertEquals(2, history.size(), "70->80 and 80->90 = two archived predecessors");
        // newest first: 80 archived last (before 90 overwrote it)
        assertEquals("80", String.valueOf(history.get(0).getAnswerValue()));
        assertEquals("70", String.valueOf(history.get(1).getAnswerValue()));
    }
}
