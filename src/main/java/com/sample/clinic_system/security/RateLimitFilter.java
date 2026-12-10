package com.sample.clinic_system.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 來源 IP 取自 request.getRemoteAddr()；部署在反向代理後方時，需啟用 server.forward-headers-strategy。
 */
public class RateLimitFilter extends OncePerRequestFilter {
    /** 視窗:60.000豪秒 */
    private static final long WINDOW_MILLIS = 60_000;
    /** 最多同時承載: 10000筆 */
    private static final int CLEANUP_THRESHOLD = 10_000;

    private final RateLimitProperties properties;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimitFilter(RateLimitProperties properties) {
        this.properties = properties;
    }

    /** 計算 啟用後的呼叫次數 */
    private static final class Window {
        final long start;
        //AtomicInteger有Thread Safe -> 下方的3個category可以分別進行
        final AtomicInteger count = new AtomicInteger();
        Window(long start) {
            this.start = start;
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!properties.isEnabled()) {
            chain.doFilter(request, response);
            return;
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String method = request.getMethod();
        String category;
        int limit;

        /** 管理者登入且帶有post資料 -> login : 每分鐘限制 */
        if ("POST".equals(method) && path.equals("/admin/auth/login")) {
            category = "login";
            limit = properties.getLoginPerMinute();
        /** 系統監測相關的使用 及 管理者的其他使用 -> 不設限 */
        } else if (path.startsWith("/admin/") || path.startsWith("/actuator/")) {
            chain.doFilter(request, response);
            return;
        /** 掛號且帶有post資料(新增、查詢、取消) -> write : 每分鐘限制 */
        } else if ("POST".equals(method) && path.startsWith("/appointments")) {
            category = "write";
            limit = properties.getPublicWritePerMinute();
        /** 其餘的 -> read : 每分鐘限制 */
        } else {
            category = "read";
            limit = properties.getPublicReadPerMinute();
        }

        /** 清除舊視窗資料 */
        long now = System.currentTimeMillis();
        long windowStart = now - (now % WINDOW_MILLIS);
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.values().removeIf(w -> w.start < windowStart);
        }


        String key = category + "|" + request.getRemoteAddr();
        Window window = windows.compute(key, (k, w) -> w == null || w.start != windowStart ? new Window(windowStart) : w);
        if (window.count.incrementAndGet() > limit) {
            long retryAfter = Math.max(1, (windowStart + WINDOW_MILLIS - now + 999) / 1000);
            response.setHeader("Retry-After", String.valueOf(retryAfter));
            JsonResponses.error(response, 429, "TOO_MANY_REQUESTS", "請求過於頻繁，請稍後再試");
            return;
        }
        chain.doFilter(request, response);
    }

    /** 測試用：清除計數。 */
    public void reset() {
        windows.clear();
    }
}
