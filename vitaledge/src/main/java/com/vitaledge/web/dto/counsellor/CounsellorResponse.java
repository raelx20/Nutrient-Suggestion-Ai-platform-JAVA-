package com.vitaledge.web.dto.counsellor;

import com.vitaledge.domain.conversation.Counsellor;
import java.util.UUID;

/**
 * Response payload for a counsellor (D-23). Exposes the contact information the
 * counsellor escalation card needs: name, email, specialty, qualification, phone.
 */
public record CounsellorResponse(
        UUID id,
        UUID userId,
        String name,
        String email,
        String specialty,
        String qualification,
        String phone,
        boolean active
) {
    public static CounsellorResponse from(Counsellor c) {
        var user = c.getUser();
        return new CounsellorResponse(
                c.getId(),
                user == null ? null : user.getId(),
                user == null ? null : user.getFullName(),
                user == null ? null : user.getEmail(),
                c.getSpecialty(),
                c.getQualification(),
                c.getPhone(),
                c.isActive());
    }
}
