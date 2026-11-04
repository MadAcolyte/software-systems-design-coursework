package phishing_simulation.com.phishing_simulation_system.service.training;

import phishing_simulation.com.phishing_simulation_system.service.persistence.ApplicationPersistence;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign;
import phishing_simulation.com.phishing_simulation_system.domain.identity.AccountStatus;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.domain.repository.CampaignRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.TrainingAssignmentRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.TrainingRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.UserRepository;
import phishing_simulation.com.phishing_simulation_system.domain.training.Training;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingAssignment;

import java.time.Clock;
import java.util.*;

/**
 * Training library and assignments for the signed-in analyst.
 */
public final class TrainingManagementService {
    private final ApplicationPersistence work;
    private final TrainingRepository trainings;
    private final TrainingAssignmentRepository assignments;
    private final UserRepository users;
    private final CampaignRepository campaigns;
    private final User analyst;
    private final Clock clock;

    public TrainingManagementService(ApplicationPersistence work, UserRepository users,
                                     CampaignRepository campaigns, User analyst, Clock clock) {
        this.work = Objects.requireNonNull(work);
        this.trainings = work.trainings();
        this.assignments = work.assignments();
        this.users = Objects.requireNonNull(users);
        this.campaigns = Objects.requireNonNull(campaigns);
        this.analyst = Objects.requireNonNull(analyst);
        this.clock = Objects.requireNonNull(clock);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }

    public List<Training> findTrainings(String search) {
        String query = normalize(search);
        return trainings.findAll().stream()
                .filter(Training::isActive)
                .filter(training -> training.getTitle().toLowerCase(Locale.ROOT).contains(query))
                .toList();
    }

    public List<Campaign> findCampaigns() {
        return campaigns.findAll().stream()
                .filter(campaign -> campaign.getAnalyst().sameIdentityAs(analyst)).toList();
    }

    public List<User> findEmployees(String search, Campaign campaign) {
        String query = normalize(search);
        return users.findAll().stream()
                .filter(user -> user.getUserRole() == UserRole.EMPLOYEE
                        && user.getAccountStatus() == AccountStatus.ACTIVE)
                .filter(user -> user.getFullName().toLowerCase(Locale.ROOT).contains(query)
                        || user.getEmail().toLowerCase(Locale.ROOT).contains(query))
                .filter(user -> campaign == null || campaign.getTargets().stream()
                        .anyMatch(result -> result.getTargetEmployee().sameIdentityAs(user)))
                .toList();
    }

    public List<TrainingAssignment> findAssignments(String search, String status) {
        String query = normalize(search);
        return assignments.findAll().stream()
                .filter(assignment -> assignment.getAssignedBy().sameIdentityAs(analyst))
                .filter(assignment -> assignment.getTraining().getTitle().toLowerCase(Locale.ROOT).contains(query)
                        || assignment.getEmployee().getFullName().toLowerCase(Locale.ROOT).contains(query))
                .filter(assignment -> status == null || status.equals("All statuses")
                        || status.equals("Completed") == assignment.isCompleted())
                .toList();
    }

    public Training create(String title, String description, String content, String url) {
        requireAnalyst();
        Training training = new Training(title, description, content, url, analyst, clock.instant());
        trainings.save(training);
        return training;
    }

    public void update(Training training, String title, String description, String content, String url) {
        requireOwned(training);
        training.updateMaterial(title, description, content, url);
        trainings.save(training);
    }

    public void archive(Training training) {
        requireOwned(training);
        training.markAsInactive();
        trainings.save(training);
    }

    public void assign(Training training, List<User> employees) {
        requireAnalyst();
        if (training == null || !training.isActive() || training.getId() == null
                || employees == null || employees.isEmpty()) {
            throw new IllegalArgumentException("Select an active training and at least one employee.");
        }
        Set<Long> selectedIds = new HashSet<>();
        for (User employee : employees) {
            if (employee == null || employee.getId() == null || !selectedIds.add(employee.getId())
                    || employee.getUserRole() != UserRole.EMPLOYEE
                    || employee.getAccountStatus() != AccountStatus.ACTIVE) {
                throw new IllegalArgumentException("Select distinct active employees.");
            }
        }
        work.inTransaction(manager -> {
            Training managedTraining = manager.find(Training.class, training.getId());
            User managedAnalyst = manager.find(User.class, analyst.getId());
            if (managedTraining == null || !managedTraining.isActive()) {
                throw new IllegalArgumentException("Training is no longer available.");
            }
            for (Long employeeId : selectedIds) {
                User employee = manager.find(User.class, employeeId);
                if (employee == null || employee.getUserRole() != UserRole.EMPLOYEE
                        || employee.getAccountStatus() != AccountStatus.ACTIVE) {
                    throw new IllegalArgumentException("Employee is no longer available.");
                }
                Long existing = manager.pendingAssignments(managedTraining, employee);
                if (existing > 0) {
                    throw new IllegalArgumentException(employee.getFullName() + " already has this training.");
                }
                manager.persist(new TrainingAssignment(managedTraining, employee, managedAnalyst, clock.instant()));
            }
            return null;
        });
    }

    public void deleteAssignment(TrainingAssignment assignment) {
        requireAnalyst();
        if (assignment == null || !assignment.getAssignedBy().sameIdentityAs(analyst)
                || assignment.isCompleted()) {
            throw new IllegalArgumentException("Only an unfinished assignment can be removed.");
        }
        assignments.delete(assignment);
    }

    private void requireOwned(Training training) {
        requireAnalyst();
        if (training == null || !training.getCreator().sameIdentityAs(analyst) || !training.isActive()) {
            throw new IllegalArgumentException("Select one of your active trainings.");
        }
    }

    private void requireAnalyst() {
        if (analyst.getUserRole() != UserRole.CYBERSECURITY_ANALYST
                || analyst.getAccountStatus() != AccountStatus.ACTIVE) {
            throw new IllegalStateException("An active analyst is required.");
        }
    }
}
