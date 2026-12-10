package com.sample.clinic_system.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(ScheduleGenerationProperties.class)
public class ScheduleConfig {
}
