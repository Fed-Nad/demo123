package com.sample.clinic_system.repository;

import com.sample.clinic_system.Entity.AdminUser;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AdminUserRepository extends JpaRepository<AdminUser, Long> {
    Optional<AdminUser> findByUsername(String username);

    boolean existsByUsername(String username);

    boolean existsByOwnerTrue();

    List<AdminUser> findAllByOrderByUsername();
}
