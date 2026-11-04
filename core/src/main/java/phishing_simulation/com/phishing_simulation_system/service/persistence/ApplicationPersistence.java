package phishing_simulation.com.phishing_simulation_system.service.persistence;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignReport;
import phishing_simulation.com.phishing_simulation_system.domain.communication.Conversation;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.repository.*;
import phishing_simulation.com.phishing_simulation_system.domain.training.Training;

import java.util.Optional;
import java.util.function.Function;

public interface ApplicationPersistence {
    <T> T read(Function<Context, T> action);

    <T> T inTransaction(Function<Context, T> action);

    CrudRepository<CampaignReport> reports();

    CommentRepository comments();

    TrainingRepository trainings();

    TrainingAssignmentRepository assignments();

    TrainingRatingRepository ratings();

    interface Context {
        <T> T find(Class<T> type, Object id);

        <T> T getReference(Class<T> type, Object id);

        void persist(Object entity);

        Optional<CampaignReport> reportForCampaign(Long id);

        Optional<Conversation> conversationForTraining(Long id);

        long pendingAssignments(Training training, User employee);
    }
}
