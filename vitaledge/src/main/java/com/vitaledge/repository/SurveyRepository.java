package com.vitaledge.repository;

import com.vitaledge.domain.survey.Survey;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for follow-up surveys (D-12). Surveys are templates that get sent to
 * users N days after they complete an assessment.
 */
public interface SurveyRepository extends JpaRepository<Survey, UUID> {

    Page<Survey> findByActiveTrueOrderByCreatedAtDesc(Pageable pageable);

    Optional<Survey> findByIdAndActiveTrue(UUID id);
}
