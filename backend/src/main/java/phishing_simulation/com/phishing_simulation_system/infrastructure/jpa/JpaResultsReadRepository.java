package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.*;
import java.util.function.BiFunction;
import phishing_simulation.com.phishing_simulation_system.api.ResultHistory.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.domain.repository.*;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

/** Read projections over the persisted event/work ledger. No provider calls or entity serialization. */
public final class JpaResultsReadRepository implements ResultsReadRepository {
    public static final int HISTORY_LIMIT=500;
    private final JpaUnitOfWork tx;
    public JpaResultsReadRepository(JpaUnitOfWork tx) { this.tx=tx; }
    private void authorize(OrganizationRepository.Scope org,ActorContext actor,long campaign,boolean detailed) {
        if (!detailed && actor.role()==UserRole.CYBERSECURITY_MANAGER) org.requireManagerCampaign(actor,campaign);
        else org.requireAnalystCampaign(actor,campaign);
    }
    private <T> T campaign(ActorContext actor,long campaign,BiFunction<EntityManager,OrganizationRepository.Scope,T> action) {
        return tx.inTransaction(em -> new JpaOrganizationRepository(tx).read(actor.organizationId(),org -> {
            authorize(org,actor,campaign,false);
            return action.apply(em,org);
        }));
    }
    private <T> T result(ActorContext actor,long result,boolean detailed,BiFunction<EntityManager,OrganizationRepository.ResultView,T> action) {
        return tx.inTransaction(em -> new JpaOrganizationRepository(tx).read(actor.organizationId(),org -> {
            long campaign=em.createQuery("select r.campaign.id from CampaignResult r where r.id=:id and r.organization.id=:org",Long.class)
                    .setParameter("id",result).setParameter("org",actor.organizationId()).getResultStream().findFirst().orElseThrow(ResourceNotFoundException::new);
            authorize(org,actor,campaign,detailed);
            return action.apply(em,org.result(campaign,result).orElseThrow(ResourceNotFoundException::new));
        }));
    }
    public Summary summary(ActorContext actor,long campaign) {
        return campaign(actor,campaign,(em,org) -> {
            var counts=rows(em,"select count(*) targeted, sum(case when r.sentAt is not null then 1 else 0 end) confirmed_sent, "
                    +"sum(case when r.outcome='UNDETERMINED' and r.state<>'CANCELLED' then 1 else 0 end) undetermined, "
                    +"sum(case when r.outcome='FAILED' then 1 else 0 end) failed, "
                    +"sum(case when r.outcome='SUCCESSFUL_DETECTION' then 1 else 0 end) detected, "
                    +"sum(case when r.outcome='NO_RESPONSE' then 1 else 0 end) no_response, "
                    +"sum(case when r.state='CANCELLED' then 1 else 0 end) cancelled "
                    +"from CampaignResult r join User u on u.id=r.employee_id and u.organization_id=r.organization_id where r.organization_id=? and r.campaign_id=?",actor.organizationId(),campaign).getFirst();
            long deliveryFailed=technicalCount(em,actor,campaign,"OutboundJob","w.state='FAILED' and coalesce(w.last_error,'')<>'CANCELLED_AT_EXPIRY' and coalesce(w.last_error,'') not like 'SUPPRESSED:%'");
            long uncertain=technicalCount(em,actor,campaign,"OutboundJob","w.state='UNCERTAIN'");
            long aiFailed=technicalCount(em,actor,campaign,"InboundWork","w.ai_status='FAILED'");
            return new Summary(n(counts,"targeted"),n(counts,"confirmed_sent"),n(counts,"undetermined"),n(counts,"failed"),n(counts,"detected"),n(counts,"no_response"),n(counts,"cancelled"),deliveryFailed,uncertain,aiFailed);
        });
    }
    public Execution execution(ActorContext actor,long campaign,Instant now) {
        return campaign(actor,campaign,(em,org) -> {
            Campaign c=org.requireAnalystCampaign(actor,campaign);
            var snapshots=rows(em,"select w.subject_snapshot,w.scenario,w.persona from OutboundJob w join CampaignResult r on r.id=w.simulation_id and r.organization_id=w.organization_id where w.organization_id=? and r.campaign_id=? and w.initial_simulation_id is not null order by w.created_at,w.id limit 1",actor.organizationId(),campaign);
            var counts=rows(em,"select sum(case when w.state='PENDING' then 1 else 0 end) pending, sum(case when w.state='SENDING' then 1 else 0 end) sending from OutboundJob w join CampaignResult r on r.id=w.simulation_id and r.organization_id=w.organization_id where w.organization_id=? and r.campaign_id=?",actor.organizationId(),campaign).getFirst();
            boolean window=!now.isBefore(c.getSchedule().getStartsAt()) && now.isBefore(c.getSchedule().getEndsAt()) && !c.getTargets().isEmpty();
            boolean draft=c.getStatus()==CampaignStatus.DRAFT, active=c.getStatus()==CampaignStatus.ACTIVE, paused=c.getStatus()==CampaignStatus.PAUSED;
            var t=c.getTemplate();
            return new Execution(preview(snapshots.isEmpty()?t.getSubjectLine():s(snapshots.getFirst(),"subject_snapshot")),
                    preview(snapshots.isEmpty()?t.getScenario():s(snapshots.getFirst(),"scenario")),
                    preview(snapshots.isEmpty()?t.getPersona():s(snapshots.getFirst(),"persona")),!snapshots.isEmpty(),
                    n(counts,"pending"),n(counts,"sending"),draft && window,active,paused && window,(active || paused) && !org.hasUncertainDelivery(campaign));
        });
    }
    private static String preview(String value) { return value==null ? "" : value.substring(0,Math.min(300,value.length())); }
    private long technicalCount(EntityManager em,ActorContext actor,long campaign,String table,String predicate) {
        return n(rows(em,"select count(distinct w.simulation_id) n from "+table+" w join CampaignResult r on r.id=w.simulation_id and r.organization_id=w.organization_id "
                +"join User u on u.id=r.employee_id and u.organization_id=r.organization_id where w.organization_id=? and r.campaign_id=? and "+predicate,actor.organizationId(),campaign).getFirst(),"n");
    }
    public Page<OrganizationRepository.ResultView> results(ActorContext actor,long campaign,long afterId,int limit) {
        if (afterId<0 || limit<1 || limit>100) throw new IllegalArgumentException("afterId must be nonnegative and limit must be 1..100");
        return campaign(actor,campaign,(em,org) -> {
            var results=em.createQuery("select r from CampaignResult r join r.targetEmployee u where r.organization.id=:org and u.organization.id=:org and r.campaign.id=:campaign and r.id>:after order by r.id",CampaignResult.class)
                    .setParameter("org",actor.organizationId()).setParameter("campaign",campaign).setParameter("after",afterId).setMaxResults(limit+1).getResultList();
            return page(results.stream().map(r -> new OrganizationRepository.ResultView(r.getId(),campaign,r.getTargetEmployee().getId(),r.getState(),r.getOutcome(),r.getSentAt(),r.getCompletedAt())).toList(),limit);
        });
    }
    public OrganizationRepository.ResultView result(ActorContext actor,long id) { return result(actor,id,false,(em,r) -> r); }
    private List<Map<String,Object>> history(EntityManager em,String table,String order,long org,long result) {
        return rows(em,"select * from "+table+" where organization_id=? and simulation_id=?"+(table.equals("InboundWork") ? " and chat_message_id is not null" : "")+" order by "+order+" limit "+(HISTORY_LIMIT+1),org,result);
    }
    private long sequence(EntityManager em,long org,long result,String reference,Instant time) {
        var row=rows(em,"select min(sequence_number) n from WorkTechnicalEvent where organization_id=? and simulation_id=? and reference_id=? and registered_at=?",org,result,reference,time).getFirst();
        return row.get("n")==null ? Long.MAX_VALUE : n(row,"n");
    }
    private long attemptSequence(EntityManager em,long org,long result,String inbound,long attempt) {
        var events=rows(em,"select sequence_number from WorkTechnicalEvent where organization_id=? and simulation_id=? and reference_id=? and state in ('AI_GENERATED','AI_REJECTED','AI_FAILED','AI_INTERRUPTED') order by sequence_number limit 1 offset ?",org,result,inbound,attempt-1);
        return events.isEmpty() ? Long.MAX_VALUE : n(events.getFirst(),"sequence_number");
    }
    public Page<Message> conversation(ActorContext actor,long id) {
        return result(actor,id,true,(em,r) -> {
            long org=actor.organizationId();
            List<Message> messages=new ArrayList<>();
            for (var row:history(em,"InboundWork","registered_at,input_sequence,id",org,id)) {
                if (row.get("chat_message_id")==null) continue; // attached reports are in the event/review routes
                messages.add(new Message(s(row,"id"),"INBOUND","EMPLOYEE",s(row,"content"),s(row,"stage"),"GMAIL",t(row,"received_at"),t(row,"registered_at"),null,n(row,"input_sequence"),null));
            }
            for (var row:history(em,"AiAttempt","coalesce(completed_at,started_at),inbound_id,attempt_number",org,id)) {
                Instant created=t(row,"completed_at")==null ? t(row,"started_at") : t(row,"completed_at");
                messages.add(new Message(s(row,"id"),"CANDIDATE","AI_ATTEMPT",s(row,"candidate"),s(row,"disposition")==null ? "RUNNING" : s(row,"disposition"),"GEMINI",null,created,null,
                        attemptSequence(em,org,id,s(row,"inbound_id"),n(row,"attempt_number")),safeError(row,"AI_ATTEMPT_FAILED")));
            }
            for (var row:history(em,"OutboundJob","created_at,id",org,id)) {
                Instant created=t(row,"created_at");
                messages.add(new Message(s(row,"id"),"OUTBOUND",row.get("inbound_id")==null ? "INITIAL_EMAIL" : "AI_REPLY",
                        row.get("rendered_body")==null ? s(row,"body_snapshot") : s(row,"rendered_body"),s(row,"state"),"GMAIL",null,created,t(row,"sent_at"),
                        sequence(em,org,id,s(row,"id"),created),safeError(row,"DELIVERY_PROBLEM")));
            }
            messages.sort(Comparator.comparing(Message::createdAt,Comparator.nullsLast(Comparator.naturalOrder())).thenComparingLong(Message::eventSequence).thenComparing(Message::kind).thenComparing(Message::id));
            return page(messages,HISTORY_LIMIT);
        });
    }
    public Page<Event> events(ActorContext actor,long id) {
        return result(actor,id,true,(em,r) -> {
            List<Event> events=new ArrayList<>();
            for (var row:history(em,"SimulationEvent","sequenceNumber",actor.organizationId(),id))
                events.add(new Event(n(row,"sequencenumber"),t(row,"registeredat"),s(row,"type"),s(row,"disposition"),s(row,"reason")));
            for (var row:history(em,"WorkTechnicalEvent","sequence_number",actor.organizationId(),id))
                events.add(new Event(n(row,"sequence_number"),t(row,"registered_at"),"TECHNICAL",s(row,"state"),row.get("reason")==null ? null : "TECHNICAL_STATUS_RECORDED"));
            var closure=rows(em,"select closureReason,completedAt from CampaignResult where organization_id=? and id=?",actor.organizationId(),id).getFirst();
            if (closure.get("closurereason")!=null) events.add(new Event(0,t(closure,"completedat"),"CLOSURE",r.state().name(),s(closure,"closurereason")));
            events.sort(Comparator.comparing(Event::registeredAt).thenComparingLong(Event::sequence));
            return page(events,HISTORY_LIMIT);
        });
    }
    public Page<Work> work(ActorContext actor,long id,Instant now) {
        return result(actor,id,true,(em,view) -> {
            CampaignResult r=em.createQuery("select r from CampaignResult r where r.id=:id and r.organization.id=:org and r.campaign.id=:campaign",CampaignResult.class)
                    .setParameter("id",id).setParameter("org",actor.organizationId()).setParameter("campaign",view.campaignId()).getSingleResult();
            List<Work> work=new ArrayList<>();
            for (boolean ai:List.of(false,true)) for (var row:history(em,ai ? "InboundWork" : "OutboundJob",ai ? "input_sequence,id" : "created_at,id",actor.organizationId(),id)) {
                if (ai && row.get("chat_message_id")==null) continue;
                var reconciliations=ai ? List.<Map<String,Object>>of() : rows(em,"select status,attempted_at from WorkReconciliation where outbound_id=? order by attempted_at desc,id desc limit 1",row.get("id"));
                int count=ai ? 0 : (int)n(rows(em,"select count(*) n from WorkReconciliation where outbound_id=?",row.get("id")).getFirst(),"n");
                work.add(new Work(s(row,"id"),ai ? "AI" : "DELIVERY",s(row,ai ? "ai_status" : "state"),(int)n(row,"attempts"),safeError(row,ai ? "AI_PROCESSING_PROBLEM" : "DELIVERY_PROBLEM"),
                        WorkRecoveryStore.eligibility(em,r,row,ai,now),reconciliations.isEmpty() ? null : s(reconciliations.getFirst(),"status"),count,reconciliations.isEmpty() ? null : t(reconciliations.getFirst(),"attempted_at")));
            }
            return page(work,HISTORY_LIMIT);
        });
    }
    private static String safeError(Map<String,Object> row,String code) { return row.get("last_error")==null ? null : code; }
    private static long n(Map<String,Object> row,String key) { return row.get(key)==null ? 0 : ((Number)row.get(key)).longValue(); }
    private static String s(Map<String,Object> row,String key) { return (String)row.get(key); }
    private static Instant t(Map<String,Object> row,String key) { return (Instant)row.get(key); }
    private static <T> Page<T> page(List<T> items,int limit) { return new Page<>(items.subList(0,Math.min(limit,items.size())),items.size()>limit); }
}
