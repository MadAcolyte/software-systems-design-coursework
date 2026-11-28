package com.dev.backend.persuasion;

import org.springframework.data.jpa.repository.JpaRepository;

/** Keyed by organization id: {@code findById(organizationId)} returns that organization's settings. */
public interface OrganizationAiSettingsRepo extends JpaRepository<OrganizationAiSettings, Long> {
}
