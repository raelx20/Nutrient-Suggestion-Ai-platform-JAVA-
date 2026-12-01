package com.vitaledge.web.dto.counsellor;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Request payload for creating/updating a counsellor (admin only, D-23).
 */
public record CounsellorRequest(
        @NotBlank String userId,
        @NotBlank @Size(max = 120) String specialty,
        @Size(max = 255) String qualification,
        @Size(max = 50) String phone,
        Boolean active
) {
}
