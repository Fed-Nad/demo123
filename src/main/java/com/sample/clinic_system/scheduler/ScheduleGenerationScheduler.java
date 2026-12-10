package com.sample.clinic_system.scheduler;

import com.sample.clinic_system.DTO.SchedulePlan;
import com.sample.clinic_system.config.ScheduleGenerationProperties;
import com.sample.clinic_system.service.ScheduleGenerationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 觸發自動排班 */
@Component
@ConditionalOnProperty(prefix = "app.schedule.generation", name = "enabled", havingValue = "true")
public class ScheduleGenerationScheduler {
    private static final Logger log = LoggerFactory.getLogger(ScheduleGenerationScheduler.class);
    private final ScheduleGenerationService generationService;
    private final ScheduleGenerationProperties properties;

    public ScheduleGenerationScheduler(ScheduleGenerationService generationService,
                                       ScheduleGenerationProperties properties) {
        this.generationService = generationService;
        this.properties = properties;
    }

    /** 啟動完成後執行一次 */
    @EventListener(ApplicationReadyEvent.class)
    public void generateOnStartup() {
        if (!properties.isRunOnStartup()) {
            return;
        }
        try {
            run("Startup");
        } catch (RuntimeException ex) {
            // 不阻擋 API 啟動；每日排程會再試一次。
            log.error("Startup schedule generation failed", ex);
        }
    }

    /** 自動產生排班(可重複執行)。*/
    @Scheduled(cron = "${app.schedule.generation.cron}", zone = "${app.schedule.generation.zone}")
    public void generateSchedules() {
        run("Nightly");
    }

    private void run(String trigger) {
        SchedulePlan plan = generationService.reconcile(true);
        log.info("{} schedule generation completed: {}", trigger, plan.summary());
    }
}
