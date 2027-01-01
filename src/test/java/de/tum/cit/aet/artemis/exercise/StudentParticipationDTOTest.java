package de.tum.cit.aet.artemis.exercise;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;

class StudentParticipationDTOTest {

    private static final ParticipationRowDTO ROW = new ParticipationRowDTO(1L, ProgrammingExerciseStudentParticipation.class, false, InitializationState.INITIALIZED, null, null,
            null, "https://artemis.example/git/PROJECT/project-student1.git", "main", "PROJECT-STUDENT1", 2L, "student1", "First", "Last", null, null, null, null);

    @Test
    void anonymousParticipationContainsNothingThatIdentifiesTheStudent() {
        var participation = StudentParticipationDTO.of(ROW, false);

        assertThat(participation.id()).isEqualTo(1L);
        assertThat(participation.initializationState()).isEqualTo(InitializationState.INITIALIZED);
        assertThat(participation)
                .extracting(StudentParticipationDTO::participantName, StudentParticipationDTO::participantIdentifier, StudentParticipationDTO::student,
                        StudentParticipationDTO::team, StudentParticipationDTO::repositoryUri, StudentParticipationDTO::buildPlanId, StudentParticipationDTO::branch)
                .containsOnlyNulls();
    }

    @Test
    void identifiedParticipationContainsTheStudentAndTheRepository() {
        var participation = StudentParticipationDTO.of(ROW, true);

        assertThat(participation.participantIdentifier()).isEqualTo("student1");
        assertThat(participation.student().getLogin()).isEqualTo("student1");
        assertThat(participation.repositoryUri()).isEqualTo(ROW.repositoryUri());
        assertThat(participation.buildPlanId()).isEqualTo(ROW.buildPlanId());
    }
}
