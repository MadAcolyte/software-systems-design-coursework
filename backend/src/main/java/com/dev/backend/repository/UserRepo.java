package com.dev.backend.repository;

import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UserRepo extends JpaRepository<User, Long> {
    List<User> findAllByOrganization_Id(Long organizationId);
    Optional<User> findByIdAndOrganization_Id(Long id, Long organizationId);
    Optional<User> findByEmail(String email);
    long countByOrganization_IdAndRole(Long organizationId, UserRole role);
}
