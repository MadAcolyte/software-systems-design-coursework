package phishing_simulation.com.phishing_simulation_system.domain.communication;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignResult;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingAssignment;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

// Hibernate creates these columns; the runtime database is selected through environment settings.
@SuppressWarnings("JpaDataSourceORMInspection")
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Conversation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    // Hibernate reads and updates the optimistic-lock version through field access.
    @SuppressWarnings("unused")
    private long version;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ConversationType type;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "simulation_id")
    private CampaignResult simulation;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "training_assignment_id")
    private TrainingAssignment trainingAssignment;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private User employee;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "analyst_id", nullable = false)
    private User analyst;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @OneToMany(mappedBy = "conversation", cascade = {CascadeType.PERSIST, CascadeType.MERGE})
    @OrderBy("sentAt ASC, id ASC")
    private final List<ChatMessage> messages = new ArrayList<>();

    public Conversation(ConversationType type, CampaignResult simulation, Instant createdAt) {
        this.type = Objects.requireNonNull(type);
        this.simulation = Objects.requireNonNull(simulation);
        this.employee = simulation.getTargetEmployee();
        this.analyst = simulation.getCampaign().getAnalyst();
        this.createdAt = requireCreationTime(createdAt, simulation.getCampaign().getCreatedAt());
    }

    /** Training conversations are always analyst support, never simulated attacks. */
    public Conversation(TrainingAssignment assignment, Instant createdAt) {
        this.type = ConversationType.ANALYST_SUPPORT;
        this.trainingAssignment = Objects.requireNonNull(assignment);
        this.employee = assignment.getEmployee();
        this.analyst = assignment.getAssignedBy();
        this.createdAt = requireCreationTime(createdAt, assignment.getAssignedAt());
    }

    public List<ChatMessage> getMessages() { return Collections.unmodifiableList(messages); }

    public ChatMessage addHumanMessage(User sender, String content, Instant sentAt) {
        Objects.requireNonNull(sender, "Sender is required");
        if (!employee.sameIdentityAs(sender) && !analyst.sameIdentityAs(sender)) {
            throw new IllegalArgumentException("Sender is not a conversation participant");
        }
        return addMessage(sender, false, content, sentAt);
    }

    public ChatMessage addAiMessage(String content, Instant sentAt) {
        if (type != ConversationType.SIMULATION) {
            throw new IllegalStateException("AI attacker messages are allowed only in simulation conversations");
        }
        return addMessage(null, true, content, sentAt);
    }

    private ChatMessage addMessage(User sender, boolean aiSender, String content, Instant sentAt) {
        Objects.requireNonNull(sentAt);
        if (sentAt.isBefore(createdAt)) {
            throw new IllegalArgumentException("Message precedes conversation creation");
        }
        ChatMessage message = new ChatMessage(this, sender, aiSender, content, sentAt);
        messages.add(message);
        return message;
    }

    private static Instant requireCreationTime(Instant time, Instant earliest) {
        Objects.requireNonNull(time);
        if (time.isBefore(earliest)) {
            throw new IllegalArgumentException("Conversation precedes its activity");
        }
        return time;
    }
}
