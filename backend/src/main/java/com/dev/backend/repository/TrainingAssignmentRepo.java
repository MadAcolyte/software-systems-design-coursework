package com.dev.backend.repository;

import com.dev.backend.training.TrainingAssignment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TrainingAssignmentRepo extends JpaRepository<TrainingAssignment, Long> {
    List<TrainingAssignment> findByEmployee_IdOrderByAssignedAtDescIdDesc(Long employeeId);

    Optional<TrainingAssignment> findByIdAndEmployee_Id(Long id, Long employeeId);

    boolean existsByTraining_IdAndEmployee_Id(Long trainingId, Long employeeId);

    Optional<TrainingAssignment> findFirstByEmployee_IdAndTraining_IdAndCompletedAtIsNotNullOrderByCompletedAtDescIdDesc(
            Long employeeId, Long trainingId);
}
