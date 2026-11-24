package com.dev.backend.repository;

import com.dev.backend.campaign.CampaignResult;
import com.dev.backend.campaign.CampaignStatus;
import com.dev.backend.campaign.DeliveryStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CampaignResultRepo extends JpaRepository<CampaignResult, Long> {
    List<CampaignResult> findAllByCampaign_Id(Long campaignId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = {"campaign", "campaign.organization"})
    Optional<CampaignResult> findFirstByDeliveryStatusAndCampaign_StatusOrderById(
            DeliveryStatus deliveryStatus, CampaignStatus campaignStatus);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<CampaignResult> findAllByDeliveryStatusAndDeliveryStartedAtBefore(DeliveryStatus status, Instant cutoff);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from CampaignResult r where r.id = :id")
    Optional<CampaignResult> findForDeliveryById(@Param("id") Long id);

    /** Sent results whose thread may hold a recipient reply to poll; campaign and organization eager. */
    @EntityGraph(attributePaths = {"campaign", "campaign.organization"})
    List<CampaignResult> findAllByCampaign_StatusAndGmailThreadIdNotNull(CampaignStatus status);

    /** Results for one reporter in campaigns of the given state; used to credit a forwarded report. */
    List<CampaignResult> findAllByCampaign_StatusAndRecipientEmailIgnoreCase(CampaignStatus status, String recipientEmail);

    Optional<CampaignResult> findByTrackingToken(String trackingToken);

    /** Simulations actually delivered to one employee, newest first; campaign eager for the name and status. */
    @EntityGraph(attributePaths = {"campaign"})
    List<CampaignResult> findAllByTarget_IdAndSentAtNotNullOrderBySentAtDesc(Long targetId);
}
