package com.dev.backend.repository;

import com.dev.backend.campaign.Campaign;
import com.dev.backend.campaign.CampaignStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CampaignRepo extends JpaRepository<Campaign, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Campaign c where c.id = :id")
    Optional<Campaign> findLockedById(@Param("id") Long id);

    List<Campaign> findAllByOrganization_Id(Long organizationId);
    List<Campaign> findAllByOrganization_IdAndAnalyst_Id(Long organizationId, Long analystId);

    boolean existsByOrganization_IdAndStatus(Long organizationId, CampaignStatus status);
}
