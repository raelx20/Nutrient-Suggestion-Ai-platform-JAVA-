package com.vitaledge.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Schedules the maintenance jobs that the source project ran as periodic Celery tasks.
 */
@Component
public class HousekeepingScheduler {

    private static final Logger log = LoggerFactory.getLogger(HousekeepingScheduler.class);

    private final TokenMaintenanceService maintenanceService;
    private final SurveyService surveyService;

    public HousekeepingScheduler(TokenMaintenanceService maintenanceService,
                                 SurveyService surveyService) {
        this.maintenanceService = maintenanceService;
        this.surveyService = surveyService;
    }

    @Scheduled(cron = "0 0 * * * *")
    public void cleanupExpiredTokens() {
        long removed = maintenanceService.cleanupExpiredRefreshTokens();
        log.info("Scheduled token cleanup removed {} tokens", removed);
    }

    @Scheduled(cron = "0 30 2 * * *")
    public void archiveOldSessions() {
        long archived = maintenanceService.archiveOldConversations(90);
        log.info("Scheduled session archival archived {} conversations", archived);
    }

    @Scheduled(cron = "0 0 3 * * *")
    public void cleanupOldAuditLogs() {
        long removed = maintenanceService.cleanupOldAuditLogs(365);
        log.info("Scheduled audit cleanup removed {} logs", removed);
    }

    /**
     * D-12: daily follow-up survey invitations. Sent at 09:00 to users who completed
     * an assessment N days ago (per survey trigger) and haven't yet responded.
     */
    @Scheduled(cron = "0 0 9 * * *")
    public void sendFollowUpSurveys() {
        surveyService.sendFollowUpSurveys();
        log.info("Scheduled follow-up survey invitations sent.");
    }
}