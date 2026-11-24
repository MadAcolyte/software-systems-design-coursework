package com.dev.backend.repository;

import com.dev.backend.training.Training;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TrainingRepo extends JpaRepository<Training, Long> {
    List<Training> findByCreator_IdAndActiveTrueOrderByCreatedAtDescIdDesc(Long creatorId);

    List<Training> findByCreator_IdAndActiveTrueAndTitleContainingIgnoreCaseOrderByCreatedAtDescIdDesc(
            Long creatorId, String title);

    Optional<Training> findByIdAndCreator_Id(Long id, Long creatorId);
}
