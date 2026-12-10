package com.sample.clinic_system.security;

import com.sample.clinic_system.Entity.AdminUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/** Spring Security -> AdminAccessInterceptor (後台管理員的第二道守門員) */

@Component
public class AdminAccessInterceptor implements HandlerInterceptor {
    private final AdminAuthService auth;

    public AdminAccessInterceptor(AdminAuthService auth) {
        this.auth = auth;
    }

    @Override
    //對admin及auth設置的檢查；沒有身分登記的>放行/交給Security處理
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return true;
        }
        AdminUser user = auth.find(authentication.getName());
        //帳號已被刪除>強制登出、清除session紀錄
        if (user == null) {
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            SecurityContextHolder.clearContext();
            JsonResponses.error(response, 401, "UNAUTHORIZED", "請重新登入");
            return false;
        }
        //強制修改密碼(第一次登入後)
        if (user.isMustChangePassword()) {
            JsonResponses.error(response, 403, "PASSWORD_CHANGE_REQUIRED", "請先變更密碼");
            return false;
        }
        return true;
    }
}
