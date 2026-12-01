package com.vitaledge.service;

import com.vitaledge.common.exception.ApiException;
import com.vitaledge.domain.conversation.Counsellor;
import com.vitaledge.domain.conversation.UserCounsellorAssignment;
import com.vitaledge.domain.user.User;
import com.vitaledge.repository.CounsellorRepository;
import com.vitaledge.repository.UserCounsellorAssignmentRepository;
import com.vitaledge.repository.UserRepository;
import com.vitaledge.web.dto.counsellor.CounsellorRequest;
import com.vitaledge.web.dto.counsellor.CounsellorResponse;
import java.util.List;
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
 * Counsellor management (D-23). Counsellors are nutrition professionals a consumer
 * can be referred to when {@code HealthProfile.counsellorRecommended} is true.
 * The {@code counsellors} table existed since V1 but had no service layer.
 *
 * <p>Deletion is intentionally a soft deactivate ({@code active = false}): a hard
 * delete would cascade to the linked {@code User} (V1 FK {@code ON DELETE CASCADE})
 * and destroy the counsellor's account, so retirement keeps the account intact.
 */
@SuppressWarnings("null")
@Service
public class CounsellorService {

    private final CounsellorRepository counsellorRepository;
    private final UserCounsellorAssignmentRepository assignmentRepository;
    private final UserRepository userRepository;

    public CounsellorService(CounsellorRepository counsellorRepository,
                             UserCounsellorAssignmentRepository assignmentRepository,
                             UserRepository userRepository) {
        this.counsellorRepository = counsellorRepository;
        this.assignmentRepository = assignmentRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public Page<CounsellorResponse> listActiveCounsellors(int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        Page<Counsellor> counsellorPage = counsellorRepository
                .findByActiveTrueOrderBySpecialtyAsc(
                        org.springframework.data.domain.PageRequest.of(safePage, safeSize));
        List<CounsellorResponse> dtos = counsellorPage.getContent().stream()
                .map(CounsellorResponse::from)
                .collect(Collectors.toList());
        return new PageImpl<>(dtos,
                org.springframework.data.domain.PageRequest.of(safePage, safeSize),
                counsellorPage.getTotalElements());
    }

    @Transactional(readOnly = true)
    public CounsellorResponse getCounsellor(UUID id) {
        return counsellorRepository.findByIdAndActiveTrue(id)
                .map(CounsellorResponse::from)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COUNSELLOR_NOT_FOUND",
                        "Counsellor not found."));
    }

    @Transactional
    public CounsellorResponse createCounsellor(CounsellorRequest request) {
        UUID userId = parseUuid(request.userId(), "userId");
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND",
                        "User not found."));
        Counsellor counsellor = new Counsellor(user, request.specialty(), request.qualification());
        counsellor.setPhone(request.phone());
        counsellor.setActive(request.active() == null || request.active());
        counsellorRepository.save(counsellor);
        return CounsellorResponse.from(counsellor);
    }

    @Transactional
    public CounsellorResponse updateCounsellor(UUID id, CounsellorRequest request) {
        Counsellor counsellor = counsellorRepository.findByIdAndActiveTrue(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COUNSELLOR_NOT_FOUND",
                        "Counsellor not found."));
        if (request.specialty() != null) {
            counsellor.setSpecialty(request.specialty());
        }
        if (request.qualification() != null) {
            counsellor.setQualification(request.qualification());
        }
        if (request.phone() != null) {
            counsellor.setPhone(request.phone());
        }
        if (request.active() != null) {
            counsellor.setActive(request.active());
        }
        counsellorRepository.save(counsellor);
        return CounsellorResponse.from(counsellor);
    }

    @Transactional
    public void deactivateCounsellor(UUID id) {
        Counsellor counsellor = counsellorRepository.findByIdAndActiveTrue(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COUNSELLOR_NOT_FOUND",
                        "Counsellor not found."));
        // Soft deactivate only - a hard delete cascades to the linked User (V1 ON DELETE
        // CASCADE) and would destroy the counsellor's account.
        counsellor.setActive(false);
        counsellorRepository.save(counsellor);
    }

    /**
     * The active counsellor assigned to a consumer, if any. Used to wire
     * {@code HealthProfile.counsellorRecommended} to a real contact: when the
     * assessment flags the consumer for counsellor escalation, this returns the
     * counsellor whose details the consumer should contact.
     */
    @Transactional(readOnly = true)
    public Optional<CounsellorResponse> findAssignedCounsellorForUser(UUID userId) {
        return assignmentRepository.findFirstByUserIdAndActiveTrueOrderByAssignedAtDesc(userId)
                .map(UserCounsellorAssignment::getCounsellor)
                .filter(Counsellor::isActive)
                .map(CounsellorResponse::from);
    }

    private static UUID parseUuid(String value, String field) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_" + field.toUpperCase(),
                    "Invalid " + field + ": " + value);
        }
    }
}
