package com.vitaledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vitaledge.domain.conversation.Counsellor;
import com.vitaledge.domain.conversation.UserCounsellorAssignment;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.CounsellorRepository;
import com.vitaledge.repository.UserCounsellorAssignmentRepository;
import com.vitaledge.repository.UserRepository;
import com.vitaledge.service.CounsellorService;
import com.vitaledge.web.dto.counsellor.CounsellorRequest;
import com.vitaledge.web.dto.counsellor.CounsellorResponse;
import java.lang.reflect.Proxy;
import java.util.List;
import org.springframework.data.domain.Page;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * D-23 unit test: {@link CounsellorService} with Proxy-stubbed repositories (no Spring
 * context, no mocking framework).
 *
 * <p>Covers list/get/create/update/deactivate and the consumer-facing
 * {@code findAssignedCounsellorForUser} that wires {@code counsellorRecommended} to a
 * real counsellor contact.
 */
class CounsellorServiceTest {

    private static final UUID CONSUMER_ID = UUID.fromString("22222222-2222-2222-2222-222222220001");
    private static final UUID COUNSELLOR_USER_ID = UUID.fromString("33333333-3333-3333-3333-333333330001");
    private static final UUID COUNSELLOR_ID = UUID.fromString("44444444-4444-4444-4444-444444440001");

    private static Counsellor counsellor(String specialty, String qualification, String phone,
                                         boolean active) {
        Counsellor c = new Counsellor(new User("c@example.com", "x", "Counsellor"),
                specialty, qualification);
        c.setId(COUNSELLOR_ID);
        c.getUser().setId(COUNSELLOR_USER_ID);
        c.setPhone(phone);
        c.setActive(active);
        return c;
    }

    private static UserRepository userRepo(User foundUser) {
        return (UserRepository) Proxy.newProxyInstance(
                CounsellorServiceTest.class.getClassLoader(),
                new Class<?>[]{UserRepository.class},
                (proxy, method, args) -> {
                    if ("findById".equals(method.getName())) {
                        return Optional.of(foundUser);
                    }
                    throw new UnsupportedOperationException(
                            "unexpected user repository call: " + method.getName());
                });
    }

    private static CounsellorService service(CounsellorRepository counsellorRepo,
                                             UserCounsellorAssignmentRepository assignmentRepo,
                                             UserRepository userRepo) {
        return new CounsellorService(counsellorRepo, assignmentRepo, userRepo);
    }

    @Test
    void listActiveCounsellorsReturnsOnlyActiveOrderedBySpecialty() {
        Counsellor heart = counsellor("Heart Health", "RD", "+1-555-0101", true);
        Counsellor diabetes = counsellor("Diabetes", "RD", "+1-555-0100", true);

        CounsellorRepository repo = (CounsellorRepository) Proxy.newProxyInstance(
                CounsellorServiceTest.class.getClassLoader(),
                new Class<?>[]{CounsellorRepository.class},
                (proxy, method, args) -> {
                    if ("findByActiveTrueOrderBySpecialtyAsc".equals(method.getName())) {
                        // Repository contract: only active counsellors are returned,
                        // ordered by specialty ascending.
                        return new org.springframework.data.domain.PageImpl(                                List.of(diabetes, heart), (org.springframework.data.domain.Pageable) args[0], 2);
                    }
                    throw new UnsupportedOperationException(
                            "unexpected counsellor repository call: " + method.getName());
                });
        UserCounsellorAssignmentRepository assignmentRepo =
                (UserCounsellorAssignmentRepository) Proxy.newProxyInstance(
                        CounsellorServiceTest.class.getClassLoader(),
                        new Class<?>[]{UserCounsellorAssignmentRepository.class},
                        (proxy, method, args) -> List.of());

        Page<CounsellorResponse> page = service(repo, assignmentRepo, userRepo(null))
                .listActiveCounsellors(0, 20);
        List<CounsellorResponse> list = page.getContent();

        assertEquals(2, list.size());
        assertEquals("Diabetes", list.get(0).specialty());
        assertEquals("Heart Health", list.get(1).specialty());
        assertTrue(list.stream().allMatch(CounsellorResponse::active));
    }

