package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.backend.gmail.ReplyMime;
import phishing_simulation.com.phishing_simulation_system.backend.gmail.ReportMime;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.*;
import java.time.Clock;
import java.util.*;
import phishing_simulation.com.phishing_simulation_system.service.campaign.WorkOrdering;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

/** Restricted shared-mailbox use case. All correlation/history/intent writes commit together.
 * No AI/provider callback belongs here. Unknown input never gains tenant attribution.
 */
public final class ReplyIngestion {
    private record Match(Scope scope, ReplyMime mime, String id) {}
    private final JpaUnitOfWork work;
    private final Clock clock;
    public ReplyIngestion(JpaUnitOfWork work, Clock clock) {
        this.work = Objects.requireNonNull(work); this.clock = Objects.requireNonNull(clock);
    }
    public void processMailbox(String mailbox) {
        work.requireOutsideTransaction();
        List<String> pending = work.read(em -> rows(em,"select gmail_id from InboundWork where mailbox_id=? and stage='QUARANTINED' and disposition='REVIEW' and (quarantine_reason='UNMATCHED' or quarantine_reason is null) order by ingest_sequence limit 100",mailbox)
                .stream().map(r -> (String)r.get("gmail_id")).toList());
        pending.forEach(id -> ingest(mailbox,id));
    }
    public Optional<Input> ingest(String mailbox, String gmailId) {
        work.requireOutsideTransaction();
        Match match = work.read(em -> {
            var row = rows(em,"select * from InboundWork where mailbox_id=? and gmail_id=?",mailbox,gmailId)
                    .stream().findFirst().orElseThrow();
            String id = (String) row.get("id");
            if ("IGNORED".equals(row.get("disposition")) || "MALFORMED_MIME".equals(row.get("quarantine_reason"))) return null;
            ReplyMime mime;
            try {
                if (ReportMime.hasAttachment((String)row.get("raw_mime_base64"))) {
                    review(em,id,"REPORT_REQUIRES_REPORTING_MAILBOX"); return null;
                }
                mime = ReplyMime.parse((String) row.get("raw_mime_base64"));
            }
            catch (Exception malformed) { review(em,id,"INVALID_REPLY_MIME"); return null; }
            if (mime.references().isEmpty()) { review(em,id,"MISSING_REFERENCES"); return null; }
            Set<Scope> matches = new HashSet<>();
            boolean outgoing = false;
            for (String reference : mime.references()) {
                var identities = rows(em,"select j.*,r.campaign_id from OutboundJob j join CampaignResult r on r.id=j.simulation_id and r.organization_id=j.organization_id where j.state='SENT' and j.observed_message_id=?",reference)
                        .stream().filter(j -> reference.equals(j.get("observed_message_id"))).toList();
                if (!identities.isEmpty()) outgoing = true;
                if (identities.isEmpty()) identities = rows(em,"select i.*,r.campaign_id from InboundWork i join CampaignResult r on r.id=i.simulation_id and r.organization_id=i.organization_id where i.message_id=? and i.chat_message_id is not null",reference)
                        .stream().filter(i -> reference.equals(i.get("message_id"))).toList();
                if (identities.isEmpty()) { review(em,id,"UNKNOWN_REFERENCE"); return null; }
                for (var identity : identities) matches.add(new Scope(((Number)identity.get("organization_id")).longValue(),
                        ((Number)identity.get("campaign_id")).longValue(),((Number)identity.get("simulation_id")).longValue()));
            }
            if (!outgoing || matches.size() != 1) { review(em,id,"AMBIGUOUS_REFERENCES"); return null; }
            Scope scope = matches.iterator().next();
            return new Match(scope,mime,id);
        });
        if (match == null) return Optional.empty();
        Scope scope = match.scope();
        ReplyMime mime = match.mime();
        String id = match.id();
        return WorkOrdering.campaign(scope.campaignId(), () -> work.inTransaction(em -> {
            return new JpaOrganizationRepository(work).inTransaction(scope.organizationId(), org -> {
                org.lockResult(scope.campaignId(),scope.simulationId());
                // Lock after the parent, matching the worker/lifecycle lock order.
                var current = rows(em,"select * from InboundWork where id=? for update",id).getFirst();
                var initial = rows(em,"select * from OutboundJob where initial_simulation_id=? and organization_id=?",scope.simulationId(),scope.organizationId()).getFirst();
                if (!mime.sender().equals(ReplyMime.normalize((String)initial.get("recipient")))
                        || !mailbox.equals(initial.get("mailbox_id"))
                        || current.get("thread_id") != null && !Objects.equals(current.get("thread_id"),initial.get("thread_id"))) {
                    review(em,id,"PARTICIPANT_OR_THREAD_MISMATCH"); return Optional.empty();
                }
                if (current.get("organization_id") != null
                        && (((Number)current.get("organization_id")).longValue() != scope.organizationId()
                        || ((Number)current.get("simulation_id")).longValue() != scope.simulationId()))
                    throw new IllegalStateException("Inbound attribution conflict");
                var jobs = new JpaDurableWorkRepository(work);
                var accepted = jobs.accept(scope,mailbox,gmailId);
                if (accepted.stage() != Stage.ACCEPTED) return Optional.of(accepted);
                update(em,"update InboundWork set content=?,sender_address=?,participant_address=?,email_date=?,reference_ids=?,quarantine_reason=null where id=?",
                        mime.content(),mime.sender(),mime.sender(),mime.emailDate(),String.join(" ",mime.references()),id);
                return Optional.of(jobs.commitInput(scope,id,clock.instant()));
            });
        }));
    }
    private void review(jakarta.persistence.EntityManager ignored, String id, String reason) {
        work.inTransaction(em -> update(em,"update InboundWork set quarantine_reason=? where id=? and organization_id is null",reason,id));
    }
}
