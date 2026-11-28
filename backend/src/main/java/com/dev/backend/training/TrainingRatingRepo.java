package com.dev.backend.training;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TrainingRatingRepo extends JpaRepository<TrainingRating, Long> {
    boolean existsByReviewer_IdAndTraining_Id(Long reviewerId, Long trainingId);

    Optional<TrainingRating> findByReviewer_IdAndTraining_Id(Long reviewerId, Long trainingId);
}
