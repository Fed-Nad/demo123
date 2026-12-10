package com.sample.clinic_system.support;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** 測試用時鐘：可設定為任意台北時間，用來測試掛號截止時間。 */
public class MutableClock extends Clock {
    private final ZoneId zone;
    private volatile Instant instant;

    public MutableClock(ZoneId zone, LocalDateTime initial) {
        this.zone = zone;
        set(initial);
    }

    public void set(LocalDateTime localDateTime) {
        this.instant = localDateTime.atZone(zone).toInstant();
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return Clock.fixed(instant, zone);
    }

    @Override
    public Instant instant() {
        return instant;
    }
}
