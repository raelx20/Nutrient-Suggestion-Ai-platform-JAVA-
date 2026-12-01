package com.vitaledge.web.controller;

import com.vitaledge.security.SecurityUtils;
import com.vitaledge.service.SurveyService;
import com.vitaledge.web.dto.survey.SurveyResponseDTO;
import com.vitaledge.web.dto.survey.SurveySubmitRequest;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Follow-up survey endpoints (D-12). Consumers list and respond to surveys.
 * Surveys are the periodic follow-up mechanism (journey step 10): sent N days
 * after a completed assessment. Admin management of survey templates is deferred
 * to a later milestone; the default survey is seeded by V14.
 */
@RestController
@RequestMapping("/api/v1/surveys")
public class SurveyController {

    private final SurveyService surveyService;

    public SurveyController(SurveyService surveyService) {
        this.surveyService = surveyService;
    }

    @GetMapping("/available")
    public ResponseEntity<Page<SurveyResponseDTO>> listAvailable(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(surveyService.listAvailableSurveys(page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<SurveyResponseDTO> get(@PathVariable UUID id) {
        return ResponseEntity.ok(surveyService.getSurvey(id));
    }

    /**
     * Submit a response to a survey. One response per user per survey.
     */
    @PostMapping("/{id}/respond")
    public ResponseEntity<SurveyResponseDTO> respond(@PathVariable UUID id,
                                                     @RequestBody SurveySubmitRequest request) {
        UUID userId = SecurityUtils.currentUserId();
        return ResponseEntity.ok(surveyService.submitResponse(userId, id, request));
    }
}
