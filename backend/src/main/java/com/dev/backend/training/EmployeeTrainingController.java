package com.dev.backend.training;

import com.dev.backend.training.EmployeeTrainingService.AssignmentResponse;
import com.dev.backend.training.EmployeeTrainingService.AssignmentStatus;
import com.dev.backend.training.EmployeeTrainingService.RatingResponse;
import com.dev.backend.user.User;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The employee reads the trainings assigned to them, marks them complete and rates them. */
@RestController
@RequestMapping("/api/employee")
@PreAuthorize("hasAuthority('EMPLOYEE')")
public class EmployeeTrainingController {
    private final EmployeeTrainingService trainings;

    public EmployeeTrainingController(EmployeeTrainingService trainings) {
        this.trainings = trainings;
    }

    @GetMapping("/training-assignments")
    public List<AssignmentResponse> listAssignments(@RequestParam(required = false) AssignmentStatus status,
                                                    @AuthenticationPrincipal User actor) {
        return trainings.listAssignments(actor, status);
    }

    @GetMapping("/training-assignments/{assignmentId}")
    public AssignmentResponse getAssignment(@PathVariable Long assignmentId, @AuthenticationPrincipal User actor) {
        return trainings.getAssignment(actor, assignmentId);
    }

    @PostMapping("/training-assignments/{assignmentId}/acknowledge")
    public AssignmentResponse acknowledge(@PathVariable Long assignmentId, @AuthenticationPrincipal User actor) {
        return trainings.acknowledge(actor, assignmentId);
    }

    @PostMapping("/trainings/{trainingId}/rating")
    @ResponseStatus(HttpStatus.CREATED)
    public RatingResponse createRating(@PathVariable Long trainingId, @RequestBody RatingRequest rating,
                                       @AuthenticationPrincipal User actor) {
        return trainings.createRating(actor, trainingId, rating.score(), rating.comment());
    }

    @GetMapping("/trainings/{trainingId}/rating")
    public RatingResponse getRating(@PathVariable Long trainingId, @AuthenticationPrincipal User actor) {
        return trainings.getRating(actor, trainingId);
    }

    @PutMapping("/trainings/{trainingId}/rating")
    public RatingResponse updateRating(@PathVariable Long trainingId, @RequestBody RatingRequest rating,
                                       @AuthenticationPrincipal User actor) {
        return trainings.updateRating(actor, trainingId, rating.score(), rating.comment());
    }

    @DeleteMapping("/trainings/{trainingId}/rating")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRating(@PathVariable Long trainingId, @AuthenticationPrincipal User actor) {
        trainings.deleteRating(actor, trainingId);
    }

    public record RatingRequest(Integer score, String comment) {}
}
