package com.dev.backend.tracking;

import com.dev.backend.repository.CampaignResultRepo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Records that a participant clicked their tracking link. Idempotent: the first click wins and a
 * repeat does nothing. An unknown token, or a result not yet sent or in a completed campaign, records
 * nothing; the landing page is still shown either way.
 */
@Service
public class ClickTrackingService {
    private final CampaignResultRepo results;
    private final Clock clock;

    @Autowired
    public ClickTrackingService(CampaignResultRepo results) {
        this(results, Clock.systemUTC());
    }

    ClickTrackingService(CampaignResultRepo results, Clock clock) {
        this.results = results;
        this.clock = clock;
    }

    @Transactional
    public void recordClick(String token) {
        results.findByTrackingToken(token).ifPresent(result -> {
            if (result.getSentAt() != null) {
                result.recordClicked(clock.instant());
            }
        });
    }
}
