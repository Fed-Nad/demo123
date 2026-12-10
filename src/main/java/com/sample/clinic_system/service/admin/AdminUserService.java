package com.sample.clinic_system.service.admin;

import com.sample.clinic_system.DTO.admin.AdminDtos.*;
import com.sample.clinic_system.Entity.AdminUser;
import com.sample.clinic_system.exception.BusinessException;
import com.sample.clinic_system.repository.AdminUserRepository;
import com.sample.clinic_system.security.AdminAuthService;
import com.sample.clinic_system.service.AuditService;
import com.sample.clinic_system.service.ClinicSettingsService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 管理者帳號。
 * 只有Owner(擁有者)可以新增、刪除其他管理者。
 * 新帳號第一次登入須自行變更密碼，之後密碼只有本人知道。
 */
@Service
public class AdminUserService {
    private final AdminUserRepository users;
    private final AdminAuthService auth;
    private final ClinicSettingsService clinic;
    private final AuditService audit;

    public AdminUserService(AdminUserRepository users, AdminAuthService auth, ClinicSettingsService clinic,
                            AuditService audit) {
        this.users = users;
        this.auth = auth;
        this.clinic = clinic;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<AdminUserView> list() {
        return users.findAllByOrderByUsername().stream().map(this::view).toList();
    }

    @Transactional
    public AdminUserView create(CreateAdminUserRequest r) {
        //只有Owner有權限
        requireOwner();
        //r是DTO
        String username = r.username().trim();
        if (users.existsByUsername(username)) {
            throw BusinessException.conflict("DUPLICATE_USERNAME", "帳號已存在");
        }
        //u是Entity
        AdminUser u = new AdminUser();
        u.setUsername(username);
        u.setPasswordHash(auth.encodeValid(r.password()));
        u.setMustChangePassword(true);
        users.save(u);
        audit.record("ADMIN_CREATE", "ADMIN_USER", username, null);
        return view(u);
    }

    @Transactional
    public void delete(Long id) {
        requireOwner();
        AdminUser u = find(id);
        if (u.getUsername().equals(AuditService.currentUsername())) {
            throw BusinessException.conflict("CANNOT_DELETE_SELF", "不可刪除自己目前登入的帳號");
        }
        if (users.count() <= 1) {
            throw BusinessException.conflict("LAST_ADMIN", "至少需保留一個管理者帳號");
        }
        users.delete(u);
        audit.record("ADMIN_DELETE", "ADMIN_USER", u.getUsername(), null);
    }

    private void requireOwner() {
        boolean owner = users.findByUsername(AuditService.currentUsername()).map(AdminUser::isOwner).orElse(false);
        if (!owner) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "OWNER_ONLY", "只有擁有者可以新增或刪除管理者");
        }
    }

    private AdminUser find(Long id) {
        return users.findById(id).orElseThrow(() -> BusinessException.notFound("找不到管理者帳號"));
    }

    //把Entity 轉成 DTO
    private AdminUserView view(AdminUser u) {
        boolean locked = u.getLockedUntil() != null && u.getLockedUntil().isAfter(clinic.now());
        return new AdminUserView(u.getId(), u.getUsername(), u.isOwner(), u.isMustChangePassword(), u.getLastLoginAt(), locked,
                u.getCreatedAt());
    }
}
