package com.dev.backend.repository;

import com.dev.backend.template.PhishingTemplate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TemplateRepo extends JpaRepository<PhishingTemplate, Long> {

    List<PhishingTemplate> findAllByCreatedBy_Organization_Id(Long organizationId);
    Optional<PhishingTemplate> findByIdAndCreatedBy_Organization_Id(Long id, Long organizationId);
}
