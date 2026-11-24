package com.dev.backend.training;

import com.dev.backend.error.ConflictException;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.error.NotFoundException;
import com.dev.backend.repository.TrainingAssignmentRepo;
import com.dev.backend.repository.TrainingRatingRepo;
import com.dev.backend.user.User;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Read and complete an employee's own training assignments, and rate the trainings they finished. */
@Service
@Transactional(readOnly = true)
public class EmployeeTrainingService {
    private final TrainingAssignmentRepo assignments;
    private final TrainingRatingRepo ratings;

    public EmployeeTrainingService(TrainingAssignmentRepo assignments, TrainingRatingRepo ratings) {
        this.assignments = assignments;
        this.ratings = ratings;
    }

    public List<AssignmentResponse> listAssignments(User employee, AssignmentStatus status) {
        List<AssignmentResponse> responses = new ArrayList<>();
        for (TrainingAssignment assignment : assignments.findByEmployee_IdOrderByAssignedAtDescIdDesc(employee.getId())) {
            if (status == AssignmentStatus.PENDING && assignment.isCompleted()) {
                continue;
            }
            if (status == AssignmentStatus.COMPLETED && !assignment.isCompleted()) {
                continue;
            }
            responses.add(AssignmentResponse.from(assignment));
        }
        return List.copyOf(responses);
    }

    public AssignmentResponse getAssignment(User employee, Long assignmentId) {
        return AssignmentResponse.from(requireAssignment(employee, assignmentId));
    }

    @Transactional
    public AssignmentResponse acknowledge(User employee, Long assignmentId) {
        TrainingAssignment assignment = requireAssignment(employee, assignmentId);
        try {
            assignment.acknowledgeMaterial(Instant.now());
        } catch (IllegalArgumentException error) {
            throw new ConflictException(error.getMessage());
        }
        assignments.save(assignment);
        return AssignmentResponse.from(assignment);
    }

    @Transactional
    public RatingResponse createRating(User employee, Long trainingId, Integer score, String comment) {
        int validScore = validateScore(score);
        if (ratings.existsByReviewer_IdAndTraining_Id(employee.getId(), trainingId)) {
            throw new ConflictException("Rating already exists; use PUT to change it");
        }
        TrainingAssignment assignment = assignments
                .findFirstByEmployee_IdAndTraining_IdAndCompletedAtIsNotNullOrderByCompletedAtDescIdDesc(
                        employee.getId(), trainingId)
                .orElseThrow(() -> new ConflictException("A completed assignment is required to rate this training"));

        TrainingRating rating = new TrainingRating(assignment.getEmployee(), assignment, validScore, comment, Instant.now());
        try {
            // Flush here so the database's unique constraint also handles simultaneous POST requests.
            ratings.saveAndFlush(rating);
        } catch (DataIntegrityViolationException error) {
            throw new ConflictException("Rating conflicts with existing data");
        }
        return RatingResponse.from(rating);
    }

    public RatingResponse getRating(User employee, Long trainingId) {
        return RatingResponse.from(requireRating(employee, trainingId));
    }

    @Transactional
    public RatingResponse updateRating(User employee, Long trainingId, Integer score, String comment) {
        TrainingRating rating = requireRating(employee, trainingId);
        rating.updateReview(validateScore(score), comment);
        ratings.save(rating);
        return RatingResponse.from(rating);
    }

    @Transactional
    public void deleteRating(User employee, Long trainingId) {
        ratings.delete(requireRating(employee, trainingId));
    }

    /** Scoping the lookup by employee keeps another employee's assignment from being read or changed. */
    private TrainingAssignment requireAssignment(User employee, Long assignmentId) {
        return assignments.findByIdAndEmployee_Id(assignmentId, employee.getId())
                .orElseThrow(() -> new NotFoundException("Assignment not found"));
    }

    private TrainingRating requireRating(User employee, Long trainingId) {
        return ratings.findByReviewer_IdAndTraining_Id(employee.getId(), trainingId)
                .orElseThrow(() -> new NotFoundException("Rating not found"));
    }

    private static int validateScore(Integer score) {
        if (score == null) {
            throw new InvalidInputException("Score is required");
        }
        try {
            return TrainingValidation.requireRatingScore(score);
        } catch (IllegalArgumentException error) {
            throw new InvalidInputException(error.getMessage());
        }
    }

    public enum AssignmentStatus { PENDING, COMPLETED }

    public record TrainingResponse(Long id, String title, String description, String learningContent, String materialUrl) {
        private static TrainingResponse from(Training training) {
            return new TrainingResponse(training.getId(), training.getTitle(), training.getDescription(),
                    training.getLearningContent(), training.getMaterialUrl());
        }
    }

    public record AssignmentResponse(Long id, AssignmentStatus status, Instant assignedAt,
                                     Instant materialAcknowledgedAt, Instant completedAt, TrainingResponse training) {
        private static AssignmentResponse from(TrainingAssignment assignment) {
            AssignmentStatus status = assignment.isCompleted() ? AssignmentStatus.COMPLETED : AssignmentStatus.PENDING;
            return new AssignmentResponse(assignment.getId(), status, assignment.getAssignedAt(),
                    assignment.getMaterialAcknowledgedAt(), assignment.getCompletedAt(),
                    TrainingResponse.from(assignment.getTraining()));
        }
    }

    public record RatingResponse(Long id, Long trainingId, int score, String comment, Instant createdAt) {
        private static RatingResponse from(TrainingRating rating) {
            return new RatingResponse(rating.getId(), rating.getTraining().getId(), rating.getScore(),
                    rating.getCommentText(), rating.getCreatedAt());
        }
    }
}
