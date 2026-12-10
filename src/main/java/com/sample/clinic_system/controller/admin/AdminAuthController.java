package com.sample.clinic_system.controller.admin;

import com.sample.clinic_system.DTO.ApiResponse;
import com.sample.clinic_system.DTO.admin.AdminDtos.*;
import com.sample.clinic_system.Entity.AdminUser;
import com.sample.clinic_system.security.AdminAuthService;
import com.sample.clinic_system.service.ClinicSettingsService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

/**
 * 管理者登入（session cookie）。前端流程：
 * 1. GET /admin/auth/csrf 取得 CSRF token（同時寫入 XSRF-TOKEN cookie）；
 * 2. POST /admin/auth/login，瀏覽器取得 JSESSIONID Cookie
 * 3. 後續對 /admin/** 的修改性操作JSESSIONID + XSRF-TOKEN
 */
@RestController
@RequestMapping("/admin/auth")
public class AdminAuthController {
    private final AdminAuthService auth;
    private final ClinicSettingsService clinic;
    private final SecurityContextRepository contextRepository;

    public AdminAuthController(AdminAuthService auth, ClinicSettingsService clinic,
                               SecurityContextRepository contextRepository) {
        this.auth = auth;
        this.clinic = clinic;
        this.contextRepository = contextRepository;
    }

    public record CsrfView(String headerName, String token) {
    }

    @GetMapping("/csrf")
    public ApiResponse<CsrfView> csrf(CsrfToken token) {
        return ApiResponse.ok(new CsrfView(token.getHeaderName(), token.getToken()));
    }

    @PostMapping("/login")
    public ApiResponse<MeView> login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest,
                                     HttpServletResponse httpResponse) {
        AdminUser user = auth.authenticate(request.username(), request.password());
        /** 防止 session fixation：登入成功後更換 session id。 */
        HttpSession existing = httpRequest.getSession(false);
        if (existing != null) {
            httpRequest.changeSessionId();
        } else {
            httpRequest.getSession(true);
        }
        //受權限者 ROLE_ADMIN(視同admin角色)
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                user.getUsername(), null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, httpRequest, httpResponse);
        return ApiResponse.ok("登入成功", me(user, httpRequest));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return ApiResponse.ok("已登出", null);
    }

    @GetMapping("/me")
    public ApiResponse<MeView> me(Authentication authentication, HttpServletRequest request) {
        AdminUser user = auth.find(authentication.getName());
        if (user == null) {
            throw new com.sample.clinic_system.exception.BusinessException(
                    org.springframework.http.HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "請重新登入");
        }
        return ApiResponse.ok(me(user, request));
    }

    @PutMapping("/password")
    public ApiResponse<Void> changePassword(Authentication authentication,
                                            @Valid @RequestBody ChangePasswordRequest request) {
        auth.changePassword(authentication.getName(), request.currentPassword(), request.newPassword());
        return ApiResponse.ok("密碼已變更", null);
    }

    private MeView me(AdminUser user, HttpServletRequest request) {
        var settings = clinic.settings();
        CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        return new MeView(user.getUsername(), user.isOwner(), user.isMustChangePassword(), settings.isSetupCompleted(),
                settings.getClinicName(), token == null ? null : token.getToken());
    }
}
