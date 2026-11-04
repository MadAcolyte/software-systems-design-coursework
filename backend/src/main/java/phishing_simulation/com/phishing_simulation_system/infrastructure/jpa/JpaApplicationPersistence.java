package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;
import jakarta.persistence.EntityManager;
import phishing_simulation.com.phishing_simulation_system.service.persistence.ApplicationPersistence;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignReport;
import phishing_simulation.com.phishing_simulation_system.domain.communication.Conversation;
import phishing_simulation.com.phishing_simulation_system.domain.training.*;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.repository.*;
import java.util.*;
import java.util.function.Function;
/** Uses the same unit of work as every injected repository, including nested calls. */
public final class JpaApplicationPersistence implements ApplicationPersistence {
    private final JpaUnitOfWork work;
    public JpaApplicationPersistence(JpaUnitOfWork work) { this.work = Objects.requireNonNull(work); }
    public <T> T read(Function<Context,T> action) { return work.read(em -> action.apply(new Session(em))); }
    public <T> T inTransaction(Function<Context,T> action) { return work.inTransaction(em -> action.apply(new Session(em))); }
    public CrudRepository<CampaignReport> reports() { return new JpaCampaignReportRepository(work); }
    public CommentRepository comments() { return new JpaCommentRepository(work); }
    public TrainingRepository trainings() { return new JpaTrainingRepository(work); }
    public TrainingAssignmentRepository assignments() { return new JpaTrainingAssignmentRepository(work); }
    public TrainingRatingRepository ratings() { return new JpaTrainingRatingRepository(work); }
    private record Session(EntityManager em) implements Context {
        public <T> T find(Class<T> type, Object id) { return em.find(type,id); }
        public <T> T getReference(Class<T> type, Object id) { return em.getReference(type,id); }
        public void persist(Object entity) { em.persist(entity); }
        public Optional<CampaignReport> reportForCampaign(Long id) {
            return em.createQuery("select r from CampaignReport r where r.campaign.id = :id", CampaignReport.class)
                .setParameter("id",id).getResultStream().findFirst();
        }
        public Optional<Conversation> conversationForTraining(Long id) {
            return em.createQuery("select distinct c from Conversation c left join fetch c.messages m left join fetch m.sender where c.trainingAssignment.id = :id", Conversation.class)
                .setParameter("id",id).getResultStream().findFirst();
        }
        public long pendingAssignments(Training training, User employee) {
            return em.createQuery("select count(a) from TrainingAssignment a where a.training = :training and a.employee = :employee and a.completedAt is null", Long.class)
                .setParameter("training",training).setParameter("employee",employee).getSingleResult();
        }
    }
}
