package com.sample.clinic_system.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 每個來源 IP的限流 (依據RateLimitFilter設計，以不同使用類別分開計算)。 */

@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProperties {
    private boolean enabled = true;
    /** 公開read : 120次/分。 */
    private int publicReadPerMinute = 120;
    /** 公開write : 10次/分。 */
    private int publicWritePerMinute = 10;
    /** login；10次/分。 */
    private int loginPerMinute = 10;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public int getPublicReadPerMinute() { return publicReadPerMinute; }
    public void setPublicReadPerMinute(int v) { this.publicReadPerMinute = v; }
    public int getPublicWritePerMinute() { return publicWritePerMinute; }
    public void setPublicWritePerMinute(int v) { this.publicWritePerMinute = v; }
    public int getLoginPerMinute() { return loginPerMinute; }
    public void setLoginPerMinute(int v) { this.loginPerMinute = v; }
}
