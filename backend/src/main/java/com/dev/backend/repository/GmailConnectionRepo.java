package com.dev.backend.repository;

import com.dev.backend.gmail.GmailConnection;
import com.dev.backend.gmail.GmailConnectionPurpose;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GmailConnectionRepo extends JpaRepository<GmailConnection, Long> {
    Optional<GmailConnection> findByOrganization_IdAndPurpose(Long organizationId, GmailConnectionPurpose purpose);

    /** Organization eager so the scheduled report worker can read its id outside a transaction. */
    @EntityGraph(attributePaths = "organization")
    List<GmailConnection> findAllByPurpose(GmailConnectionPurpose purpose);
}