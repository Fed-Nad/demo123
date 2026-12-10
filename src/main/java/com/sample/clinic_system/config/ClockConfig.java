package com.sample.clinic_system.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {
    public static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");

    @Bean
    Clock clinicClock() {
        return Clock.system(TAIPEI);
    }
}
