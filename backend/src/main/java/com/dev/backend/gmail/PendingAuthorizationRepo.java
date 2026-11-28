package com.dev.backend.gmail;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

interface PendingAuthorizationRepo extends JpaRepository<PendingAuthorization, Long> {
    Optional<PendingAuthorization> findByState(String state);

    /** Returns how many rows were deleted, so two simultaneous callbacks cannot both succeed. */
    @Modifying
    @Query("delete from PendingAuthorization p where p.state = :state")
    int deleteByState(String state);

    @Modifying
    @Query("delete from PendingAuthorization p where p.expiresAt <= :now")
    void deleteExpired(Instant now);
}
