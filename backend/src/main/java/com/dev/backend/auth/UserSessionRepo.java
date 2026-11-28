package com.dev.backend.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

interface UserSessionRepo extends JpaRepository<UserSession, Long> {
    Optional<UserSession> findByTokenHash(String tokenHash);

    @Transactional
    @Modifying
    @Query("delete from UserSession s where s.tokenHash = :tokenHash")
    void deleteByTokenHash(String tokenHash);

    @Transactional
    @Modifying
    @Query("delete from UserSession s where s.expiresAt <= :now")
    void deleteExpired(Instant now);
}
