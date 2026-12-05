package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseStudentParticipationDTO;
import de.tum.cit.aet.artemis.programming.dto.RepositoryWriteAccessDTO;

class ProgrammingExerciseStudentParticipationDTOTest {

    @Test
    void aMaskedAssessmentRetainsTheWriteDecisionWithoutExposingTheOwnersCloneAddressOrIdentity() {
        var student = new User();
        student.setId(7L);
        student.setLogin("owner");
        var participation = new ProgrammingExerciseStudentParticipation();
        participation.setId(12L);
        participation.setParticipant(student);
        participation.setRepositoryUri("https://artemis.example/git/course/owner.git");
        participation.setBranch("main");
        participation.setBuildPlanId("assignment-owner");
        var access = new RepositoryWriteAccessDTO(false, ZonedDateTime.parse("2025-05-01T10:00:00Z"));
        var dto = ProgrammingExerciseStudentParticipationDTO.of(participation, null, List.of(), access);
        assertThat(dto.repositoryWriteAccess()).isEqualTo(access);
        assertThat(dto.student().login()).isEqualTo("owner");

        var anonymous = dto.withoutParticipantInformation();
        assertThat(anonymous.repositoryWriteAccess()).isEqualTo(access);
        assertThat(anonymous.id()).isEqualTo(dto.id());
        assertThat(anonymous.submissions()).isEmpty();
        assertThat(anonymous.student()).isNull();
        assertThat(anonymous.participantIdentifier()).isNull();
        assertThat(anonymous.participantName()).isNull();
        assertThat(anonymous.repositoryUri()).isNull();
        assertThat(anonymous.branch()).isNull();
        assertThat(anonymous.buildPlanId()).isNull();
        assertThat(ProgrammingExerciseStudentParticipationDTO.of(null, null, List.of(), access)).isNull();
        assertThat(ProgrammingExerciseStudentParticipationDTO.of(null, null)).isNull();
    }
}
