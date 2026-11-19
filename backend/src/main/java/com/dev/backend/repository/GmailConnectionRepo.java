package com.dev.backend.repository;

import com.dev.backend.gmail.GmailConnection;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface GmailConnectionRepo extends JpaRepository<GmailConnection, Long> {
    Optional<GmailConnection> findByOrganization_Id(Long organizationId);
}