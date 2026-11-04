package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.*;
import phishing_simulation.com.phishing_simulation_system.service.campaign.WorkOrdering;
import phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender;
import java.time.*;
import java.util.Objects;
import java.util.function.Consumer;

/** Shared claim/call/receipt ordering. No scheduler is enabled here. */
public final class DurableDispatcher {
    public enum CrashPoint { AFTER_CLAIM, AFTER_PROVIDER, AFTER_CONFIRM }
    public record Receipt(String mailboxId, String gmailId, String threadId, String observedMessageId) {
        public Receipt(String mailboxId, String gmailId, String threadId) { this(mailboxId,gmailId,threadId,null); }
    }
    @FunctionalInterface public interface Sender { Receipt send(Job persisted) throws Exception; }
    private final JpaUnitOfWork transactions;
    private final DurableWorkRepository repository;
    private final Clock clock;
    private final Consumer<CrashPoint> crash;
    public DurableDispatcher(JpaUnitOfWork transactions, DurableWorkRepository repository, Clock clock, Consumer<CrashPoint> crash) {
        this.transactions=Objects.requireNonNull(transactions); this.repository=Objects.requireNonNull(repository);
        this.clock=Objects.requireNonNull(clock); this.crash=Objects.requireNonNull(crash);
    }
    public boolean dispatch(Scope scope, String jobId, Sender sender) {
        return dispatch(scope,jobId,sender,false);
    }
    public boolean dispatchMail(Scope scope, String jobId, GmailSender sender) {
        return dispatch(scope,jobId,job -> {
            if (job.mimeBase64() == null) throw new GmailSender.Failure(GmailSender.FailureKind.CONFIRMED_FAILURE,"Persisted MIME is required");
            var receipt=sender.send(new GmailSender.Request(job.requestMailboxId(),job.recipient(),job.mimeBase64(),
                    job.messageId(),job.sendThreadId(),job.inReplyTo(),job.references()));
            return new Receipt(receipt.mailboxId(),receipt.gmailId(),receipt.threadId(),receipt.observedMessageId());
        },true);
    }
    private boolean dispatch(Scope scope, String jobId, Sender sender, boolean mail) {
        transactions.requireOutsideTransaction();
        return WorkOrdering.campaign(scope.campaignId(), () -> {
            var claim = repository.claim(scope,jobId,clock.instant(),Duration.ofMinutes(2));
            if (claim.isEmpty()) return false;
            Claim c = claim.get();
            crash.accept(CrashPoint.AFTER_CLAIM);
            try {
                transactions.requireOutsideTransaction();
                Receipt receipt = sender.send(c.job());
                crash.accept(CrashPoint.AFTER_PROVIDER);
                if (mail) repository.confirmMail(c,new GmailSender.Receipt(receipt.mailboxId(),receipt.gmailId(),receipt.threadId(),receipt.observedMessageId()),clock.instant());
                else repository.confirm(c,receipt.mailboxId(),receipt.gmailId(),receipt.threadId(),clock.instant());
            } catch (GmailSender.Failure failure) {
                if (failure.kind() == GmailSender.FailureKind.CONFIRMED_FAILURE)
                    repository.failClaim(c,"Gmail confirmed failure",clock.instant());
                else repository.uncertain(c,"Gmail acceptance unknown",clock.instant());
                return false;
            } catch (Exception failure) {
                repository.uncertain(c,"Provider call or receipt persistence interrupted",clock.instant());
                return false;
            }
            crash.accept(CrashPoint.AFTER_CONFIRM);
            return true;
        });
    }
}
