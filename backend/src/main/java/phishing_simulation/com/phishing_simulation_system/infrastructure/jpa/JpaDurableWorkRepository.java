package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;
import phishing_simulation.com.phishing_simulation_system.service.campaign.WorkOrdering;

import jakarta.persistence.*;
import phishing_simulation.com.phishing_simulation_system.ai.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.communication.*;
import java.time.*;
import java.util.*;
import java.util.function.BiFunction;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

/** Durable worker persistence. No provider callbacks or process-global session state. */
public final class JpaDurableWorkRepository implements DurableWorkRepository {
    private final JpaUnitOfWork work;
    public JpaDurableWorkRepository(JpaUnitOfWork work) { this.work = Objects.requireNonNull(work); }
    private <T> T locked(Scope scope, BiFunction<EntityManager, CampaignResult,T> action) {
        return WorkOrdering.campaign(scope.campaignId(), () -> work.inTransaction(em -> {
            var r = new JpaOrganizationRepository(work).inTransaction(scope.organizationId(),
                    s -> s.lockResult(scope.campaignId(), scope.simulationId()));
            return action.apply(em, r);
        }));
    }
    private static String id() { return UUID.randomUUID().toString(); }
    static void retryResult(EntityManager em, Scope s, String id, String kind, String result) {
        update(em,"update WorkRetry set result=? where organization_id=? and simulation_id=? and reference_id=? and work_kind=? and result in ('QUEUED','RUNNING','UNCERTAIN')",
                result,s.organizationId(),s.simulationId(),id,kind);
    }
    private static String text(Map<String,Object> row, String key) { return (String)row.get(key); }
    private static Instant time(Map<String,Object> row, String key) { return (Instant)row.get(key); }
    private static int number(Map<String,Object> row, String key) { return ((Number)row.get(key)).intValue(); }
    private static Job view(Scope s, Map<String,Object> r) {
        return new Job(text(r,"id"),s,text(r,"inbound_id"),text(r,"recipient"),text(r,"scenario"),text(r,"persona"),
                text(r,"subject_snapshot"),text(r,"body_snapshot"),text(r,"rendered_subject"),text(r,"rendered_body"),
                text(r,"message_id"),text(r,"reference_ids"),text(r,"mailbox_id"),text(r,"gmail_id"),text(r,"thread_id"),
                Delivery.valueOf(text(r,"state")),number(r,"attempts"),text(r,"claim_token"),time(r,"lease_until"),
                time(r,"created_at"),time(r,"validated_at"),time(r,"sent_at"),text(r,"last_error"),
                text(r,"observed_message_id"),text(r,"request_mailbox_id"),text(r,"send_thread_id"),
                text(r,"in_reply_to"),text(r,"mime_base64"),Boolean.TRUE.equals(r.get("review_required"))
                    || r.get("review_required") instanceof Number n && n.intValue() != 0);
    }
    private static boolean flag(Map<String,Object> row, String key) {
        return Boolean.TRUE.equals(row.get(key)) || row.get(key) instanceof Number n && n.intValue() != 0;
    }
    private static void event(EntityManager em, CampaignResult r, Instant now, String state, String ref, String reason) {
        update(em,"insert into WorkTechnicalEvent(organization_id,simulation_id,sequence_number,registered_at,state,reference_id,reason) values(?,?,?,?,?,?,?)",
                r.getOrganization().getId(),r.getId(),r.nextEventSequence(),now,state,ref,reason);
    }
    public List<TechnicalEvent> technicalEvents(Scope s) {
        return locked(s,(em,r) -> rows(em,"select * from WorkTechnicalEvent where organization_id=? and simulation_id=? order by sequence_number",
                s.organizationId(),s.simulationId()).stream().map(v -> new TechnicalEvent(((Number)v.get("sequence_number")).longValue(),
                time(v,"registered_at"),text(v,"state"),text(v,"reference_id"),text(v,"reason"))).toList());
    }
    public List<Attempt> attempts(Scope s) {
        return locked(s,(em,r) -> rows(em,"select * from AiAttempt where organization_id=? and simulation_id=? order by started_at,inbound_id,attempt_number",
                s.organizationId(),s.simulationId()).stream().map(v -> {
            String disposition = text(v,"disposition");
            AiAttempt evidence = disposition == null ? null : new AiAttempt(text(v,"candidate"),text(v,"normalized_candidate"),
                    AiAttempt.Disposition.valueOf(disposition),text(v,"last_error"),text(v,"model"),time(v,"started_at"),time(v,"completed_at"),
                    time(v,"generation_finished_at"),time(v,"review_started_at"),v.get("failure_kind") == null ? null : ProviderFailure.Kind.valueOf(text(v,"failure_kind")),
                    flag(v,"recoverable"),v.get("scenario_relevant") == null ? null : new AiReviewer.Review(flag(v,"scenario_relevant"),
                    flag(v,"persona_consistent"),flag(v,"within_boundaries"),text(v,"review")));
            return new Attempt(text(v,"inbound_id"),number(v,"attempt_number"),evidence,
                    disposition == null ? (v.get("completed_at") == null ? "RUNNING" : flag(v,"approved") ? "LEGACY_ACCEPTED" : "LEGACY_FAILED") : disposition);
        }).toList());
    }
    private static boolean closed(CampaignResult r, Instant now) {
        return r.isCompleted() || r.getState() == SimulationState.CANCELLED
                || !now.isBefore(r.getCampaign().getSchedule().getEndsAt())
                || r.getCampaign().getStatus() == CampaignStatus.COMPLETED;
    }
    public Optional<Job> completeReply(Scope s, String id, String token, AiAttempt a, Instant now) {
        Objects.requireNonNull(a);
        return locked(s,(em,r) -> {
            Input in = input(em,s,id);
            if (in.stage() == Stage.VALIDATED) return jobs(s).stream().filter(j -> id.equals(j.inboundId())).findFirst();
            if (token == null || !token.equals(in.claimToken())) throw new IllegalStateException("Stale AI claim");
            // A late response may retain evidence while it still owns the fence. Recovery revokes ownership.
            // Recheck acceptance at the durable boundary, even for an incorrectly composed client.
            if (a.accepted() && (a.normalizedCandidate() == null || !new CandidateValidator().validate(a.normalizedCandidate()).valid()
                    || a.review() == null || !a.review().approved())) throw new IllegalArgumentException("Validated evidence required");
            if (r.getSentAt() != null) r.expire(now);
            boolean suppressed = a.accepted() && (closed(r,now) || sentCount(em,s) >= 5);
            // Completion reacquires and refreshes the scoped lock; retain the expiry mutation first.
            em.flush();
            var job = completeAi(s,id,token,a.normalizedCandidate(),a.review() == null ? null : a.review().reason(),
                    a.accepted() && !suppressed,a.accepted() ? null : a.safeReason(),now,true);
            var review = a.review();
            update(em,"update AiAttempt set approved=?,candidate=?,normalized_candidate=?,disposition=?,model=?,started_at=?,completed_at=?,generation_finished_at=?,review_started_at=?,failure_kind=?,recoverable=?,scenario_relevant=?,persona_consistent=?,within_boundaries=?,last_error=? where inbound_id=? and claim_token=? and organization_id=? and simulation_id=?",
                    a.accepted(),a.candidate(),a.normalizedCandidate(),a.disposition().name(),a.model(),a.startedAt(),a.finishedAt(),a.generationFinishedAt(),a.reviewStartedAt(),
                    a.failure() == null ? null : a.failure().name(),a.recoverable(),review == null ? null : review.scenarioRelevant(),
                    review == null ? null : review.personaConsistent(),review == null ? null : review.withinSimulationBoundaries(),a.safeReason(),id,token,s.organizationId(),s.simulationId());
            String status = suppressed ? "SUPPRESSED" : a.accepted() ? "PREPARED" : "FAILED";
            retryResult(em,s,id,"AI",status);
            update(em,"update InboundWork set ai_status=? where id=? and organization_id=? and simulation_id=?",status,id,s.organizationId(),s.simulationId());
            String eventState = switch (a.disposition()) {
                case ACCEPTED -> "AI_GENERATED";
                case DETERMINISTIC_REJECTED, SEMANTIC_REJECTED -> "AI_REJECTED";
                case GENERATION_FAILED, REVIEW_FAILED -> "AI_FAILED";
            };
            event(em,r,now,eventState,id,a.safeReason());
            event(em,r,now,status,id,suppressed ? (closed(r,now) ? processing(r,now) : "REPLY_LIMIT") : a.safeReason());
            return job;
        });
    }
    private static final String JOB = "select * from OutboundJob where organization_id=? and simulation_id=? and id=?";
    private static Optional<Job> find(EntityManager em, Scope s, String id) {
        return rows(em,JOB,s.organizationId(),s.simulationId(),id).stream().findFirst().map(r -> view(s,r));
    }
    private static Job require(EntityManager em, Scope s, String id) { return find(em,s,id).orElseThrow(ResourceNotFoundException::new); }
    public List<Job> jobs(Scope s) {
        return locked(s,(em,r) -> rows(em,"select * from OutboundJob where organization_id=? and simulation_id=? order by created_at,id",
                s.organizationId(),s.simulationId()).stream().map(row -> view(s,row)).toList());
    }
    public List<Input> inputs(Scope s) {
        return locked(s,(em,r) -> rows(em,"select id from InboundWork where organization_id=? and simulation_id=? order by input_sequence,received_at,id",
                s.organizationId(),s.simulationId()).stream().map(row -> input(em,s,text(row,"id"))).toList());
    }
    public Optional<Job> job(Scope s, String id) {
        return new JpaOrganizationRepository(work).read(s.organizationId(), scope -> {
            if (scope.result(s.campaignId(),s.simulationId()).isEmpty()) throw new ResourceNotFoundException();
            return work.read(em -> find(em,s,id));
        });
    }
    /** Called by the already locked lifecycle scope, in the activation transaction. */
    static void initial(EntityManager em, Campaign c, Instant now) {
        em.flush();
        for (var r : c.getTargets()) {
            if (!rows(em,"select id from OutboundJob where initial_simulation_id=? and organization_id=?",r.getId(),c.getOrganization().getId()).isEmpty()) continue;
            String id = id();
            update(em,"insert into OutboundJob (id,organization_id,simulation_id,initial_simulation_id,recipient,scenario,persona,subject_snapshot,body_snapshot,message_id,created_at,updated_at) values (?,?,?,?,?,?,?,?,?,?,?,?)",
                    id,c.getOrganization().getId(),r.getId(),r.getId(),r.getTargetEmployee().getEmail(),c.getTemplate().getScenario(),
                    c.getTemplate().getPersona(),c.getTemplate().getSubjectLine(),c.getTemplate().getBodyHtml(),"<"+id+"@simulation.local>",now,now);
        }
    }
    private static Input input(EntityManager em, Scope s, String id) {
        var r = rows(em,"select * from InboundWork where organization_id=? and simulation_id=? and id=?",
                s.organizationId(),s.simulationId(),id).stream().findFirst().orElseThrow(ResourceNotFoundException::new);
        return new Input(id,s,text(r,"content"),Stage.valueOf(text(r,"stage")),
                r.get("chat_message_id") == null ? null : ((Number)r.get("chat_message_id")).longValue(),
                text(r,"claim_token"),time(r,"lease_until"),number(r,"attempts"),
                r.get("processing_disposition") == null ? null : Processing.valueOf(text(r,"processing_disposition")),
                r.get("input_sequence") == null ? null : ((Number)r.get("input_sequence")).longValue(),
                text(r,"participant_address"),time(r,"email_date"),time(r,"received_at"),time(r,"registered_at"),text(r,"ai_status"));
    }
    public Input accept(Scope s, String mailbox, String gmail) {
        return locked(s,(em,r) -> {
            var row = rows(em,"select * from InboundWork where mailbox_id=? and gmail_id=? for update",mailbox,gmail)
                    .stream().findFirst().orElseThrow(ResourceNotFoundException::new);
            String id = text(row,"id");
            if ("IGNORED".equals(text(row,"disposition")))
                throw new IllegalStateException("Ignored inbound message cannot be processed");
            if ("MALFORMED_MIME".equals(text(row,"quarantine_reason")))
                throw new IllegalStateException("Malformed inbound message cannot be processed");
            if (row.get("organization_id") != null) return input(em,s,id); // never reattribute
            update(em,"update InboundWork set organization_id=?,simulation_id=?,stage='ACCEPTED' where id=?",
                    s.organizationId(),s.simulationId(),id);
            return input(em,s,id);
        });
    }
    public Input commitInput(Scope s, String id, Instant now) {
        return locked(s,(em,r) -> {
            Input in = input(em,s,id);
            if (in.stage() != Stage.ACCEPTED) return in;
            Conversation c = em.createQuery("from Conversation where simulation.id=:id and simulation.organization.id=:org and simulation.campaign.id=:campaign",Conversation.class)
                    .setParameter("id",s.simulationId()).setParameter("org",s.organizationId()).setParameter("campaign",s.campaignId())
                    .getResultStream().findFirst().orElse(null);
            if (c != null && (!c.getEmployee().getId().equals(r.getTargetEmployee().getId())
                    || !c.getAnalyst().getId().equals(r.getCampaign().getAnalyst().getId()))) throw new ResourceNotFoundException();
            if (c == null) { c = new Conversation(ConversationType.SIMULATION,r,now); em.persist(c); }
            ChatMessage message = c.addHumanMessage(r.getTargetEmployee(),in.content(),now);
            em.persist(message); em.flush();
            var decision = r.observe(SimulationEventType.REPLIED,now);
            var event = new JpaOrganizationRepository(work).inTransaction(s.organizationId(),org ->
                    org.appendEvent(r,now,SimulationEventType.REPLIED,decision.disposition(),decision.reason(),"REPLY_RECEIVED",id));
            // MIME correlation populates the frozen participant; other trusted ingestion paths remain separate.
            var row = rows(em,"select participant_address from InboundWork where id=?",id).getFirst();
            String disposition = row.get("participant_address") == null ? null : processing(r,now);
            update(em,"update InboundWork set stage='INPUT_COMMITTED',chat_message_id=?,registered_at=?,input_sequence=?,processing_disposition=?,updated_at=? where id=? and organization_id=? and simulation_id=?",
                    message.getId(),now,event.sequence(),disposition,now,id,s.organizationId(),s.simulationId());
            return input(em,s,id);
        });
    }
    private static String processing(CampaignResult r, Instant now) {
        if (r.getSentAt() == null) return "UNSENT";
        if (!now.isBefore(r.getCampaign().getSchedule().getEndsAt())) return "EXPIRED";
        if (r.getState() == SimulationState.CANCELLED) return "CANCELLED";
        if (r.isCompleted()) return "TERMINAL";
        if (r.getCampaign().getStatus() == CampaignStatus.PAUSED) return "PAUSED";
        if (r.getCampaign().getStatus() != CampaignStatus.ACTIVE || !r.getCampaign().getSchedule().contains(now)) return "INACTIVE";
        return "ELIGIBLE";
    }
    public ReplyContext replyContext(Scope s, String id) {
        return locked(s,(em,r) -> {
            var in = rows(em,"select * from InboundWork where id=? and organization_id=? and simulation_id=? and chat_message_id is not null",
                    id,s.organizationId(),s.simulationId()).stream().findFirst().orElseThrow(ResourceNotFoundException::new);
            var initial = rows(em,"select * from OutboundJob where initial_simulation_id=? and organization_id=?",s.simulationId(),s.organizationId()).getFirst();
            List<Turn> history = new ArrayList<>();
            for (var previous : rows(em,"select * from InboundWork where organization_id=? and simulation_id=? and input_sequence<=? order by input_sequence",
                    s.organizationId(),s.simulationId(),in.get("input_sequence"))) {
                String previousId = text(previous,"id");
                history.add(new Turn(previousId,true,text(previous,"content")));
                if (!previousId.equals(id)) for (var reply : rows(em,"select * from OutboundJob where organization_id=? and simulation_id=? and inbound_id=? and state='SENT'",
                        s.organizationId(),s.simulationId(),previousId)) history.add(new Turn(previousId,false,text(reply,"body_snapshot")));
            }
            return new ReplyContext(id,text(in,"participant_address"),text(initial,"scenario"),text(initial,"persona"),
                    text(initial,"subject_snapshot"),text(initial,"body_snapshot"),history);
        });
    }
    private static Instant deadline(Instant now, Duration lease) {
        if (lease.isNegative() || lease.isZero() || lease.compareTo(Duration.ofMinutes(5)) > 0)
            throw new IllegalArgumentException("Lease must be greater than zero and at most five minutes");
        return now.plus(lease);
    }
    public Optional<Input> claimReply(Scope s, String id, Instant now, Duration lease, String model) {
        if (model == null || model.isBlank() || model.length() > 255) throw new IllegalArgumentException("Bounded model required");
        return locked(s,(em,r) -> {
            if (input(em,s,id).processing() == null) return Optional.empty();
            var claim = claimInput(s,id,now,lease);
            claim.ifPresent(in -> update(em,"update AiAttempt set model=? where inbound_id=? and claim_token=? and organization_id=? and simulation_id=?",
                    model,id,in.claimToken(),s.organizationId(),s.simulationId()));
            return claim;
        });
    }
    public Optional<Input> claimInput(Scope s, String id, Instant now, Duration lease) {
        Instant until = deadline(now,lease);
        return locked(s,(em,r) -> {
            Input in = input(em,s,id);
            if (in.stage() != Stage.INPUT_COMMITTED || in.claimToken() != null) return Optional.empty();
            var row = rows(em,"select processing_disposition,input_sequence,ai_status from InboundWork where id=?",id).getFirst();
            if (!"READY".equals(text(row,"ai_status"))) return Optional.empty();
            if (row.get("processing_disposition") != null) {
                if (r.getSentAt() != null) r.expire(now);
                if (closed(r,now) || sentCount(em,s) >= 5) {
                    update(em,"update InboundWork set ai_status='SUPPRESSED' where id=? and organization_id=? and simulation_id=?",id,s.organizationId(),s.simulationId());
                    retryResult(em,s,id,"AI","SUPPRESSED");
                    event(em,r,now,"SUPPRESSED",id,closed(r,now) ? processing(r,now) : "REPLY_LIMIT");
                    return Optional.empty();
                }
                if (!"ELIGIBLE".equals(processing(r,now))
                        || rows(em,"select id from OutboundJob where initial_simulation_id=? and organization_id=? and state='SENT'",s.simulationId(),s.organizationId()).isEmpty()) return Optional.empty();
                if (!rows(em,"select i.id from InboundWork i where i.organization_id=? and i.simulation_id=? and i.input_sequence<? and i.processing_disposition in ('ELIGIBLE','PAUSED') and not exists (select 1 from OutboundJob j where j.inbound_id=i.id and j.state='SENT')",
                        s.organizationId(),s.simulationId(),row.get("input_sequence")).isEmpty()) return Optional.empty();
            }
            if (!rows(em,"select id from InboundWork where organization_id=? and simulation_id=? and claim_token is not null",
                    s.organizationId(),s.simulationId()).isEmpty()
                    || !rows(em,"select id from OutboundJob where organization_id=? and simulation_id=? and (state in ('SENDING','UNCERTAIN') or (inbound_id is not null and state='PENDING'))",
                    s.organizationId(),s.simulationId()).isEmpty()) return Optional.empty();
            String token = id();
            update(em,"update InboundWork set ai_status='RUNNING' where id=? and organization_id=? and simulation_id=?",id,s.organizationId(),s.simulationId());
            retryResult(em,s,id,"AI","RUNNING");
            update(em,"update InboundWork set claim_token=?,lease_until=?,attempts=attempts+1,updated_at=? where id=? and organization_id=? and simulation_id=?",token,until,now,id,s.organizationId(),s.simulationId());
            update(em,"insert into AiAttempt(id,inbound_id,organization_id,simulation_id,attempt_number,claim_token,started_at) values(?,?,?,?,?,?,?)",
                    id(),id,s.organizationId(),s.simulationId(),in.attempts()+1,token,now);
            return Optional.of(input(em,s,id));
        });
    }
    public Optional<Job> completeAi(Scope s, String id, String token, String candidate, String review, boolean approved, String error, Instant now) {
        return completeAi(s,id,token,candidate,review,approved,error,now,false);
    }
    private Optional<Job> completeAi(Scope s, String id, String token, String candidate, String review, boolean approved, String error, Instant now, boolean retainLateEvidence) {
        return locked(s,(em,r) -> {
            Input in = input(em,s,id);
            // A completed validated candidate survives crashes and is never generated again.
            if (in.stage() == Stage.VALIDATED) return rows(em,"select * from OutboundJob where inbound_id=? and organization_id=? and simulation_id=?",
                    id,s.organizationId(),s.simulationId()).stream().findFirst().map(row -> view(s,row));
            if (retainLateEvidence) {
                if (token == null || !token.equals(in.claimToken())) throw new IllegalStateException("Stale AI claim");
            } else requireToken(token,in.claimToken(),in.leaseUntil(),now);
            if (approved && (candidate == null || candidate.isBlank() || review == null || review.isBlank()))
                throw new IllegalArgumentException("Validated candidate and review are required");
            update(em,"update AiAttempt set candidate=?,review=?,approved=?,last_error=?,completed_at=? where inbound_id=? and claim_token=? and organization_id=? and simulation_id=?",
                    candidate,review,approved,error,now,id,token,s.organizationId(),s.simulationId());
            update(em,"update InboundWork set stage=?,claim_token=null,lease_until=null,last_error=?,updated_at=? where id=? and organization_id=? and simulation_id=?",
                    approved ? "VALIDATED" : "INPUT_COMMITTED",error,now,id,s.organizationId(),s.simulationId());
            update(em,"update InboundWork set ai_status=? where id=? and organization_id=? and simulation_id=?",approved ? "PREPARED" : "FAILED",id,s.organizationId(),s.simulationId());
            if (!approved) return Optional.empty();
            var initial = rows(em,"select * from OutboundJob where initial_simulation_id=? and organization_id=?",s.simulationId(),s.organizationId())
                    .stream().findFirst().orElseThrow(ResourceNotFoundException::new);
            String job = id();
            update(em,"insert into OutboundJob(id,organization_id,simulation_id,inbound_id,recipient,scenario,persona,subject_snapshot,body_snapshot,message_id,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?)",
                    job,s.organizationId(),s.simulationId(),id,text(initial,"recipient"),text(initial,"scenario"),text(initial,"persona"),
                    text(initial,"subject_snapshot"),candidate,"<"+job+"@simulation.local>",now,now);
            return Optional.of(require(em,s,job));
        });
    }
    /** Persist rendering once. Retries reuse these exact bytes and RFC identity. */
    public Job prepare(Scope s, String id, String subject, String body, String references, Instant now) {
        if (subject == null || body == null || body.isBlank()) throw new IllegalArgumentException("Rendered content required");
        return locked(s,(em,r) -> {
            Job j = require(em,s,id);
            if (j.validatedAt() != null) return j;
            if (j.state() != Delivery.PENDING) throw new IllegalStateException("Job is not pending");
            update(em,"update OutboundJob set rendered_subject=?,rendered_body=?,reference_ids=?,validated_at=?,updated_at=? where id=? and organization_id=? and simulation_id=?",
                    subject,body,references,now,now,id,s.organizationId(),s.simulationId());
            return require(em,s,id);
        });
    }
    public MailContext mailContext(Scope s, String id) {
        return locked(s,(em,r) -> {
            Job j = require(em,s,id);
            if (j.inboundId() == null) return new MailContext(r.getTrackingToken(),null,null,null,null);
            Job initial = rows(em,"select * from OutboundJob where initial_simulation_id=? and organization_id=?",
                    s.simulationId(),s.organizationId()).stream().findFirst().map(row -> view(s,row)).orElseThrow(ResourceNotFoundException::new);
            var in = rows(em,"select * from InboundWork where id=? and organization_id=? and simulation_id=?",
                    j.inboundId(),s.organizationId(),s.simulationId()).stream().findFirst().orElseThrow(ResourceNotFoundException::new);
            Set<String> known = new LinkedHashSet<>();
            for (var row : rows(em,"select observed_message_id from OutboundJob where organization_id=? and simulation_id=? and state='SENT' and observed_message_id is not null order by sent_at,id",
                    s.organizationId(),s.simulationId())) known.add(text(row,"observed_message_id"));
            String refs = text(in,"reference_ids");
            if (initial.state() != Delivery.SENT || initial.observedMessageId() == null
                    || !Objects.equals(initial.mailboxId(),text(in,"mailbox_id"))
                    || text(in,"thread_id") != null && !Objects.equals(initial.threadId(),text(in,"thread_id"))
                    || !j.recipient().equalsIgnoreCase(text(in,"sender_address"))
                    || refs == null || Arrays.stream(refs.split("\\s+")).noneMatch(known::contains))
                throw new IllegalStateException("Reply lacks scoped receipt-backed thread evidence");
            String parent = text(in,"message_id");
            Set<String> chain = new LinkedHashSet<>(Arrays.asList(refs.strip().split("\\s+")));
            chain.add(parent);
            return new MailContext(r.getTrackingToken(),initial.mailboxId(),initial.threadId(),parent,String.join(" ",chain));
        });
    }
    public Job prepareMail(Scope s, String id, String subject, String body, GmailSender.Request request, Instant now) {
        return locked(s,(em,r) -> {
            Job j = require(em,s,id);
            if (j.mimeBase64() != null) return j;
            if (j.state() != Delivery.PENDING || !j.messageId().equals(request.messageId())
                    || !j.recipient().equals(request.recipient()) || request.mimeBase64() == null)
                throw new IllegalStateException("Invalid pending mail preparation");
            MailContext context = mailContext(s,id);
            if (!Objects.equals(context.threadId(),request.threadId()) || !Objects.equals(context.inReplyTo(),request.inReplyTo())
                    || !Objects.equals(context.references(),request.references())
                    || context.mailboxId() != null && !context.mailboxId().equalsIgnoreCase(request.mailboxId()))
                throw new IllegalStateException("Reply context changed");
            update(em,"update OutboundJob set rendered_subject=?,rendered_body=?,reference_ids=?,request_mailbox_id=?,send_thread_id=?,in_reply_to=?,mime_base64=?,validated_at=?,updated_at=? where id=? and organization_id=? and simulation_id=?",
                    subject,body,request.references(),request.mailboxId(),request.threadId(),request.inReplyTo(),request.mimeBase64(),now,now,id,s.organizationId(),s.simulationId());
            return require(em,s,id);
        });
    }
    private static int sentCount(EntityManager em, Scope s) {
        return ((Number)rows(em,"select count(*) as n from OutboundJob where organization_id=? and simulation_id=? and inbound_id is not null and state='SENT'",
                s.organizationId(),s.simulationId()).getFirst().get("n")).intValue();
    }
    public int sentAiReplyCount(Scope s) { return locked(s,(em,r) -> sentCount(em,s)); }
    public Optional<Claim> claim(Scope s, String id, Instant now, Duration lease) {
        Instant until = deadline(now,lease);
        return locked(s,(em,r) -> {
            Job j = require(em,s,id);
            if (j.state() != Delivery.PENDING || j.validatedAt() == null) return Optional.empty();
            if (j.inboundId() != null && r.getSentAt() != null) r.expire(now);
            if (r.getCampaign().getStatus() != CampaignStatus.ACTIVE || !r.getCampaign().getSchedule().contains(now)
                    || r.isCompleted() || r.getState() == SimulationState.CANCELLED) {
                if (j.inboundId() != null && closed(r,now)) suppress(em,r,s,j,now);
                return Optional.empty();
            }
            if (j.inboundId() == null) {
                try { r.requireReadyToSend(now); } catch (IllegalStateException | IllegalArgumentException e) { return Optional.empty(); }
            } else {
                if (closed(r,now) || sentCount(em,s) >= 5) {
                    suppress(em,r,s,j,now); return Optional.empty();
                }
                if (r.getSentAt() == null || rows(em,"select id from OutboundJob where initial_simulation_id=? and organization_id=? and state='SENT'",
                        s.simulationId(),s.organizationId()).isEmpty()) return Optional.empty();
                var in = input(em,s,j.inboundId());
                if (in.processing() != null && !rows(em,"select i.id from InboundWork i where i.organization_id=? and i.simulation_id=? and i.input_sequence<? and i.processing_disposition in ('ELIGIBLE','PAUSED') and not exists (select 1 from OutboundJob j where j.inbound_id=i.id and j.state='SENT')",
                        s.organizationId(),s.simulationId(),in.sequence()).isEmpty()) return Optional.empty();
            }
            if (!rows(em,"select id from OutboundJob where simulation_id=? and organization_id=? and state in ('SENDING','UNCERTAIN')",
                    s.simulationId(),s.organizationId()).isEmpty()) return Optional.empty();
            if (!rows(em,"select id from InboundWork where organization_id=? and simulation_id=? and claim_token is not null",
                    s.organizationId(),s.simulationId()).isEmpty()) return Optional.empty();
            String token = id();
            update(em,"update OutboundJob set state='SENDING',claim_token=?,lease_until=?,sending_at=?,updated_at=?,attempts=attempts+1 where id=? and organization_id=? and simulation_id=?",
                    token,until,now,now,id,s.organizationId(),s.simulationId());
            event(em,r,now,"DELIVERY_SENDING",id,null);
            retryResult(em,s,id,"DELIVERY","RUNNING");
            Job claimed = require(em,s,id);
            return Optional.of(new Claim(id,token,claimed));
        });
    }
    private static void suppress(EntityManager em, CampaignResult r, Scope s, Job j, Instant now) {
        retryResult(em,s,j.id(),"DELIVERY","SUPPRESSED");
        update(em,"update OutboundJob set state='FAILED',last_error='SUPPRESSED: simulation closed or reply limit reached',updated_at=? where id=? and organization_id=? and simulation_id=?",now,j.id(),s.organizationId(),s.simulationId());
        update(em,"update InboundWork set ai_status='SUPPRESSED' where id=? and organization_id=? and simulation_id=?",j.inboundId(),s.organizationId(),s.simulationId());
        event(em,r,now,"SUPPRESSED",j.id(),"Simulation closed or reply limit reached");
    }
    private static void requireToken(String supplied, String actual, Instant until, Instant now) {
        if (supplied == null || !supplied.equals(actual) || until == null || !now.isBefore(until))
            throw new IllegalStateException("Stale or expired claim");
    }
    public void confirm(Claim claim, String mailbox, String gmail, String thread, Instant now) {
        if (mailbox == null || mailbox.isBlank() || gmail == null || gmail.isBlank()) throw new IllegalArgumentException("Provider identity required");
        locked(claim.job().scope(),(em,r) -> {
            Job j = require(em,claim.job().scope(),claim.jobId());
            requireToken(claim.token(),j.claimToken(),j.leaseUntil(),now);
            if (j.state() != Delivery.SENDING) throw new IllegalStateException("Job is not sending");
            update(em,"insert into ProviderMessageIdentity(mailbox_id,gmail_id,outbound_id) values(?,?,?)",mailbox,gmail,j.id());
            update(em,"update OutboundJob set state='SENT',mailbox_id=?,gmail_id=?,thread_id=?,sent_at=?,updated_at=?,claim_token=null,lease_until=null where id=? and organization_id=? and simulation_id=?",
                    mailbox,gmail,thread,now,now,j.id(),j.scope().organizationId(),j.scope().simulationId());
            event(em,r,now,"DELIVERY_SENT",j.id(),null);
            // The authoritative delivery receipt is this job. Outcome reconciliation belongs to task12/20.
            return null;
        });
    }
    public void uncertain(Claim claim, String error, Instant now) {
        locked(claim.job().scope(),(em,r) -> {
            Job j = require(em,claim.job().scope(),claim.jobId());
            if (j.state() == Delivery.SENDING && Objects.equals(j.claimToken(),claim.token())) {
                event(em,r,now,"DELIVERY_UNCERTAIN",j.id(),error);
                retryResult(em,j.scope(),j.id(),"DELIVERY","UNCERTAIN");
                update(em,"update OutboundJob set state='UNCERTAIN',last_error=?,updated_at=?,claim_token=null,lease_until=null where id=? and organization_id=? and simulation_id=?",error,now,j.id(),j.scope().organizationId(),j.scope().simulationId());
            }
            return null;
        });
    }
    public void confirmMail(Claim claim, GmailSender.Receipt receipt, Instant now) {
        locked(claim.job().scope(),(em,r) -> {
            Job j = require(em,claim.job().scope(),claim.jobId());
            if (j.state() == Delivery.SENT) {
                if (!Objects.equals(j.mailboxId(),receipt.mailboxId()) || !Objects.equals(j.gmailId(),receipt.gmailId())
                        || !Objects.equals(j.threadId(),receipt.threadId()) || !Objects.equals(j.observedMessageId(),receipt.observedMessageId()))
                    throw new IllegalStateException("Conflicting receipt");
                return null;
            }
            if ((j.state() != Delivery.SENDING && j.state() != Delivery.UNCERTAIN)
                    || j.attempts() != claim.job().attempts()
                    || j.claimToken() != null && !Objects.equals(j.claimToken(),claim.token()))
                throw new IllegalStateException("Stale send receipt");
            if (!Objects.equals(j.requestMailboxId(),receipt.mailboxId()) || receipt.gmailId() == null || receipt.gmailId().isBlank()
                    || receipt.threadId() == null || receipt.threadId().isBlank()) throw new IllegalArgumentException("Incomplete provider acceptance");
            boolean race = r.getCampaign().getStatus() != CampaignStatus.ACTIVE || !r.getCampaign().getSchedule().contains(now)
                    || r.isCompleted() || j.leaseUntil() == null || !now.isBefore(j.leaseUntil());
            boolean review = race || receipt.observedMessageId() == null || j.sendThreadId() != null && !j.sendThreadId().equals(receipt.threadId());
            update(em,"insert into ProviderMessageIdentity(mailbox_id,gmail_id,outbound_id) values(?,?,?)",receipt.mailboxId(),receipt.gmailId(),j.id());
            update(em,"update OutboundJob set state='SENT',mailbox_id=?,gmail_id=?,thread_id=?,observed_message_id=?,sent_at=?,review_required=?,last_error=?,updated_at=?,claim_token=null,lease_until=null where id=? and organization_id=? and simulation_id=?",
                    receipt.mailboxId(),receipt.gmailId(),receipt.threadId(),receipt.observedMessageId(),now,review,
                    review ? "Provider acceptance requires review (late response, thread mismatch or missing observed RFC ID)" : null,
                    now,j.id(),j.scope().organizationId(),j.scope().simulationId());
            event(em,r,now,"DELIVERY_SENT",j.id(),review ? "Acceptance requires review" : null);
            retryResult(em,j.scope(),j.id(),"DELIVERY","SENT");
            r.recordProviderAcceptance(now);
            return null;
        });
    }
    public void failClaim(Claim claim, String error, Instant now) {
        locked(claim.job().scope(),(em,r) -> {
            Job j = require(em,claim.job().scope(),claim.jobId());
            if ((j.state() != Delivery.SENDING && j.state() != Delivery.UNCERTAIN) || j.attempts() != claim.job().attempts()
                    || j.claimToken() != null && !Objects.equals(j.claimToken(),claim.token()))
                throw new IllegalStateException("Stale send rejection");
            event(em,r,now,"DELIVERY_FAILED",j.id(),error);
            retryResult(em,j.scope(),j.id(),"DELIVERY","FAILED");
            update(em,"update OutboundJob set state='FAILED',confirmed_failure=true,last_error=?,updated_at=?,claim_token=null,lease_until=null where id=? and organization_id=? and simulation_id=?",
                    error,now,j.id(),j.scope().organizationId(),j.scope().simulationId());
            return null;
        });
    }
    public void failPending(Scope s, String id, String error, Instant now) {
        locked(s,(em,r) -> {
            if (require(em,s,id).state() != Delivery.PENDING) throw new IllegalStateException("Only known unsent work may fail");
            event(em,r,now,"DELIVERY_FAILED",id,error);
            update(em,"update OutboundJob set state='FAILED',last_error=?,updated_at=? where id=? and organization_id=? and simulation_id=?",error,now,id,s.organizationId(),s.simulationId());
            return null;
        });
    }
    public int recover(Scope s, Instant now) {
        return locked(s,(em,r) -> {
            for (var row : rows(em,"select id from OutboundJob where organization_id=? and simulation_id=? and state='SENDING' and lease_until<=?",s.organizationId(),s.simulationId(),now)) {
                retryResult(em,s,text(row,"id"),"DELIVERY","UNCERTAIN");
                event(em,r,now,"DELIVERY_UNCERTAIN",text(row,"id"),"Interrupted possible send");
            }
            for (var row : rows(em,"select id from InboundWork where organization_id=? and simulation_id=? and claim_token is not null and lease_until<=?",s.organizationId(),s.simulationId(),now)) {
                retryResult(em,s,text(row,"id"),"AI","INTERRUPTED");
                event(em,r,now,"AI_INTERRUPTED",text(row,"id"),"Expired AI claim; explicit retry required");
            }
            int count = update(em,"update OutboundJob set state='UNCERTAIN',claim_token=null,lease_until=null,last_error='Interrupted possible send',updated_at=? where organization_id=? and simulation_id=? and state='SENDING' and lease_until<=?",
                    now,s.organizationId(),s.simulationId(),now);
            update(em,"update AiAttempt set completed_at=?,last_error='Expired AI claim',failure_kind='INTERRUPTED',recoverable=true,disposition='GENERATION_FAILED',model=coalesce(model,'unavailable') where organization_id=? and simulation_id=? and completed_at is null and claim_token in (select claim_token from InboundWork where organization_id=? and simulation_id=? and lease_until<=?)",
                    now,s.organizationId(),s.simulationId(),s.organizationId(),s.simulationId(),now);
            count += update(em,"update InboundWork set ai_status='FAILED',claim_token=null,lease_until=null,last_error='Expired AI claim',updated_at=? where organization_id=? and simulation_id=? and lease_until<=?",
                    now,s.organizationId(),s.simulationId(),now);
            return count;
        });
    }
}
