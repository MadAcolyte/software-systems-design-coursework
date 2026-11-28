package com.dev.backend.user;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** "Active" means not deactivated ({@code deactivatedAt} is empty). */
public interface UserRepo extends JpaRepository<User, Long> {
    List<User> findAllByOrganization_IdAndDeactivatedAtIsNull(Long organizationId);
    Optional<User> findByIdAndOrganization_IdAndDeactivatedAtIsNull(Long id, Long organizationId);
    Optional<User> findByEmail(String email);
    long countByOrganization_IdAndRoleAndDeactivatedAtIsNull(Long organizationId, UserRole role);
}
