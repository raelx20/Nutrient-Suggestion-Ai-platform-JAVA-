package com.vitaledge.repository;

import com.vitaledge.domain.assessment.AssessmentSession;
import com.vitaledge.domain.assessment.AssessmentStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AssessmentSessionRepository extends JpaRepository<AssessmentSession, UUID> {

    Optional<AssessmentSession> findByIdAndUserId(UUID id, UUID userId);

    /**
     * D-42: same lookup, but takes a {@code SELECT ... FOR UPDATE} row lock on the
     * session. All answer writes and completion go through this variant so mutations
     * for one assessment serialize per transaction - this is what closes the
     * answer-vs-complete race (a batch could otherwise commit a new answer after
     * complete() had already read the answer set, silently diverging from the health
     * profile). Read paths keep the plain query above.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM AssessmentSession a WHERE a.id = :id AND a.user.id = :userId")
    Optional<AssessmentSession> findByIdAndUserIdForUpdate(@Param("id") UUID id,
                                                           @Param("userId") UUID userId);

    Optional<AssessmentSession> findFirstByUserIdOrderByCreatedAtDesc(UUID userId);

    @Query("SELECT a FROM AssessmentSession a JOIN FETCH a.user WHERE a.status = 'completed' "
            + "AND a.completedAt IS NOT NULL "
            + "AND DATE(a.completedAt) = DATE(:date)")
    List<AssessmentSession> findCompletedAssessmentsOnDate(@Param("date") LocalDate date);

    @Modifying
    @Query("UPDATE AssessmentSession a SET a.status = :abandoned, a.abandonedAt = :now "
            + "WHERE a.user.id = :userId AND a.status = :inProgress AND a.completedAt IS NULL")
    int abandonIncompleteForUser(@Param("userId") UUID userId,
                                 @Param("abandoned") AssessmentStatus abandoned,
                                 @Param("inProgress") AssessmentStatus inProgress,
                                 @Param("now") LocalDateTime now);
}