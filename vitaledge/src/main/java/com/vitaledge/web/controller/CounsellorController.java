package com.vitaledge.web.controller;

import com.vitaledge.common.exception.ApiException;
import com.vitaledge.security.SecurityUtils;
import com.vitaledge.service.CounsellorService;
import com.vitaledge.web.dto.counsellor.CounsellorRequest;
import com.vitaledge.web.dto.counsellor.CounsellorResponse;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Counsellor endpoints (D-23). Public listing/detail let a consumer see available
 * nutrition counsellors; {@code GET /api/v1/counsellors/assigned} returns the
 * counsellor assigned to the current user and is the backend half of the
 * {@code counsellorRecommended} escalation flag. Admin create/update/deactivate are
 * guarded by {@code counsellor.manage} (seed permission V11, ADMIN role).
 */
@RestController
public class CounsellorController {

    private final CounsellorService counsellorService;

    public CounsellorController(CounsellorService counsellorService) {
        this.counsellorService = counsellorService;
    }

    @GetMapping("/api/v1/counsellors")
    public ResponseEntity<Page<CounsellorResponse>> listActive(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(counsellorService.listActiveCounsellors(page, size));
    }

    @GetMapping("/api/v1/counsellors/{id}")
    public ResponseEntity<CounsellorResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok(counsellorService.getCounsellor(id));
    }

    /**
     * The counsellor assigned to the current consumer, if any. Returned when
     * {@code healthProfile.counsellorRecommended} is true so the client can show
     * the counsellor's contact details (name, email, phone, specialty).
     */
    @GetMapping("/api/v1/counsellors/assigned")
    public ResponseEntity<CounsellorResponse> assigned() {
        UUID userId = SecurityUtils.currentUserId();
        return ResponseEntity.ok(counsellorService.findAssignedCounsellorForUser(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COUNSELLOR_NOT_ASSIGNED",
                        "No active counsellor assigned to this user.")));
    }

    @PreAuthorize("hasAuthority('counsellor.manage')")
    @PostMapping("/api/v1/admin/counsellors")
    public ResponseEntity<CounsellorResponse> create(@RequestBody CounsellorRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(counsellorService.createCounsellor(request));
    }

    @PreAuthorize("hasAuthority('counsellor.manage')")
    @PutMapping("/api/v1/admin/counsellors/{id}")
    public ResponseEntity<CounsellorResponse> update(@PathVariable UUID id,
                                                     @RequestBody CounsellorRequest request) {
        return ResponseEntity.ok(counsellorService.updateCounsellor(id, request));
    }

    @PreAuthorize("hasAuthority('counsellor.manage')")
    @DeleteMapping("/api/v1/admin/counsellors/{id}")
    public ResponseEntity<Void> deactivate(@PathVariable UUID id) {
        counsellorService.deactivateCounsellor(id);
        return ResponseEntity.noContent().build();
    }
}
