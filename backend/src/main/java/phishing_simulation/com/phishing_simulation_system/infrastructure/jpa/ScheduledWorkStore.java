package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Scope;
import phishing_simulation.com.phishing_simulation_system.service.campaign.WorkOrdering;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

/** Restricted operational discovery; no tenant data leaves the worker. */
public final class ScheduledWorkStore {
    private static final String READY = "i.ai_status='READY' and i.processing_disposition in ('ELIGIBLE','PAUSED') and not exists "
            + "(select 1 from InboundWork earlier where earlier.organization_id=i.organization_id and earlier.simulation_id=i.simulation_id "
            + "and earlier.input_sequence<i.input_sequence and earlier.processing_disposition in ('ELIGIBLE','PAUSED') "
            + "and not exists (select 1 from OutboundJob sent where sent.inbound_id=earlier.id and sent.organization_id=earlier.organization_id and sent.state='SENT'))";
    private final JpaUnitOfWork tx;
    public ScheduledWorkStore(JpaUnitOfWork tx) { this.tx = Objects.requireNonNull(tx); }
    public void requireOutsideTransaction() { tx.requireOutsideTransaction(); }
    public record Item(Scope scope, String jobId, String inputId) {}

    /** Keyset rotation prevents a paused, failed or blocked simulation starving later work. */
    public List<Scope> discover(long after, int limit, Instant now, boolean expiry) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("Batch must be 1..100");
        String pending = "exists (select 1 from OutboundJob j where j.organization_id=r.organization_id and j.simulation_id=r.id and j.state='PENDING')";
        String condition = expiry
                ? "c.ends_at<=? and (r.state not in ('COMPLETED','CANCELLED') or " + pending
                  + " or exists (select 1 from InboundWork i where i.organization_id=r.organization_id and i.simulation_id=r.id and i.ai_status='READY')"
                  + " or (r.closureReason='UNSENT_AT_EXPIRY' and exists (select 1 from OutboundJob j where j.organization_id=r.organization_id and j.simulation_id=r.id and j.initial_simulation_id is not null and j.state in ('SENDING','UNCERTAIN'))))"
                : "(exists (select 1 from OutboundJob j where j.organization_id=r.organization_id and j.simulation_id=r.id and j.state='SENDING' and j.lease_until<=?) "
                  + "or exists (select 1 from InboundWork i where i.organization_id=r.organization_id and i.simulation_id=r.id and i.claim_token is not null and i.lease_until<=?) "
                  + "or (c.status='ACTIVE' and c.starts_at<=? and c.ends_at>? and r.state not in ('COMPLETED','CANCELLED') and (" + pending
                  + " or exists (select 1 from InboundWork i where i.organization_id=r.organization_id and i.simulation_id=r.id and " + READY + "))))";
        return tx.read(em -> {
            String sql = "select r.organization_id,r.campaign_id,r.id from CampaignResult r join Campaign c on c.id=r.campaign_id and c.organization_id=r.organization_id where r.id>? and " + condition + " order by r.id limit ?";
            var found = expiry ? rows(em,sql,after,now,limit) : rows(em,sql,after,now,now,now,now,limit);
            return found.stream().map(r -> new Scope(((Number)r.get("organization_id")).longValue(),
                    ((Number)r.get("campaign_id")).longValue(),((Number)r.get("id")).longValue())).toList();
        });
    }
    public Optional<Item> next(Scope s) {
        return tx.read(em -> {
            var job = rows(em,"select j.id from OutboundJob j left join InboundWork i on i.id=j.inbound_id and i.organization_id=j.organization_id and i.simulation_id=j.simulation_id where j.organization_id=? and j.simulation_id=? and j.state='PENDING' order by case when j.inbound_id is null then 0 else 1 end,i.input_sequence,j.created_at,j.id limit 1",s.organizationId(),s.simulationId());
            if (!job.isEmpty()) return Optional.of(new Item(s,(String)job.getFirst().get("id"),null));
            var input = rows(em,"select i.id from InboundWork i where i.organization_id=? and i.simulation_id=? and " + READY + " order by i.input_sequence limit 1",s.organizationId(),s.simulationId());
            return input.isEmpty() ? Optional.empty() : Optional.of(new Item(s,null,(String)input.getFirst().get("id")));
        });
    }
    public void expire(Scope s, Instant now) {
        WorkOrdering.campaign(s.campaignId(),() -> tx.inTransaction(em -> {
            var result = new JpaOrganizationRepository(tx).inTransaction(s.organizationId(),org -> org.lockResult(s.campaignId(),s.simulationId()));
            if (now.isBefore(result.getCampaign().getSchedule().getEndsAt())) return null;
            boolean unknown = !rows(em,"select id from OutboundJob where organization_id=? and simulation_id=? and initial_simulation_id is not null and state in ('SENDING','UNCERTAIN')",s.organizationId(),s.simulationId()).isEmpty();
            if (unknown) result.expireUncertainDelivery(now); else result.expire(now);
            for (var input : rows(em,"select id from InboundWork where organization_id=? and simulation_id=? and ai_status='READY' order by input_sequence limit 20",s.organizationId(),s.simulationId())) {
                JpaDurableWorkRepository.retryResult(em,s,(String)input.get("id"),"AI","SUPPRESSED");
                update(em,"update InboundWork set ai_status='SUPPRESSED',updated_at=? where id=? and organization_id=? and simulation_id=?",now,input.get("id"),s.organizationId(),s.simulationId());
            }
            // FAILED here means known unsent cancellation, never provider rejection or employee failure.
            for (var job : rows(em,"select id from OutboundJob where organization_id=? and simulation_id=? and state='PENDING' order by id limit 20",s.organizationId(),s.simulationId())) {
                String id = (String)job.get("id");
                JpaDurableWorkRepository.retryResult(em,s,id,"DELIVERY","SUPPRESSED");
                update(em,"update OutboundJob set state='FAILED',last_error='CANCELLED_AT_EXPIRY',updated_at=? where id=? and organization_id=? and simulation_id=?",now,id,s.organizationId(),s.simulationId());
                update(em,"insert into WorkTechnicalEvent(organization_id,simulation_id,sequence_number,registered_at,state,reference_id,reason) values(?,?,?,?,?,?,?)",
                        s.organizationId(),s.simulationId(),result.nextEventSequence(),now,"CANCELLED_AT_EXPIRY",id,"Known unsent work expired");
            }
            return null;
        }));
    }
    /** Results close in bounded batches before the campaign is finalized. Includes empty campaigns. */
    public void completeExpired(Instant now, int limit) {
        var campaigns = tx.read(em -> rows(em,"select c.id,c.organization_id from Campaign c where c.ends_at<=? and c.status in ('ACTIVE','PAUSED') and not exists (select 1 from CampaignResult r where r.campaign_id=c.id and r.state not in ('COMPLETED','CANCELLED')) order by c.id limit ?",now,limit));
        for (var row : campaigns) {
            long id = ((Number)row.get("id")).longValue(), org = ((Number)row.get("organization_id")).longValue();
            WorkOrdering.campaign(id,() -> tx.inTransaction(em -> {
                var c = em.createQuery("select c from Campaign c where c.id=:id and c.organization.id=:org",Campaign.class)
                        .setParameter("id",id).setParameter("org",org).setLockMode(LockModeType.PESSIMISTIC_WRITE).getSingleResult();
                if ((c.getStatus()==CampaignStatus.ACTIVE || c.getStatus()==CampaignStatus.PAUSED) && !now.isBefore(c.getSchedule().getEndsAt())
                        && rows(em,"select id from CampaignResult where campaign_id=? and organization_id=? and state not in ('COMPLETED','CANCELLED') limit 1",id,org).isEmpty()) c.recordCompletion(now);
                return null;
            }));
        }
    }
}
