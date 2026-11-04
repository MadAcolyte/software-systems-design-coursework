package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import java.time.Instant;
import java.util.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Scope;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

/** Restricted infrastructure only. Never expose this store through a tenant API/repository.
 * A page and its cursor commit together; mailbox locking serializes deduplication and checkpoints.
 */
public final class MailboxWorkStore {
    private final JpaUnitOfWork work;
    public MailboxWorkStore(JpaUnitOfWork work) { this.work = Objects.requireNonNull(work); }
    public record Received(String gmailId, String threadId, String messageId, String references,
                           String sender, String subject, String content, Instant receivedAt,
                           String quarantineReason, String rawMimeBase64, String labels, String inReplyTo,
                           String disposition) {
        public Received(String gmailId, String threadId, String messageId, String references,
                        String sender, String subject, String content, Instant receivedAt) {
            this(gmailId, threadId, messageId, references, sender, subject, content, receivedAt, null, null, null, null, "REVIEW");
        }
        public Received {
            if (gmailId == null || gmailId.isBlank() || sender == null || sender.isBlank() || content == null || receivedAt == null)
                throw new IllegalArgumentException("Provider ID, sender, content and time required");
            if (!Set.of("REVIEW","IGNORED").contains(disposition)) throw new IllegalArgumentException("Invalid disposition");
        }
        public Received ignoredOutgoing() {
            return new Received(gmailId,threadId,messageId,references,sender,subject,content,receivedAt,
                    "APPLICATION_OUTGOING",rawMimeBase64,labels,inReplyTo,"IGNORED");
        }
    }
    public void requireOutsideTransaction() { work.requireOutsideTransaction(); }
    public record Cursor(String value, long version) {}
    public record Quarantined(String id, String mailboxId, Received message) {}
    /** Operational correlation/review access only; not available through the tenant contract. */
    public List<Quarantined> quarantine(String mailbox, int limit) {
        if (limit < 1 || limit > 1000) throw new IllegalArgumentException("Bounded quarantine read required");
        return work.read(em -> rows(em,"select * from InboundWork where mailbox_id=? and stage='QUARANTINED' order by received_at,id limit ?",mailbox,limit)
                .stream().map(r -> new Quarantined((String)r.get("id"),mailbox,new Received(
                        (String)r.get("gmail_id"),(String)r.get("thread_id"),(String)r.get("message_id"),(String)r.get("reference_ids"),
                        (String)r.get("sender_address"),(String)r.get("subject"),(String)r.get("content"),(Instant)r.get("received_at"),
                        (String)r.get("quarantine_reason"),(String)r.get("raw_mime_base64"),(String)r.get("label_ids"),
                        (String)r.get("in_reply_to"),(String)r.get("disposition")))).toList());
    }
    public void register(String mailbox, Instant now) {
        if (mailbox == null || mailbox.isBlank()) throw new IllegalArgumentException("Mailbox required");
        work.inTransaction(em -> {
            if (rows(em,"select mailbox_id from MailboxSyncState where mailbox_id=?",mailbox).isEmpty())
                update(em,"insert into MailboxSyncState(mailbox_id,updated_at) values(?,?)",mailbox,now);
            return null;
        });
    }
    public Cursor cursor(String mailbox) {
        return work.read(em -> {
            var row = rows(em,"select * from MailboxSyncState where mailbox_id=?",mailbox).stream().findFirst().orElseThrow();
            return new Cursor((String)row.get("cursor_value"),((Number)row.get("version")).longValue());
        });
    }
    public record Status(String mailboxId, String state, String failureReason, Instant retryAt, int failures) {}
    public Status status(String mailbox) {
        return work.read(em -> rows(em,"select * from MailboxSyncState where mailbox_id=?",mailbox).stream().findFirst()
                .map(r -> new Status(mailbox,(String) r.get("status"),(String) r.get("failure_reason"),(Instant) r.get("retry_at"),
                        ((Number)r.get("failure_count")).intValue()))
                .orElseThrow());
    }
    public void healthy(String mailbox, Instant now) {
        work.inTransaction(em -> { update(em,"update MailboxSyncState set status='HEALTHY',failure_reason=null,retry_at=null,failure_count=0,updated_at=? where mailbox_id=?",now,mailbox); return null; });
    }
    public void failed(String mailbox, String reason, Instant retryAt, Instant now) {
        work.inTransaction(em -> { update(em,"update MailboxSyncState set status='ERROR',failure_reason=?,retry_at=?,failure_count=failure_count+1,updated_at=? where mailbox_id=?",reason,retryAt,now,mailbox); return null; });
    }
    public void resetCursor(String mailbox, long expectedVersion, Instant now) {
        work.inTransaction(em -> {
            var row = rows(em,"select version from MailboxSyncState where mailbox_id=? for update",mailbox).stream().findFirst().orElseThrow();
            if (((Number) row.get("version")).longValue() != expectedVersion) throw new IllegalStateException("Stale mailbox cursor reset");
            update(em,"update MailboxSyncState set cursor_value=null,version=version+1,updated_at=? where mailbox_id=?",now,mailbox);
            return null;
        });
    }
    public void checkpoint(String mailbox, long expectedVersion, String nextCursor, List<Received> page, Instant now) {
        work.inTransaction(em -> {
            var row = rows(em,"select * from MailboxSyncState where mailbox_id=? for update",mailbox).stream().findFirst().orElseThrow();
            if (((Number)row.get("version")).longValue() != expectedVersion) throw new IllegalStateException("Stale mailbox checkpoint");
            for (var message : page) {
                if (!rows(em,"select gmail_id from ProviderMessageIdentity where mailbox_id=? and gmail_id=?",mailbox,message.gmailId()).isEmpty()) continue;
                String id = UUID.randomUUID().toString();
                update(em,"insert into InboundWork(id,mailbox_id,gmail_id,thread_id,message_id,reference_ids,sender_address,subject,content,received_at,updated_at,quarantine_reason,raw_mime_base64,label_ids,in_reply_to,disposition) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        id,mailbox,message.gmailId(),message.threadId(),message.messageId(),message.references(),message.sender(),message.subject(),message.content(),message.receivedAt(),now,message.quarantineReason(),message.rawMimeBase64(),message.labels(),message.inReplyTo(),message.disposition());
                update(em,"insert into ProviderMessageIdentity(mailbox_id,gmail_id,inbound_id) values(?,?,?)",mailbox,message.gmailId(),id);
            }
            update(em,"update MailboxSyncState set cursor_value=?,version=version+1,updated_at=? where mailbox_id=?",nextCursor,now,mailbox);
            return null;
        });
    }
    /** Exact stored send identity is infrastructure evidence; references alone are never outgoing evidence. */
    public boolean isOutgoing(String mailbox, String gmailId, String messageId) {
        return work.read(em -> !rows(em,"select gmail_id from ProviderMessageIdentity where mailbox_id=? and gmail_id=? and outbound_id is not null",
                mailbox,gmailId).isEmpty() || messageId != null && !rows(em,
                "select id from OutboundJob where (mailbox_id=? or request_mailbox_id=?) and (message_id=? or observed_message_id=?)",
                mailbox,mailbox,messageId,messageId).isEmpty());
    }
    /** Bootstrap discovery only returns verified attributed parents, never quarantine contents. */
    public List<Scope> discover(int limit) {
        if (limit < 1 || limit > 1000) throw new IllegalArgumentException("Bounded discovery required");
        return work.read(em -> rows(em,"select distinct r.organization_id,r.campaign_id,r.id from CampaignResult r join Campaign c on c.id=r.campaign_id and c.organization_id=r.organization_id where exists (select 1 from OutboundJob j where j.simulation_id=r.id and j.organization_id=r.organization_id and j.state in ('PENDING','SENDING')) or exists (select 1 from InboundWork i where i.simulation_id=r.id and i.organization_id=r.organization_id and i.stage <> 'VALIDATED') order by r.id limit ?",limit)
                .stream().map(r -> new Scope(((Number)r.get("organization_id")).longValue(),((Number)r.get("campaign_id")).longValue(),((Number)r.get("id")).longValue())).toList());
    }
}
