package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.api.ReportReview;
import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import java.time.Instant;
import java.util.List;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

/** Detailed review uses the existing active, assigned analyst authorization boundary. */
public final class ReportReviewStore {
    private final JpaUnitOfWork work;
    public ReportReviewStore(JpaUnitOfWork work) { this.work=work; }
    public phishing_simulation.com.phishing_simulation_system.api.ResultHistory.Page<ReportReview> rejected(ActorContext actor,Long campaignId) {
        return new JpaOrganizationRepository(work).read(actor.organizationId(),org -> {
            org.requireActor(actor,phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole.CYBERSECURITY_ANALYST);
            if (campaignId!=null) org.requireAnalystCampaign(actor,campaignId);
            return work.read(em -> {
                var items=rows(em,"select d.* from ReportDecision d join CampaignResult r on r.id=d.simulation_id and r.organization_id=d.organization_id "
                        +"join Campaign c on c.id=r.campaign_id and c.organization_id=r.organization_id "
                        +"join User u on u.id=r.employee_id and u.organization_id=r.organization_id "
                        +"where d.organization_id=? and c.analyst_id=? and d.reason<>'FIRST_ACTION' "
                        +(campaignId==null ? "" : "and c.id=? ")+"order by d.registered_at,d.inbound_id limit 101",
                        campaignId==null ? new Object[]{actor.organizationId(),actor.userId()} : new Object[]{actor.organizationId(),actor.userId(),campaignId})
                        .stream().map(r -> new ReportReview((String)r.get("inbound_id"),((Number)r.get("simulation_id")).longValue(),(String)r.get("reporter"),(String)r.get("embedded_message_id"),(String)r.get("outbound_id"),(String)r.get("reason"),(Instant)r.get("registered_at"),r.get("event_id")==null?null:((Number)r.get("event_id")).longValue())).toList();
                return new phishing_simulation.com.phishing_simulation_system.api.ResultHistory.Page<>(items.subList(0,Math.min(100,items.size())),items.size()>100);
            });
        });
    }
    public List<ReportReview> list(ActorContext actor,long campaignId) {
        return new JpaOrganizationRepository(work).read(actor.organizationId(),org -> {
            org.requireAnalystCampaign(actor,campaignId);
            return work.read(em -> rows(em,"select d.* from ReportDecision d join CampaignResult r on r.id=d.simulation_id and r.organization_id=d.organization_id where d.organization_id=? and r.campaign_id=? order by d.registered_at,d.inbound_id limit 100",actor.organizationId(),campaignId)
                    .stream().map(r -> new ReportReview((String)r.get("inbound_id"),((Number)r.get("simulation_id")).longValue(),(String)r.get("reporter"),(String)r.get("embedded_message_id"),(String)r.get("outbound_id"),(String)r.get("reason"),(Instant)r.get("registered_at"),r.get("event_id")==null?null:((Number)r.get("event_id")).longValue())).toList());
        });
    }
    /** Restricted operational aggregate only. Never returned by tenant APIs. */
    public long unassignedCount() {
        return work.read(em -> ((Number)rows(em,"select count(*) as n from ReportDecision where organization_id is null").getFirst().get("n")).longValue());
    }
}