    @Test
    void createGetUpdateDeactivateFlow() {
        Counsellor existing = counsellor("Diabetes", "RD", "+1-555-0100", true);

        CounsellorRepository repo = (CounsellorRepository) Proxy.newProxyInstance(
                CounsellorServiceTest.class.getClassLoader(),
                new Class<?>[]{CounsellorRepository.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("findByIdAndActiveTrue".equals(name)) {
                        return Optional.of(existing);
                    }
                    if ("save".equals(name)) {
                        Counsellor saved = (Counsellor) args[0];
                        saved.setId(COUNSELLOR_ID);
                        return saved;
                    }
                    throw new UnsupportedOperationException(
                            "unexpected counsellor repository call: " + name);
                });
        UserCounsellorAssignmentRepository assignmentRepo =
                (UserCounsellorAssignmentRepository) Proxy.newProxyInstance(
                        CounsellorServiceTest.class.getClassLoader(),
                        new Class<?>[]{UserCounsellorAssignmentRepository.class},
                        (proxy, method, args) -> {
                            throw new UnsupportedOperationException(
                                    "unexpected assignment repository call: " + method.getName());
                        });

        CounsellorService svc = service(repo, assignmentRepo, userRepo(new User("c@example.com",
                "x", "Counsellor Two")));

        CounsellorRequest request = new CounsellorRequest(
                COUNSELLOR_USER_ID.toString(), "Heart Health", "RN, CDN",
                "+1-555-0200", true);
        CounsellorResponse created = svc.createCounsellor(request);
        assertNotNull(created.id());
        assertEquals("Heart Health", created.specialty());
        assertTrue(created.active());

        CounsellorResponse fetched = svc.getCounsellor(COUNSELLOR_ID);
        assertEquals("c@example.com", fetched.email());
        assertEquals("Diabetes", fetched.specialty());

        CounsellorRequest update = new CounsellorRequest(
                COUNSELLOR_USER_ID.toString(), "Renal", "RD, CSR", "+1-555-0300", false);
        CounsellorResponse updated = svc.updateCounsellor(COUNSELLOR_ID, update);
        assertEquals("Renal", updated.specialty());
        assertFalse(updated.active());

        svc.deactivateCounsellor(COUNSELLOR_ID); // no exception expected
    }

    @Test
    void findAssignedCounsellorForUserReturnsTheAssignedActiveCounsellor() {
        Counsellor counsellor = counsellor("Renal", "RD, CSR", "+1-555-0400", true);
        UserCounsellorAssignment assignment = new UserCounsellorAssignment(
                new User("consumer@example.com", "x", "Consumer"), counsellor);
        assignment.setId(UUID.randomUUID());

        CounsellorRepository repo = (CounsellorRepository) Proxy.newProxyInstance(
                CounsellorServiceTest.class.getClassLoader(),
                new Class<?>[]{CounsellorRepository.class},
                (proxy, method, args) -> {
                    throw new UnsupportedOperationException(
                            "unexpected counsellor repository call: " + method.getName());
                });
        UserCounsellorAssignmentRepository assignmentRepo =
                (UserCounsellorAssignmentRepository) Proxy.newProxyInstance(
                        CounsellorServiceTest.class.getClassLoader(),
                        new Class<?>[]{UserCounsellorAssignmentRepository.class},
                        (proxy, method, args) -> {
                            if ("findFirstByUserIdAndActiveTrueOrderByAssignedAtDesc"
                                    .equals(method.getName())) {
                                return Optional.of(assignment);
                            }
                            throw new UnsupportedOperationException(
                                    "unexpected assignment repository call: " + method.getName());
                        });

        Optional<CounsellorResponse> assigned = service(repo, assignmentRepo, userRepo(null))
                .findAssignedCounsellorForUser(CONSUMER_ID);

        assertTrue(assigned.isPresent());
        assertEquals("Renal", assigned.get().specialty());
        assertEquals("c@example.com", assigned.get().email()); // counsellor's own contact
        assertEquals("+1-555-0400", assigned.get().phone());
        assertTrue(assigned.get().active());
    }

    @Test
    void findAssignedCounsellorForUserEmptyWhenNoneAssigned() {
        CounsellorRepository repo = (CounsellorRepository) Proxy.newProxyInstance(
                CounsellorServiceTest.class.getClassLoader(),
                new Class<?>[]{CounsellorRepository.class},
                (proxy, method, args) -> {
                    throw new UnsupportedOperationException(
                            "unexpected counsellor repository call: " + method.getName());
                });
        UserCounsellorAssignmentRepository assignmentRepo =
                (UserCounsellorAssignmentRepository) Proxy.newProxyInstance(
                        CounsellorServiceTest.class.getClassLoader(),
                        new Class<?>[]{UserCounsellorAssignmentRepository.class},
                        (proxy, method, args) -> {
                            if ("findFirstByUserIdAndActiveTrueOrderByAssignedAtDesc"
                                    .equals(method.getName())) {
                                return Optional.empty();
                            }
                            throw new UnsupportedOperationException(
                                    "unexpected assignment repository call: " + method.getName());
                        });

        assertFalse(service(repo, assignmentRepo, userRepo(null))
                .findAssignedCounsellorForUser(CONSUMER_ID).isPresent());
    }
}
