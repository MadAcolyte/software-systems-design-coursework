package com.dev.backend.template;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** Only templates that are not archived ({@code archivedAt} is empty) are offered for use. */
public interface TemplateRepo extends JpaRepository<PhishingTemplate, Long> {

    List<PhishingTemplate> findAllByCreatedBy_Organization_IdAndArchivedAtIsNull(Long organizationId);
    Optional<PhishingTemplate> findByIdAndCreatedBy_Organization_IdAndArchivedAtIsNull(Long id, Long organizationId);
}
