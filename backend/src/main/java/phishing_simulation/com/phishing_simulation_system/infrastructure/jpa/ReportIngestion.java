package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationObservationService;
import phishing_simulation.com.phishing_simulation_system.service.campaign.WorkOrdering;

import phishing_simulation.com.phishing_simulation_system.backend.gmail.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Scope;
import java.time.Clock;
import java.util.*;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

/** Operational shared-mailbox consumer. No global tenant review interface is exposed. */
public final class ReportIngestion {
    private final JpaUnitOfWork work;
    private final Clock clock;
    private final ReportMime.Limits limits;
    public ReportIngestion(JpaUnitOfWork work, Clock clock, ReportMime.Limits limits) {
        this.work=Objects.requireNonNull(work); this.clock=Objects.requireNonNull(clock); this.limits=Objects.requireNonNull(limits);
    }
    public void processMailbox(String mailbox) {
        work.requireOutsideTransaction();
        var pending=work.read(em -> rows(em,"select i.gmail_id from InboundWork i left join ReportDecision d on d.inbound_id=i.id where i.mailbox_id=? and i.disposition<>'IGNORED' and d.inbound_id is null order by i.ingest_sequence limit 100",mailbox));
        for(var row:pending) ingest(mailbox,(String)row.get("gmail_id"));
    }
    public void ingest(String mailbox,String gmailId) {
        work.requireOutsideTransaction();
        var input=work.read(em -> rows(em,"select * from InboundWork where mailbox_id=? and gmail_id=?",mailbox,gmailId).getFirst());
        if ("IGNORED".equals(input.get("disposition"))) return;
        String inbound=(String)input.get("id");
        var mime=ReportMime.parse((String)input.get("raw_mime_base64"),limits);
        String reason="MALFORMED_MIME".equals(input.get("quarantine_reason")) ? "MALFORMED_MIME" : mime.reason();
        var matches= reason!=null ? List.<Map<String,Object>>of() : work.read(em ->
                rows(em,"select j.*,r.campaign_id from OutboundJob j join CampaignResult r on r.id=j.simulation_id and r.organization_id=j.organization_id where j.state='SENT' and j.observed_message_id=?",mime.messageId())
                        .stream().filter(j -> mime.messageId().equals(j.get("observed_message_id"))).toList());
        Map<String,Object> match=matches.size()==1 ? matches.getFirst() : null;
        if (reason==null) reason=matches.isEmpty() ? "UNMATCHED_ID" : match==null ? "AMBIGUOUS_ID"
                : !mime.reporter().equals(ReplyMime.normalize((String)match.get("recipient"))) ? "WRONG_REPORTER" : null;
        if (reason!=null) {
            String rejected=reason;
            work.inTransaction(em -> {
                rows(em,"select id from InboundWork where id=? for update",inbound);
                if (rows(em,"select inbound_id from ReportDecision where inbound_id=?",inbound).isEmpty()) {
                    update(em,"insert into ReportDecision(inbound_id,reporter,embedded_message_id,reason,registered_at) values(?,?,?,?,?)",inbound,mime.reporter(),mime.messageId(),rejected,clock.instant());
                    update(em,"update InboundWork set quarantine_reason=? where id=?", "REPORT_"+rejected,inbound);
                }
                return null;
            });
            return;
        }
        Scope scope=new Scope(((Number)match.get("organization_id")).longValue(),((Number)match.get("campaign_id")).longValue(),((Number)match.get("simulation_id")).longValue());
        String outbound=(String)match.get("id");
        WorkOrdering.campaign(scope.campaignId(),() -> work.inTransaction(em -> {
            var orgs=new JpaOrganizationRepository(work);
            return orgs.inTransaction(scope.organizationId(),org -> {
                org.lockResult(scope.campaignId(),scope.simulationId());
                rows(em,"select id from InboundWork where id=? for update",inbound);
                if (!rows(em,"select inbound_id from ReportDecision where inbound_id=?",inbound).isEmpty()) return null;
                // Decision/evidence is persisted before the reducer; all writes share this transaction.
                update(em,"insert into ReportDecision(inbound_id,organization_id,simulation_id,reporter,embedded_message_id,outbound_id,reason,registered_at) values(?,?,?,?,?,?,?,?)",
                        inbound,scope.organizationId(),scope.simulationId(),mime.reporter(),mime.messageId(),outbound,"VERIFIED",clock.instant());
                var event=new SimulationObservationService(orgs,clock).record(scope.organizationId(),scope.campaignId(),scope.simulationId(),SimulationEventType.REPORTED,"ATTACHED_REPORT",inbound);
                update(em,"update ReportDecision set reason=?,event_id=?,registered_at=? where inbound_id=?",event.reason().name(),event.id(),event.registeredAt(),inbound);
                update(em,"update InboundWork set quarantine_reason='REPORT_PROCESSED' where id=?",inbound);
                return null;
            });
        }));
    }
}
