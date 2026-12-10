package com.sample.clinic_system.support;

import com.sample.clinic_system.config.ClockConfig;
import java.time.LocalDateTime;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.mysql.MySQLContainer;

/** 整合測試：獨立的 MySQL 容器（測試結束即移除）與可控制的時鐘。 */
@TestConfiguration(proxyBeanMethods = false)
public class TestInfrastructure {
    public static final LocalDateTime BASE_TIME = LocalDateTime.of(2027, 3, 8, 10, 0); // 週一

    @Bean
    @ServiceConnection
    MySQLContainer mysql() {
        return new MySQLContainer("mysql:8.4")
                .withDatabaseName("clinic_system_test")
                .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_unicode_ci",
                        "--default-time-zone=+08:00");
    }

    @Bean
    @Primary
    MutableClock testClock() {
        return new MutableClock(ClockConfig.TAIPEI, BASE_TIME);
    }
}
