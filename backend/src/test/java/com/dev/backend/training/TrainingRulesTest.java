package com.dev.backend.training;

import com.dev.backend.error.ConflictException;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.organization.Organization;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/** Broken training rules surface as domain exceptions, which the API maps to 400 or 409. */
class TrainingRulesTest {
    private static final Instant NOW = Instant.parse("2026-11-24T10:00:00Z");
    private final Organization organization = new Organization(1L);
    private final User analyst = new User(1L, "Ana", "Lyst", "analyst@example.com", null, null, NOW,
            UserRole.CYBERSECURITY_ANALYST, organization);
    private final User employee = new User(2L, "Em", "Ployee", "employee@example.com", null, null, NOW,
            UserRole.EMPLOYEE, organization);

    @Test
    void createsTrainingWithContent() {
        Training training = new Training("Phishing basics", null, "Look at the sender.", null, analyst, NOW);

        assertEquals("Phishing basics", training.getTitle());
        assertTrue(training.isActive());
    }

    @Test
    void rejectsBlankTitle() {
        assertThrows(InvalidInputException.class,
                () -> new Training(" ", null, "Content", null, analyst, NOW));
    }

    @Test
    void rejectsTrainingWithoutContentOrUrl() {
        assertThrows(InvalidInputException.class,
                () -> new Training("Title", null, " ", null, analyst, NOW));
    }

    @Test
    void rejectsNonHttpMaterialUrl() {
        assertThrows(InvalidInputException.class,
                () -> new Training("Title", null, null, "ftp://example.com/file", analyst, NOW));
    }

    @Test
    void rejectsRatingScoreOutsideOneToFive() {
        TrainingAssignment assignment = completedAssignment();

        assertThrows(InvalidInputException.class,
                () -> new TrainingRating(employee, assignment, 6, null, NOW.plusSeconds(120)));
    }

    @Test
    void rejectsAcknowledgementBeforeAssignment() {
        TrainingAssignment assignment = new TrainingAssignment(training(), employee, analyst, NOW);

        assertThrows(ConflictException.class, () -> assignment.acknowledgeMaterial(NOW.minusSeconds(1)));
        assertFalse(assignment.isCompleted());
    }

    private TrainingAssignment completedAssignment() {
        TrainingAssignment assignment = new TrainingAssignment(training(), employee, analyst, NOW);
        assignment.acknowledgeMaterial(NOW.plusSeconds(60));
        return assignment;
    }

    private Training training() {
        return new Training("Title", null, "Content", null, analyst, NOW);
    }
}
