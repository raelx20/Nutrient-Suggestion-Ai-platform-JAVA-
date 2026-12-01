package com.vitaledge.repository;

import com.vitaledge.domain.conversation.Counsellor;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for nutrition counsellors (D-23). The {@code counsellors} table and
 * {@code Counsellor} entity existed since V1 but had no repository, so counsellors
 * could not be queried or administered through the application layer.
 */
public interface CounsellorRepository extends JpaRepository<Counsellor, UUID> {

    Page<Counsellor> findByActiveTrueOrderBySpecialtyAsc(Pageable pageable);

    /** The counsellor record linked to a given user, when active. */
    Optional<Counsellor> findByIdAndActiveTrue(UUID id);

    /** Counsellor by user id, when active. */
    Optional<Counsellor> findByUserIdAndActiveTrue(UUID userId);
}
