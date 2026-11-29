package com.dev.backend.report;

import com.dev.backend.campaign.CampaignRepo;
import com.dev.backend.campaign.CampaignStatus;
import com.dev.backend.email.IncomingEmail;
import com.dev.backend.gmail.GmailConnection;
import com.dev.backend.gmail.GmailConnectionPurpose;
import com.dev.backend.gmail.GmailConnectionRepo;
import com.dev.backend.gmail.ReportInboxReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Polls each organization's reports mailbox for forwarded phishing emails while it has an active
 * campaign, and credits the matching participants. The external read runs outside any transaction;
 * {@link ReportScanService} records the detections. A failure for one organization never stops the rest.
 */
@Component
public class ReportScanWorker {
    private static final Logger log = LoggerFactory.getLogger(ReportScanWorker.class);

    private final GmailConnectionRepo connections;
    private final CampaignRepo campaigns;
    private final ReportInboxReader reader;
    private final ReportScanService scanService;

    public ReportScanWorker(GmailConnectionRepo connections, CampaignRepo campaigns,
                            ReportInboxReader reader, ReportScanService scanService) {
        this.connections = connections;
        this.campaigns = campaigns;
        this.reader = reader;
        this.scanService = scanService;
    }

    @Scheduled(fixedDelayString = "${report.poll-interval-ms:30000}")
    public void scanReports() {
        for (GmailConnection reportsMailbox : connections.findAllByPurpose(GmailConnectionPurpose.REPORTS)) {
            Long organizationId = reportsMailbox.getOrganization().getId();
            if (!campaigns.existsByOrganization_IdAndStatus(organizationId, CampaignStatus.ACTIVE)) {
                continue;
            }
            try {
                for (IncomingEmail report : reader.readReports(organizationId)) {
                    scanService.applyReport(organizationId, report);
                }
            } catch (RuntimeException exception) {
                // Reader messages are sanitized; keep scanning the other organizations.
                log.warn("Report scan for organization {} failed: {}", organizationId, exception.getMessage());
            }
        }
    }
}
