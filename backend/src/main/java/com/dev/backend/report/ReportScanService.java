package com.dev.backend.report;

import com.dev.backend.campaign.CampaignResult;
import com.dev.backend.campaign.CampaignStatus;
import com.dev.backend.email.IncomingEmail;
import com.dev.backend.repository.CampaignResultRepo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * Credits a successful detection when a participant forwards their phishing email to the reports
 * mailbox. A forward is matched by the reporter's address and the campaign subject found in its body,
 * since a standard forward does not preserve the original message id. Idempotent: re-processing the
 * same report changes nothing once a result is resolved.
 */
@Service
public class ReportScanService {
    private final CampaignResultRepo results;
    private final Clock clock;

    @Autowired
    public ReportScanService(CampaignResultRepo results) {
        this(results, Clock.systemUTC());
    }

    ReportScanService(CampaignResultRepo results, Clock clock) {
        this.results = results;
        this.clock = clock;
    }

    @Transactional
    public void applyReport(IncomingEmail report) {
        if (report.fromEmail() == null || report.text() == null) {
            return;
        }
        Instant now = clock.instant();
        for (CampaignResult result : results.findAllByCampaign_StatusAndRecipientEmailIgnoreCase(
                CampaignStatus.ACTIVE, report.fromEmail())) {
            if (reports(report, result)) {
                result.recordReported(now);
            }
        }
    }

    private static boolean reports(IncomingEmail report, CampaignResult result) {
        return result.getSentAt() != null
                && result.getEmailSubject() != null
                && report.text().contains(result.getEmailSubject());
    }
}
