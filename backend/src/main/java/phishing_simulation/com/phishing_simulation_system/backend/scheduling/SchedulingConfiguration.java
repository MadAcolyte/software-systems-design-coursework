package phishing_simulation.com.phishing_simulation_system.backend.scheduling;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import phishing_simulation.com.phishing_simulation_system.backend.gmail.GmailOutboundService;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.ScheduledWorkStore;
import phishing_simulation.com.phishing_simulation_system.service.messaging.ChatbotService;

import java.time.Clock;

@Configuration
@Profile("mvp")
public class SchedulingConfiguration {
    @Bean(initMethod = "start", destroyMethod = "close")
    PendingWorkScheduler pendingWorkScheduler(JpaUnitOfWork tx, DurableWorkRepository jobs, Clock clock,
                                              ObjectProvider<GmailOutboundService> outbound, ObjectProvider<ChatbotService> chatbot, Environment env) {
        var sender = outbound.getIfAvailable();
        var ai = chatbot.getIfAvailable();
        return new PendingWorkScheduler(new ScheduledWorkStore(tx), jobs, clock,
                env.getProperty("MVP_WORK_BATCH_SIZE", Integer.class, 20),
                sender == null ? null : sender::dispatch, ai == null ? null : ai::processReply);
    }
}
