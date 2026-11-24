package com.dev.backend.training;

import com.dev.backend.error.ConflictException;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.error.NotFoundException;
import com.dev.backend.repository.TrainingAssignmentRepo;
import com.dev.backend.repository.TrainingRepo;
import com.dev.backend.repository.UserRepo;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The analyst publishes trainings and assigns them to employees in their own organization. */
@Service
@Transactional(readOnly = true)
public class TrainingManagementService {
    private final TrainingRepo trainings;
    private final UserRepo users;
    private final TrainingAssignmentRepo assignments;

    public TrainingManagementService(TrainingRepo trainings, UserRepo users, TrainingAssignmentRepo assignments) {
        this.trainings = trainings;
        this.users = users;
        this.assignments = assignments;
    }

    public List<TrainingResponse> listTrainings(User analyst, String query) {
        List<Training> results;
        if (query == null || query.isBlank()) {
            results = trainings.findByCreator_IdAndActiveTrueOrderByCreatedAtDescIdDesc(analyst.getId());
        } else {
            results = trainings.findByCreator_IdAndActiveTrueAndTitleContainingIgnoreCaseOrderByCreatedAtDescIdDesc(
                    analyst.getId(), query.strip());
        }
        return results.stream().map(TrainingResponse::from).toList();
    }

    /** Lists the active employees the analyst may assign a training to. */
    public List<EmployeeOption> listAssignableEmployees(User analyst) {
        return users.findAllByOrganization_Id(analyst.requireOrganizationId()).stream()
                .filter(user -> user.getRole() == UserRole.EMPLOYEE)
                .map(EmployeeOption::from)
                .toList();
    }

    @Transactional
    public TrainingResponse createTraining(User analyst, TrainingRequest request) {
        validateRequest(request);
        Training training;
        try {
            training = new Training(request.title(), request.description(), request.learningContent(),
                    request.materialUrl(), analyst, Instant.now());
        } catch (IllegalArgumentException error) {
            throw new InvalidInputException(error.getMessage());
        }
        return TrainingResponse.from(trainings.save(training));
    }

    @Transactional
    public List<AssignmentResponse> assignEmployees(User analyst, Long trainingId, AssignmentRequest request) {
        Training training = requireTraining(analyst, trainingId);
        if (!training.isActive()) {
            throw new ConflictException("Archived training cannot be assigned");
        }
        List<Long> employeeIds = requireEmployeeIds(request);

        Instant assignedAt = Instant.now();
        List<TrainingAssignment> created = new ArrayList<>();
        for (Long employeeId : employeeIds) {
            User employee = requireAssignableEmployee(analyst, employeeId);
            if (assignments.existsByTraining_IdAndEmployee_Id(trainingId, employeeId)) {
                throw new ConflictException("Employee already assigned: " + employeeId);
            }
            created.add(new TrainingAssignment(training, employee, analyst, assignedAt));
        }
        return assignments.saveAll(created).stream().map(AssignmentResponse::from).toList();
    }

    public TrainingResponse getTraining(User analyst, Long trainingId) {
        return TrainingResponse.from(requireTraining(analyst, trainingId));
    }

    @Transactional
    public TrainingResponse updateTraining(User analyst, Long trainingId, TrainingRequest request) {
        Training training = requireTraining(analyst, trainingId);
        if (!training.isActive()) {
            throw new ConflictException("Archived training cannot be edited");
        }
        validateRequest(request);
        try {
            training.updateMaterial(request.title(), request.description(), request.learningContent(),
                    request.materialUrl());
        } catch (IllegalArgumentException error) {
            throw new InvalidInputException(error.getMessage());
        }
        return TrainingResponse.from(trainings.save(training));
    }

    @Transactional
    public void archiveTraining(User analyst, Long trainingId) {
        Training training = requireTraining(analyst, trainingId);
        training.markAsInactive();
        trainings.save(training);
    }

    /** Scoping by creator keeps an analyst from reading or changing another analyst's training. */
    private Training requireTraining(User analyst, Long trainingId) {
        return trainings.findByIdAndCreator_Id(trainingId, analyst.getId())
                .orElseThrow(() -> new NotFoundException("Training not found"));
    }

    private User requireAssignableEmployee(User analyst, Long employeeId) {
        User employee = users.findByIdAndOrganization_Id(employeeId, analyst.requireOrganizationId())
                .orElseThrow(() -> new NotFoundException("Employee not found: " + employeeId));
        if (employee.getRole() != UserRole.EMPLOYEE) {
            throw new InvalidInputException("An employee is required: " + employeeId);
        }
        return employee;
    }

    private static List<Long> requireEmployeeIds(AssignmentRequest request) {
        String message = "A non-empty list of distinct positive employee IDs is required";
        if (request == null || request.employeeIds() == null || request.employeeIds().isEmpty()) {
            throw new InvalidInputException(message);
        }
        Set<Long> seen = new HashSet<>();
        for (Long employeeId : request.employeeIds()) {
            if (employeeId == null || employeeId <= 0 || !seen.add(employeeId)) {
                throw new InvalidInputException(message);
            }
        }
        return request.employeeIds();
    }

    private static void validateRequest(TrainingRequest request) {
        if (request == null) {
            throw new InvalidInputException("Training is required");
        }
        if (request.title() != null && request.title().length() > 255) {
            throw new InvalidInputException("Training title must not exceed 255 characters");
        }
    }

    public record AssignmentRequest(List<Long> employeeIds) {}

    public record AssignmentResponse(Long id, Long trainingId, Long employeeId, Instant assignedAt) {
        private static AssignmentResponse from(TrainingAssignment assignment) {
            return new AssignmentResponse(assignment.getId(), assignment.getTraining().getId(),
                    assignment.getEmployee().getId(), assignment.getAssignedAt());
        }
    }

    public record EmployeeOption(Long id, String name, String surname, String email) {
        private static EmployeeOption from(User user) {
            return new EmployeeOption(user.getId(), user.getName(), user.getSurname(), user.getEmail());
        }
    }

    public record TrainingRequest(String title, String description, String learningContent, String materialUrl) {}

    public record TrainingResponse(Long id, String title, String description, String learningContent,
                                   String materialUrl, Instant createdAt, boolean active) {
        private static TrainingResponse from(Training training) {
            return new TrainingResponse(training.getId(), training.getTitle(), training.getDescription(),
                    training.getLearningContent(), training.getMaterialUrl(), training.getCreatedAt(),
                    training.isActive());
        }
    }
}
