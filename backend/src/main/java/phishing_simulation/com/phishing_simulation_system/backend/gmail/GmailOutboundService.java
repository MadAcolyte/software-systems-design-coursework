package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Delivery;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Job;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Scope;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.DurableDispatcher;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;
import phishing_simulation.com.phishing_simulation_system.service.campaign.WorkOrdering;

import java.time.Clock;

/**
 * Explicit worker entry point; periodic dispatch is owned by task19.
 */
public final class GmailOutboundService {
    private final JpaUnitOfWork tx;
    private final DurableWorkRepository jobs;
    private final Clock clock;
    private final GmailSender sender;
    private final String mailbox;
    private final OutgoingMime renderer;
    private final DurableDispatcher dispatcher;

    public GmailOutboundService(JpaUnitOfWork tx, DurableWorkRepository jobs, Clock clock,
                                GmailSender sender, String mailbox, String trackingBaseUrl) {
        this.tx = tx;
        this.jobs = jobs;
        this.clock = clock;
        this.sender = sender;
        OutgoingMime.address(mailbox);
        this.mailbox = mailbox;
        this.renderer = new OutgoingMime(trackingBaseUrl);
        this.dispatcher = new DurableDispatcher(tx, jobs, clock, point -> {
        });
    }

    public boolean dispatch(Scope scope, String id) {
        tx.requireOutsideTransaction();
        return WorkOrdering.campaign(scope.campaignId(), () -> {
            Job job = jobs.job(scope, id).orElseThrow(ResourceNotFoundException::new);
            if (job.state() != Delivery.PENDING) return false;
            if (job.mimeBase64() == null) {
                try {
                    var rendered = renderer.render(job, jobs.mailContext(scope, id), mailbox);
                    job = jobs.prepareMail(scope, id, rendered.subject(), rendered.body(), rendered.request(), clock.instant());
                } catch (IllegalArgumentException invalid) {
                    jobs.failPending(scope, id, "Outgoing content validation failed", clock.instant());
                    return false;
                } catch (IllegalStateException missingEvidence) {
                    return false;
                }
            }
            return dispatcher.dispatchMail(scope, id, sender);
        });
    }
}
