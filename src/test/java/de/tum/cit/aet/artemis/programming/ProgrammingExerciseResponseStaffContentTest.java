package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismDetectionConfig;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseResponseDTO;

class ProgrammingExerciseResponseStaffContentTest {

    @Test
    void responseWithoutStaffContentKeepsWhatStudentsReadAndDropsTheRest() {
        var exercise = new ProgrammingExercise();
        exercise.setId(1L);
        exercise.setTitle("Sorting");
        exercise.setProblemStatement("Sort the list");
        exercise.setGradingInstructions("Rubric for assessors");
        var criterion = new GradingCriterion();
        criterion.setTitle("Style");
        exercise.setGradingCriteria(Set.of(criterion));
        exercise.setTestRepositoryUri("https://artemis.example/git/SORT/sort-tests.git");
        var template = new TemplateProgrammingExerciseParticipation();
        template.setId(2L);
        template.setRepositoryUri("https://artemis.example/git/SORT/sort-exercise.git");
        template.setBuildPlanId("SORT-BASE");
        exercise.setTemplateParticipation(template);
        var solution = new SolutionProgrammingExerciseParticipation();
        solution.setId(3L);
        solution.setRepositoryUri("https://artemis.example/git/SORT/sort-solution.git");
        solution.setBuildPlanId("SORT-SOLUTION");
        exercise.setSolutionParticipation(solution);
        var auxiliaryRepository = new AuxiliaryRepository();
        auxiliaryRepository.setName("helpers");
        auxiliaryRepository.setRepositoryUri("https://artemis.example/git/SORT/sort-helpers.git");
        exercise.setAuxiliaryRepositories(Set.of(auxiliaryRepository));
        var settings = new ExerciseSettingsDTO(null, PlagiarismDetectionConfigDTO.of(new PlagiarismDetectionConfig()), null);

        var full = ProgrammingExerciseResponseDTO.of(exercise, null, null, settings);
        assertThat(full.gradingInstructions()).isEqualTo("Rubric for assessors");
        assertThat(full.gradingCriteria()).hasSize(1);
        assertThat(full.testRepositoryUri()).isNotNull();
        assertThat(full.templateParticipation().repositoryUri()).isNotNull();
        assertThat(full.solutionParticipation().buildPlanId()).isEqualTo("SORT-SOLUTION");
        assertThat(full.auxiliaryRepositories()).hasSize(1);
        assertThat(full.plagiarismDetectionConfig()).isNotNull();

        var forStudents = full.withoutStaffContent();
        assertThat(forStudents.id()).isEqualTo(1L);
        assertThat(forStudents.title()).isEqualTo("Sorting");
        assertThat(forStudents.problemStatement()).isEqualTo("Sort the list");
        assertThat(forStudents.gradingInstructions()).isNull();
        assertThat(forStudents.gradingCriteria()).isNull();
        assertThat(forStudents.testRepositoryUri()).isNull();
        assertThat(forStudents.auxiliaryRepositories()).isNull();
        assertThat(forStudents.plagiarismDetectionConfig()).isNull();
        for (var participation : new Object[] { forStudents.templateParticipation(), forStudents.solutionParticipation() }) {
            assertThat(participation).hasFieldOrPropertyWithValue("repositoryUri", null).hasFieldOrPropertyWithValue("buildPlanId", null).hasFieldOrPropertyWithValue("submissions",
                    null);
        }
        assertThat(forStudents.templateParticipation().id()).isEqualTo(2L);
        assertThat(forStudents.solutionParticipation().id()).isEqualTo(3L);
    }
}
