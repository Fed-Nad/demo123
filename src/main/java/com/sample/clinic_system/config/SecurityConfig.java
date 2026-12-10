package com.sample.clinic_system.config;

import com.sample.clinic_system.security.JsonResponses;
import com.sample.clinic_system.security.RateLimitFilter;
import com.sample.clinic_system.security.RateLimitProperties;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * /admin/** 採 session Authentication + CSRF token（Cookie XSRF-TOKEN → 標頭 X-XSRF-TOKEN）的防護機制。
 * Session 透過 JSESSIONID 維持登入狀態
 * CSRF Token 透過 XSRF-TOKEN Cookie (瀏覽器)與 X-XSRF-TOKEN Header (送出驗證)驗證。
 */

@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class SecurityConfig {
    private static final List<String> ADMIN_PUBLIC = List.of("/admin/auth/login", "/admin/auth/csrf");

    /** 密碼加密 */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();}

    /** 將 SecurityContext 儲存至 HttpSession，以 JSESSIONID 維持登入狀態。  */
    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();}

    @Bean
    RateLimitFilter rateLimitFilter(RateLimitProperties properties) {
        return new RateLimitFilter(properties);}

    // 限流在Spring Security 之前執行(連登入請求也一併限制) >> 限制請求頻率、防暴力攻擊。
    @Bean
    FilterRegistrationBean<RateLimitFilter> rateLimitFilterRegistration(RateLimitFilter filter) {
        FilterRegistrationBean<RateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;}

    /** CORS設定(前後端同網域部署時可留空)。  */
    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins:}") String allowedOrigins) {
        List<String> origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        if (!origins.isEmpty()) {
            CorsConfiguration config = new CorsConfiguration();
            config.setAllowedOrigins(origins);
            config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
            // 允許前端送出 Content-Type 與 CSRF Token(X-XSRF-TOKEN) Header
            config.setAllowedHeaders(List.of("Content-Type", "X-XSRF-TOKEN"));
            // 跨網域時(前端/後端)，允許攜帶認證資訊(JSESSIONID Cookie)
            config.setAllowCredentials(true);
            config.setMaxAge(3600L);
            source.registerCorsConfiguration("/**", config);
        }
        return source;
    }

    /** CSRF Token儲存於Cookie的 設定 */
    private static CookieCsrfTokenRepository csrfTokenRepository() {
        // 將 CSRF Token 儲存在 Cookie 中，並允許前端讀取。
        // ".withHttpOnlyFalse()"= 不設定 HttpOnly，讓前端可透過 document.cookie 讀取 XSRF-TOKEN
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        /** SameSite=Strict：跨站請求時不附帶此 Cookie。 */
        // 前端網頁（/、/admin/） >> Cookie path 設在"/" 前端才讀得到。
        repository.setCookieCustomizer(cookie -> cookie.path("/").sameSite("Strict"));
        return repository;
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, SecurityContextRepository contextRepository) throws Exception {
        RequestMatcher notAdminApi = request -> {
            String path = request.getRequestURI().substring(request.getContextPath().length());
            return !path.startsWith("/admin/") || path.equals("/admin/auth/login");
        };
        return http
                .csrf(csrf -> csrf.spa()
                        .csrfTokenRepository(csrfTokenRepository())
                        .ignoringRequestMatchers(notAdminApi))
                .cors(Customizer.withDefaults())
                .securityContext(c -> c.securityContextRepository(contextRepository))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                //關閉內建登入功能(1.瀏覽器視窗 2.Spring預設登入頁 3.預設登出功能 4.請求快取(自動返回原請求頁))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .logout(l -> l.disable())
                .requestCache(r -> r.disable())
                /** 管理者權限設定 */
                .authorizeHttpRequests(a -> a
                        .requestMatchers(ADMIN_PUBLIC.toArray(String[]::new)).permitAll()
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .anyRequest().permitAll())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) ->
                                JsonResponses.error(res, 401, "UNAUTHORIZED", "請先登入管理者帳號"))
                        .accessDeniedHandler((req, res, ex) -> {
                            if (ex instanceof org.springframework.security.web.csrf.CsrfException) {
                                JsonResponses.error(res, 403, "CSRF_INVALID", "安全驗證已失效，請重新整理頁面後再試");
                            } else {
                                JsonResponses.error(res, 403, "FORBIDDEN", "沒有權限執行此操作");
                            }
                        }))
                .build();
    }
}
