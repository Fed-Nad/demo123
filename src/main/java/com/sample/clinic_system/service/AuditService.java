package com.sample.clinic_system.service;

import com.sample.clinic_system.Entity.AuditLog;
import com.sample.clinic_system.repository.AuditLogRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 記錄管理者操作；與業務操作在同一個交易中寫入，操作失敗時紀錄一併撤銷。 */
@Service
public class AuditService {
    private final AuditLogRepository logs;

    public AuditService(AuditLogRepository logs) {
        this.logs = logs;
    }

    @Transactional
    public void record(String action, String targetType, Object targetId, String detail) {
        AuditLog log = new AuditLog();
        log.setUsername(currentUsername());
        log.setAction(action);
        log.setTargetType(targetType);
        log.setTargetId(targetId == null ? null : String.valueOf(targetId));
        log.setDetail(detail == null || detail.length() <= 1000 ? detail : detail.substring(0, 1000));
        logs.save(log);
    }

    //無有效登入者、匿名存取時 > 視為系統操作(username回傳System)
    public static String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null
                || auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
            return "SYSTEM";
        }
        return auth.getName();
    }
}
