package com.dev.backend.report;

import com.dev.backend.campaign.CampaignStatus;
import com.dev.backend.email.IncomingEmail;
import com.dev.backend.email.InboxReadException;
import com.dev.backend.gmail.GmailConnection;
import com.dev.backend.gmail.GmailConnectionPurpose;
import com.dev.backend.gmail.ReportInboxReader;
import com.dev.backend.organization.Organization;
import com.dev.backend.repository.CampaignRepo;
import com.dev.backend.repository.GmailConnectionRepo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReportScanWorkerTest {
    private final GmailConnectionRepo connections = mock(GmailConnectionRepo.class);
    private final CampaignRepo campaigns = mock(CampaignRepo.class);
    private final ReportInboxReader reader = mock(ReportInboxReader.class);
    private final ReportScanService scanService = mock(ReportScanService.class);
    private final ReportScanWorker worker = new ReportScanWorker(connections, campaigns, reader, scanService);

    private final IncomingEmail report = new IncomingEmail("t", "<r1>", "3@example.com", "Subject: lure");

    @Test
    void readsAndAppliesReportsForOrganizationsWithAnActiveCampaign() {
        when(connections.findAllByPurpose(GmailConnectionPurpose.REPORTS)).thenReturn(List.of(reportsMailbox(1L)));
        when(campaigns.existsByOrganization_IdAndStatus(1L, CampaignStatus.ACTIVE)).thenReturn(true);
        when(reader.readReports(1L)).thenReturn(List.of(report));

        worker.scanReports();

        verify(reader).readReports(1L);
        verify(scanService).applyReport(report);
    }

    @Test
    void skipsOrganizationsWithoutAnActiveCampaign() {
        when(connections.findAllByPurpose(GmailConnectionPurpose.REPORTS)).thenReturn(List.of(reportsMailbox(1L)));
        when(campaigns.existsByOrganization_IdAndStatus(1L, CampaignStatus.ACTIVE)).thenReturn(false);

        worker.scanReports();

        verifyNoInteractions(reader);
        verifyNoInteractions(scanService);
    }

    @Test
    void oneFailingOrganizationDoesNotStopTheRest() {
        when(connections.findAllByPurpose(GmailConnectionPurpose.REPORTS))
                .thenReturn(List.of(reportsMailbox(1L), reportsMailbox(2L)));
        when(campaigns.existsByOrganization_IdAndStatus(anyLong(), eq(CampaignStatus.ACTIVE))).thenReturn(true);
        when(reader.readReports(1L)).thenThrow(new InboxReadException("Gmail inbox list failed (HTTP 500)"));
        when(reader.readReports(2L)).thenReturn(List.of(report));

        assertDoesNotThrow(worker::scanReports);

        verify(scanService).applyReport(report);
    }

    private GmailConnection reportsMailbox(long organizationId) {
        return new GmailConnection(new Organization(organizationId),
                GmailConnectionPurpose.REPORTS, "encrypted", "scope");
    }
}
