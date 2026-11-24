package com.dev.backend.training;

import com.dev.backend.training.TrainingManagementService.AssignmentRequest;
import com.dev.backend.training.TrainingManagementService.AssignmentResponse;
import com.dev.backend.training.TrainingManagementService.EmployeeOption;
import com.dev.backend.training.TrainingManagementService.TrainingRequest;
import com.dev.backend.training.TrainingManagementService.TrainingResponse;
import com.dev.backend.user.User;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The analyst creates trainings and assigns them to employees in their organization. */
@RestController
@RequestMapping("/api/analyst")
@PreAuthorize("hasAuthority('CYBERSECURITY_ANALYST')")
public class TrainingManagementController {
    private final TrainingManagementService trainings;

    public TrainingManagementController(TrainingManagementService trainings) {
        this.trainings = trainings;
    }

    @GetMapping("/trainings")
    public List<TrainingResponse> listTrainings(@RequestParam(required = false) String q,
                                                @AuthenticationPrincipal User actor) {
        return trainings.listTrainings(actor, q);
    }

    @GetMapping("/employees")
    public List<EmployeeOption> listEmployees(@AuthenticationPrincipal User actor) {
        return trainings.listAssignableEmployees(actor);
    }

    @PostMapping("/trainings")
    @ResponseStatus(HttpStatus.CREATED)
    public TrainingResponse createTraining(@RequestBody TrainingRequest training, @AuthenticationPrincipal User actor) {
        return trainings.createTraining(actor, training);
    }

    @PostMapping("/trainings/{trainingId}/assignments")
    @ResponseStatus(HttpStatus.CREATED)
    public List<AssignmentResponse> assignEmployees(@PathVariable Long trainingId,
                                                    @RequestBody AssignmentRequest assignment,
                                                    @AuthenticationPrincipal User actor) {
        return trainings.assignEmployees(actor, trainingId, assignment);
    }

    @GetMapping("/trainings/{trainingId}")
    public TrainingResponse getTraining(@PathVariable Long trainingId, @AuthenticationPrincipal User actor) {
        return trainings.getTraining(actor, trainingId);
    }

    @PutMapping("/trainings/{trainingId}")
    public TrainingResponse updateTraining(@PathVariable Long trainingId, @RequestBody TrainingRequest training,
                                           @AuthenticationPrincipal User actor) {
        return trainings.updateTraining(actor, trainingId, training);
    }

    @DeleteMapping("/trainings/{trainingId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archiveTraining(@PathVariable Long trainingId, @AuthenticationPrincipal User actor) {
        trainings.archiveTraining(actor, trainingId);
    }
}
