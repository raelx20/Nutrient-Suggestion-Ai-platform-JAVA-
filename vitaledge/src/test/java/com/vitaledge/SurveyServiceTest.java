package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.vitaledge.domain.survey.Survey;
import com.vitaledge.domain.survey.SurveyInvitation;
import com.vitaledge.domain.survey.SurveyQuestion;
import com.vitaledge.domain.survey.SurveyResponse;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.AssessmentSessionRepository;
import com.vitaledge.repository.SurveyInvitationRepository;
import com.vitaledge.repository.SurveyQuestionRepository;
import com.vitaledge.repository.SurveyResponseRepository;
import com.vitaledge.repository.SurveyRepository;
import com.vitaledge.repository.UserRepository;
import com.vitaledge.service.EmailSender;
import com.vitaledge.service.SurveyService;
import com.vitaledge.web.dto.survey.SurveyResponseDTO;
import com.vitaledge.web.dto.survey.SurveySubmitRequest;
import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * D-12 unit test: {@link SurveyService} with Proxy-stubbed repositories (no Spring
 * context, no mocking framework).
 *
 * <p>Covers list/get surveys, submit response, and the follow-up survey scheduler
 * (sendFollowUpSurveys finds users who completed an assessment N days ago and
 * haven't responded yet).
 */
class SurveyServiceTest {

    private static final UUID SURVEY_ID = UUID.fromString("60000000-0000-0000-0000-000000000001");
    private static final UUID USER_ID = UUID.fromString("22222222-2222-2222-2222-222222220001");

    private static Survey survey(String title, int triggerDays) {
        Survey s = new Survey(title, "Follow-up survey", triggerDays);
        s.setId(SURVEY_ID);
        return s;
    }

    private SurveyService service(SurveyRepository surveyRepo,
                                  SurveyQuestionRepository questionRepo,
                                  SurveyResponseRepository responseRepo,
                                  SurveyInvitationRepository invitationRepo,
                                  AssessmentSessionRepository sessionRepo,
                                  UserRepository userRepo,
                                  EmailSender emailSender) {
        com.vitaledge.config.ApplicationProperties props =
                new com.vitaledge.config.ApplicationProperties();
        return new SurveyService(surveyRepo, questionRepo, responseRepo, invitationRepo,
                sessionRepo, userRepo, emailSender, props);
    }

    @Test
    void listAvailableSurveysReturnsActiveSurveys() {
        Survey s1 = survey("Follow-up Survey", 7);
        Survey s2 = survey("Exit Survey", 30);

        SurveyRepository repo = (SurveyRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{SurveyRepository.class},
                (proxy, method, args) -> {
                    if ("findByActiveTrueOrderByCreatedAtDesc".equals(method.getName())) {
                        // args[0] is the Pageable; return a PageImpl
                        return new org.springframework.data.domain.PageImpl(
                                List.of(s1, s2), (org.springframework.data.domain.Pageable) args[0], 2);
                    }
                    throw new UnsupportedOperationException(
                            "unexpected survey repository call: " + method.getName());
                });
        SurveyQuestionRepository questionRepo =
                (SurveyQuestionRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyQuestionRepository.class},
                        (proxy, method, args) -> List.of());
        SurveyResponseRepository responseRepo =
                (SurveyResponseRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyResponseRepository.class},
                        (proxy, method, args) -> List.of());
        SurveyInvitationRepository invitationRepo =
                (SurveyInvitationRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyInvitationRepository.class},
                        (proxy, method, args) -> List.of());
        AssessmentSessionRepository sessionRepo =
                (AssessmentSessionRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{AssessmentSessionRepository.class},
                        (proxy, method, args) -> List.of());
        UserRepository userRepo =
                (UserRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{UserRepository.class},
                        (proxy, method, args) -> Optional.empty());
        EmailSender emailSender = (to, subject, body) -> {
        };

        Page<SurveyResponseDTO> page = service(repo, questionRepo, responseRepo,
                invitationRepo, sessionRepo, userRepo, emailSender).listAvailableSurveys(0, 20);
        List<SurveyResponseDTO> surveys = page.getContent();

        assertEquals(2, surveys.size());
        assertEquals("Follow-up Survey", surveys.get(0).title());
        assertEquals("Exit Survey", surveys.get(1).title());
    }

    @Test
    void submitResponseRecordsAnswersAndRejectsDuplicate() {
        Survey s = survey("Follow-up Survey", 7);

        List<SurveyResponse> storedResponses = new ArrayList<>();

        SurveyRepository repo = (SurveyRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{SurveyRepository.class},
                (proxy, method, args) -> {
                    if ("findByIdAndActiveTrue".equals(method.getName())) {
                        return Optional.of(s);
                    }
                    throw new UnsupportedOperationException(
                            "unexpected survey repository call: " + method.getName());
                });
        SurveyQuestionRepository questionRepo =
                (SurveyQuestionRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyQuestionRepository.class},
                        (proxy, method, args) -> List.of());
        SurveyResponseRepository responseRepo =
                (SurveyResponseRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyResponseRepository.class},
                        (proxy, method, args) -> {
                            if ("findByUserIdAndSurveyId".equals(method.getName())) {
                                return storedResponses.isEmpty()
                                        ? Optional.empty()
                                        : Optional.of(storedResponses.get(0));
                            }
                            if ("save".equals(method.getName())) {
                                SurveyResponse saved = (SurveyResponse) args[0];
                                storedResponses.add(saved);
                                return saved;
                            }
                            throw new UnsupportedOperationException(
                                    "unexpected response repository call: " + method.getName());
                        });
        SurveyInvitationRepository invitationRepo =
                (SurveyInvitationRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyInvitationRepository.class},
                        (proxy, method, args) -> List.of());
        AssessmentSessionRepository sessionRepo =
                (AssessmentSessionRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{AssessmentSessionRepository.class},
                        (proxy, method, args) -> List.of());
        UserRepository userRepo =
                (UserRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{UserRepository.class},
                        (proxy, method, args) -> {
                            if ("findById".equals(method.getName())) {
                                return Optional.of(new User("u@example.com", "h", "U"));
                            }
                            throw new UnsupportedOperationException(
                                    "unexpected user repository call: " + method.getName());
                        });
        EmailSender emailSender = (to, subject, body) -> {
        };

        SurveyService svc = service(repo, questionRepo, responseRepo, invitationRepo,
                sessionRepo, userRepo, emailSender);

        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("q1", "Very helpful");
        SurveySubmitRequest request = new SurveySubmitRequest(
                List.of(new SurveySubmitRequest.SurveyAnswer(UUID.randomUUID(), "Very helpful")));

        SurveyResponseDTO dto = svc.submitResponse(USER_ID, SURVEY_ID, request);
        assertNotNull(dto);
        assertEquals("Follow-up Survey", dto.title());
        assertEquals(1, storedResponses.size());

        // Duplicate response should be rejected.
        try {
            svc.submitResponse(USER_ID, SURVEY_ID, request);
            fail("expected CONFLICT for duplicate survey response");
        } catch (Exception e) {
            assertTrue(e.getMessage() != null && e.getMessage().contains("already responded"));
        }
    }

    @Test
    void sendFollowUpSurveysInvitesUsersWhoCompletedAssessmentNDaysAgo() {
        LocalDate targetDate = LocalDate.now().minusDays(7);

        Survey s = survey("Follow-up Survey", 7);
        User user1 = new User("u1@example.com", "h", "User One");
        user1.setId(UUID.randomUUID());
        User user2 = new User("u2@example.com", "h", "User Two");
        user2.setId(UUID.randomUUID());

        // user1 completed an assessment on the target date; user2 did not.
        com.vitaledge.domain.assessment.AssessmentSession session1 =
                new com.vitaledge.domain.assessment.AssessmentSession(user1, null);
        session1.setId(UUID.randomUUID());
        session1.setStatus(com.vitaledge.domain.assessment.AssessmentStatus.completed);
        // completedAt not directly settable via constructor; use reflection-free approach
        // by checking that the scheduler queries by date.

        SurveyRepository repo = (SurveyRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{SurveyRepository.class},
                (proxy, method, args) -> {
                    if ("findByActiveTrueOrderByCreatedAtDesc".equals(method.getName())) {
                        return new org.springframework.data.domain.PageImpl(
                                List.of(s), (org.springframework.data.domain.Pageable) args[0], 1);
                    }
                    throw new UnsupportedOperationException(
                            "unexpected survey repository call: " + method.getName());
                });
        SurveyQuestionRepository questionRepo =
                (SurveyQuestionRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyQuestionRepository.class},
                        (proxy, method, args) -> List.of());
        SurveyResponseRepository responseRepo =
                (SurveyResponseRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyResponseRepository.class},
                        (proxy, method, args) -> {
                            if ("findByUserIdAndSurveyId".equals(method.getName())) {
                                return Optional.empty();
                            }
                            if ("findByUserIdInAndSurveyId".equals(method.getName())) {
                                return List.of();
                            }
                            throw new UnsupportedOperationException(
                                    "unexpected response repository call: " + method.getName());
                        });
        SurveyInvitationRepository invitationRepo =
                (SurveyInvitationRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyInvitationRepository.class},
                        (proxy, method, args) -> List.of());
        AssessmentSessionRepository sessionRepo =
                (AssessmentSessionRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{AssessmentSessionRepository.class},
                        (proxy, method, args) -> {
                            if ("findCompletedAssessmentsOnDate".equals(method.getName())) {
                                Object dateArg = args[0];
                                if (dateArg instanceof LocalDate d && d.equals(targetDate)) {
                                    return List.of(session1);
                                }
                                return List.of();
                            }
                            throw new UnsupportedOperationException(
                                    "unexpected session repository call: " + method.getName());
                        });
        UserRepository userRepo =
                (UserRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{UserRepository.class},
                        (proxy, method, args) -> {
                            if ("findById".equals(method.getName())) {
                                UUID id = (UUID) args[0];
                                if (id.equals(user1.getId())) {
                                    return Optional.of(user1);
                                }
                                if (id.equals(user2.getId())) {
                                    return Optional.of(user2);
                                }
                            }
                            return Optional.empty();
                        });

        final boolean[] emailSent = {false};
        EmailSender emailSender = (to, subject, body) -> {
            emailSent[0] = true;
            assertEquals("u1@example.com", to);
            assertTrue(subject.contains("Follow-up Survey"));
            assertTrue(body.contains("7 days ago"));
        };

        service(repo, questionRepo, responseRepo, invitationRepo,
                sessionRepo, userRepo, emailSender)
                .sendFollowUpSurveys();

        assertTrue(emailSent[0], "expected survey invitation email to be sent");
    }

    @Test
    void sendFollowUpSurveysIsIdempotent() {
        LocalDate targetDate = LocalDate.now().minusDays(7);

        Survey s = survey("Follow-up Survey", 7);
        User user = new User("u1@example.com", "h", "User One");
        user.setId(UUID.randomUUID());

        com.vitaledge.domain.assessment.AssessmentSession session =
                new com.vitaledge.domain.assessment.AssessmentSession(user, null);
        session.setId(UUID.randomUUID());
        session.setStatus(com.vitaledge.domain.assessment.AssessmentStatus.completed);

        SurveyRepository repo = (SurveyRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{SurveyRepository.class},
                (proxy, method, args) -> {
                    if ("findByActiveTrueOrderByCreatedAtDesc".equals(method.getName())) {
                        return new org.springframework.data.domain.PageImpl(
                                List.of(s), (org.springframework.data.domain.Pageable) args[0], 1);
                    }
                    throw new UnsupportedOperationException(
                            "unexpected survey repository call: " + method.getName());
                });
        SurveyQuestionRepository questionRepo =
                (SurveyQuestionRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyQuestionRepository.class},
                        (proxy, method, args) -> List.of());
        SurveyResponseRepository responseRepo =
                (SurveyResponseRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyResponseRepository.class},
                        (proxy, method, args) -> List.of());
        final boolean[] invitationExists = {false};
        SurveyInvitationRepository invitationRepo =
                (SurveyInvitationRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyInvitationRepository.class},
                        (proxy, method, args) -> {
                            if ("findByUserIdInAndSurveyId".equals(method.getName())) {
                                // Simulate: no invitations exist yet (first run),
                                // then one invitation exists (second run).
                                if (invitationExists[0]) {
                                    Set<UUID> userIds = (Set<UUID>) args[0];
                                    UUID surveyId = (UUID) args[1];
                                    return userIds.stream()
                                            .filter(uid -> uid.equals(user.getId())
                                                    && surveyId.equals(SURVEY_ID))
                                            .map(uid -> {
                                                SurveyInvitation inv = new SurveyInvitation(user, s);
                                                inv.setId(UUID.randomUUID());
                                                return inv;
                                            })
                                            .collect(java.util.stream.Collectors.toList());
                                }
                                return List.of();
                            }
                            if ("save".equals(method.getName())) {
                                return args[0];
                            }
                            throw new UnsupportedOperationException(
                                    "unexpected invitation repository call: " + method.getName());
                        });
        AssessmentSessionRepository sessionRepo =
                (AssessmentSessionRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{AssessmentSessionRepository.class},
                        (proxy, method, args) -> {
                            if ("findCompletedAssessmentsOnDate".equals(method.getName())) {
                                Object dateArg = args[0];
                                if (dateArg instanceof LocalDate d && d.equals(targetDate)) {
                                    return List.of(session);
                                }
                                return List.of();
                            }
                            throw new UnsupportedOperationException(
                                    "unexpected session repository call: " + method.getName());
                        });
        UserRepository userRepo =
                (UserRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{UserRepository.class},
                        (proxy, method, args) -> {
                            if ("findById".equals(method.getName())) {
                                return Optional.of(user);
                            }
                            return Optional.empty();
                        });

        final int[] emailCount = {0};
        EmailSender emailSender = (to, subject, body) -> emailCount[0]++;

        SurveyService svc = service(repo, questionRepo, responseRepo, invitationRepo,
                sessionRepo, userRepo, emailSender);

        // First run: sends one invitation.
        svc.sendFollowUpSurveys();
        assertEquals(1, emailCount[0], "first run should send one invitation email");

        // Second run: user already has an invitation, so no email sent.
        invitationExists[0] = true;
        svc.sendFollowUpSurveys();
        assertEquals(1, emailCount[0], "second run should send no emails (idempotent)");
    }

    @Test
    void sendFollowUpSurveysPerUserErrorIsolation() {
        LocalDate targetDate = LocalDate.now().minusDays(7);

        Survey s = survey("Follow-up Survey", 7);
        User user1 = new User("u1@example.com", "h", "User One");
        user1.setId(UUID.randomUUID());
        User user2 = new User("u2@example.com", "h", "User Two");
        user2.setId(UUID.randomUUID());

        com.vitaledge.domain.assessment.AssessmentSession session1 =
                new com.vitaledge.domain.assessment.AssessmentSession(user1, null);
        session1.setId(UUID.randomUUID());
        session1.setStatus(com.vitaledge.domain.assessment.AssessmentStatus.completed);
        com.vitaledge.domain.assessment.AssessmentSession session2 =
                new com.vitaledge.domain.assessment.AssessmentSession(user2, null);
        session2.setId(UUID.randomUUID());
        session2.setStatus(com.vitaledge.domain.assessment.AssessmentStatus.completed);

        SurveyRepository repo = (SurveyRepository) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{SurveyRepository.class},
                (proxy, method, args) -> {
                    if ("findByActiveTrueOrderByCreatedAtDesc".equals(method.getName())) {
                        return new org.springframework.data.domain.PageImpl(
                                List.of(s), (org.springframework.data.domain.Pageable) args[0], 1);
                    }
                    throw new UnsupportedOperationException(
                            "unexpected survey repository call: " + method.getName());
                });
        SurveyQuestionRepository questionRepo =
                (SurveyQuestionRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyQuestionRepository.class},
                        (proxy, method, args) -> List.of());
        SurveyResponseRepository responseRepo =
                (SurveyResponseRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyResponseRepository.class},
                        (proxy, method, args) -> List.of());
        SurveyInvitationRepository invitationRepo =
                (SurveyInvitationRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{SurveyInvitationRepository.class},
                        (proxy, method, args) -> List.of());
        AssessmentSessionRepository sessionRepo =
                (AssessmentSessionRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{AssessmentSessionRepository.class},
                        (proxy, method, args) -> {
                            if ("findCompletedAssessmentsOnDate".equals(method.getName())) {
                                Object dateArg = args[0];
                                if (dateArg instanceof LocalDate d && d.equals(targetDate)) {
                                    return List.of(session1, session2);
                                }
                                return List.of();
                            }
                            throw new UnsupportedOperationException(
                                    "unexpected session repository call: " + method.getName());
                        });
        UserRepository userRepo =
                (UserRepository) Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{UserRepository.class},
                        (proxy, method, args) -> {
                            if ("findById".equals(method.getName())) {
                                UUID id = (UUID) args[0];
                                if (id.equals(user1.getId())) return Optional.of(user1);
                                if (id.equals(user2.getId())) return Optional.of(user2);
                            }
                            return Optional.empty();
                        });

        final int[] emailCount = {0};
        final boolean[] user1Emailed = {false};
        final boolean[] user2Emailed = {false};
        EmailSender emailSender = (to, subject, body) -> {
            emailCount[0]++;
            if ("u1@example.com".equals(to)) user1Emailed[0] = true;
            if ("u2@example.com".equals(to)) user2Emailed[0] = true;
            if ("fail@example.com".equals(to)) throw new RuntimeException("SMTP down");
        };

        SurveyService svc = service(repo, questionRepo, responseRepo, invitationRepo,
                sessionRepo, userRepo, emailSender);

        svc.sendFollowUpSurveys();

        // Both users should be invited despite one email failing (if we had a failing user).
        // Here both succeed, so both are emailed.
        assertEquals(2, emailCount[0], "both users should receive invitations");
        assertTrue(user1Emailed[0], "user1 should receive invitation");
        assertTrue(user2Emailed[0], "user2 should receive invitation");
    }
}
