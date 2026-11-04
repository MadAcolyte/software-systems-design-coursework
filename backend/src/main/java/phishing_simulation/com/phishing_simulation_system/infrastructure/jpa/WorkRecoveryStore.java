package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;
import phishing_simulation.com.phishing_simulation_system.service.campaign.WorkOrdering;

import java.time.Instant;
import java.util.*;
import phishing_simulation.com.phishing_simulation_system.api.WorkRecovery;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.*;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

public final class WorkRecoveryStore {
    private final JpaUnitOfWork tx;
    public WorkRecoveryStore(JpaUnitOfWork tx) { this.tx=tx; }
    public void requireOutsideTransaction() { tx.requireOutsideTransaction(); }
    /** Safe details for task21 result history composition. */
    public List<WorkRecovery.Status> statuses(ActorContext actor,long campaign,long result) {
        return new JpaOrganizationRepository(tx).read(actor.organizationId(),org -> {
            org.requireAnalystCampaign(actor,campaign);
            if (org.result(campaign,result).isEmpty()) throw new ResourceNotFoundException();
            return tx.read(em -> {
                List<WorkRecovery.Status> statuses=new ArrayList<>();
                for (var row:rows(em,"select id,state,attempts from OutboundJob where organization_id=? and simulation_id=? order by created_at,id",actor.organizationId(),result)) {
                    var attempts=rows(em,"select status,attempted_at from WorkReconciliation where outbound_id=? order by attempted_at desc,id desc",row.get("id"));
                    statuses.add(new WorkRecovery.Status((String)row.get("id"),"DELIVERY",(String)row.get("state"),((Number)row.get("attempts")).intValue(),
                            attempts.isEmpty() ? null : (String)attempts.getFirst().get("status"),attempts.size(),attempts.isEmpty() ? null : (Instant)attempts.getFirst().get("attempted_at")));
                }
                for (var row:rows(em,"select id,ai_status,attempts from InboundWork where organization_id=? and simulation_id=? order by input_sequence,id",actor.organizationId(),result))
                    statuses.add(new WorkRecovery.Status((String)row.get("id"),"AI",(String)row.get("ai_status"),((Number)row.get("attempts")).intValue(),null,0,null));
                return List.copyOf(statuses);
            });
        });
    }
    public WorkRecovery.Retry retry(ActorContext actor,long resultId,String id,boolean ai,String reason,Instant now) {
        if (reason==null || reason.isBlank() || reason.length()>500) throw new IllegalArgumentException("Reason must contain 1..500 characters");
        // Resolve only inside the authenticated organization, then lock campaign and result in shared order.
        long campaign=tx.read(em -> em.createQuery("select r.campaign.id from CampaignResult r where r.id=:id and r.organization.id=:org",Long.class)
                .setParameter("id",resultId).setParameter("org",actor.organizationId()).getResultStream().findFirst().orElseThrow(ResourceNotFoundException::new));
        var audit=WorkOrdering.campaign(campaign,() -> tx.inTransaction(em -> {
            var orgs=new JpaOrganizationRepository(tx);
            var r=orgs.inTransaction(actor.organizationId(),s -> s.lockResult(campaign,resultId));
            orgs.inTransaction(actor.organizationId(),s -> s.requireAnalystCampaign(actor,campaign));
            String table=ai ? "InboundWork" : "OutboundJob";
            var row=rows(em,"select * from "+table+" where id=? and organization_id=? and simulation_id=?",id,actor.organizationId(),resultId)
                    .stream().findFirst().orElseThrow(ResourceNotFoundException::new);
            boolean eligible=eligibility(em,r,row,ai,now).eligible();
            String auditId=UUID.randomUUID().toString(), kind=ai ? "AI" : "DELIVERY", outcome=eligible ? "QUEUED" : "REJECTED";
            update(em,"insert into WorkRetry(id,organization_id,simulation_id,actor_id,requested_at,work_kind,reference_id,reason,result) values(?,?,?,?,?,?,?,?,?)",
                    auditId,actor.organizationId(),resultId,actor.userId(),now,kind,id,reason.strip(),outcome);
            if (eligible) {
                if (ai) update(em,"update InboundWork set ai_status='READY',updated_at=? where id=? and organization_id=? and simulation_id=?",now,id,actor.organizationId(),resultId);
                else update(em,"update OutboundJob set state='PENDING',confirmed_failure=false,updated_at=? where id=? and organization_id=? and simulation_id=?",now,id,actor.organizationId(),resultId);
            }
            return new WorkRecovery.Retry(auditId,resultId,kind,id,actor.userId(),now,reason.strip(),outcome);
        }));
        if (audit.result().equals("REJECTED")) throw new IllegalStateException("Work is not eligible for retry");
        return audit;
    }
    /** Shared by read DTOs and the locked retry mutation; reasons contain no provider text. */
    static phishing_simulation.com.phishing_simulation_system.api.ResultHistory.RetryEligibility eligibility(
            jakarta.persistence.EntityManager em, CampaignResult r, Map<String,Object> row, boolean ai, Instant now) {
        String reason=null;
        var all=rows(em,"select id,inbound_id,state from OutboundJob where organization_id=? and simulation_id=?",r.getOrganization().getId(),r.getId());
        if (r.isCompleted() || r.getState()==SimulationState.CANCELLED) reason="RESULT_CLOSED";
        else if (!r.getCampaign().getSchedule().contains(now)) reason="OUTSIDE_WINDOW";
        else if (r.getCampaign().getStatus()!=CampaignStatus.ACTIVE) reason="CAMPAIGN_NOT_ACTIVE";
        else if (all.stream().anyMatch(j -> "SENDING".equals(j.get("state")) || "UNCERTAIN".equals(j.get("state")))) reason="DELIVERY_UNRESOLVED";
        else if (!rows(em,"select id from InboundWork where organization_id=? and simulation_id=? and claim_token is not null",r.getOrganization().getId(),r.getId()).isEmpty()) reason="AI_CLAIMED";
        boolean reply=ai || row.get("inbound_id")!=null;
        if (reason==null && reply) {
            if (r.getSentAt()==null || all.stream().noneMatch(j -> j.get("inbound_id")==null && "SENT".equals(j.get("state")))) reason="INITIAL_SEND_UNCONFIRMED";
            else if (all.stream().filter(j -> j.get("inbound_id")!=null && ("SENT".equals(j.get("state")) || "PENDING".equals(j.get("state")))).count()>=5) reason="REPLY_LIMIT";
        }
        if (reason==null && ai && !("INPUT_COMMITTED".equals(row.get("stage")) && "FAILED".equals(row.get("ai_status"))
                && row.get("chat_message_id")!=null && row.get("processing_disposition")!=null
                && all.stream().noneMatch(j -> row.get("id").equals(j.get("inbound_id"))))) reason="AI_NOT_RETRYABLE";
        if (reason==null && !ai) {
            Object confirmed=row.get("confirmed_failure");
            if (!("FAILED".equals(row.get("state")) && (Boolean.TRUE.equals(confirmed) || confirmed instanceof Number n && n.intValue()!=0)
                    && row.get("claim_token")==null && row.get("mime_base64")!=null && (reply || r.getSentAt()==null))) reason="DELIVERY_NOT_CONFIRMED_FAILED";
        }
        return new phishing_simulation.com.phishing_simulation_system.api.ResultHistory.RetryEligibility(reason==null,reason==null ? "ELIGIBLE" : reason);
    }
    public List<Job> uncertain(long after,int limit) {
        return tx.read(em -> rows(em,"select distinct simulation_id,organization_id from OutboundJob where state='UNCERTAIN' and simulation_id>? order by simulation_id limit ?",after,limit)
                .stream().flatMap(row -> {
                    long result=((Number)row.get("simulation_id")).longValue(), org=((Number)row.get("organization_id")).longValue();
                    long campaign=em.createQuery("select r.campaign.id from CampaignResult r where r.id=:id and r.organization.id=:org",Long.class).setParameter("id",result).setParameter("org",org).getSingleResult();
                    return new JpaDurableWorkRepository(tx).jobs(new Scope(org,campaign,result)).stream().filter(j -> j.state()==Delivery.UNCERTAIN);
                }).toList());
    }
    public void reconcile(Job snapshot,phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender.Receipt receipt,String status,Instant now) {
        var s=snapshot.scope();
        WorkOrdering.campaign(s.campaignId(),() -> tx.inTransaction(em -> {
            new JpaOrganizationRepository(tx).inTransaction(s.organizationId(),org -> org.lockResult(s.campaignId(),s.simulationId()));
            var jobs=new JpaDurableWorkRepository(tx);
            var current=jobs.job(s,snapshot.id()).orElseThrow(ResourceNotFoundException::new);
            if (current.state()!=Delivery.UNCERTAIN || current.attempts()!=snapshot.attempts()) return null;
            if (receipt!=null) jobs.confirmMail(new Claim(current.id(),null,current),receipt,now);
            update(em,"insert into WorkReconciliation(outbound_id,attempted_at,status) values(?,?,?)",snapshot.id(),now,status);
            if (receipt==null) update(em,"update OutboundJob set review_required=true,last_error=?,updated_at=? where id=?",status,now,snapshot.id());
            return null;
        }));
    }
}
