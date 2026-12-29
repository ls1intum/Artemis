package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismCaseScoreDTO;
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismMapping;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;

/**
 * The mapping tells the score calculation which plagiarism case applies to a student in an exercise.
 */
class PlagiarismMappingTest {

    @Test
    void fromScores_mapsTheCaseOfAStudentPerExercise() {
        var firstCase = new PlagiarismCaseScoreDTO(1L, 10L, PlagiarismVerdict.WARNING, 0);
        var secondCase = new PlagiarismCaseScoreDTO(1L, 11L, PlagiarismVerdict.POINT_DEDUCTION, 20);
        var caseOfOtherStudent = new PlagiarismCaseScoreDTO(2L, 10L, PlagiarismVerdict.PLAGIARISM, 0);

        var mapping = PlagiarismMapping.fromScores(List.of(firstCase, secondCase, caseOfOtherStudent));

        assertThat(mapping.getPlagiarismCase(1L, 10L)).isSameAs(firstCase);
        assertThat(mapping.getPlagiarismCase(1L, 11L)).isSameAs(secondCase);
        assertThat(mapping.getPlagiarismCase(2L, 10L)).isSameAs(caseOfOtherStudent);
        assertThat(mapping.getPlagiarismCase(2L, 11L)).as("no case of this student in this exercise").isNull();
        assertThat(mapping.getPlagiarismCase(3L, 10L)).as("no case of this student at all").isNull();
        assertThat(mapping.getPlagiarismCasesForStudent(1L)).containsOnlyKeys(10L, 11L);
    }

    @Test
    void studentHasVerdict_considersAllExercisesOfTheStudentOnly() {
        var mapping = PlagiarismMapping.fromScores(List.of(new PlagiarismCaseScoreDTO(1L, 10L, PlagiarismVerdict.WARNING, 0), new PlagiarismCaseScoreDTO(1L, 11L, null, 0),
                new PlagiarismCaseScoreDTO(2L, 10L, PlagiarismVerdict.PLAGIARISM, 0)));

        assertThat(mapping.studentHasVerdict(1L, PlagiarismVerdict.WARNING)).isTrue();
        assertThat(mapping.studentHasVerdict(1L, PlagiarismVerdict.PLAGIARISM)).as("the verdict of another student does not count").isFalse();
        assertThat(mapping.studentHasVerdict(2L, PlagiarismVerdict.PLAGIARISM)).isTrue();
        assertThat(mapping.studentHasVerdict(3L, PlagiarismVerdict.PLAGIARISM)).as("a student without cases").isFalse();
    }

    @Test
    void empty_hasNoCases() {
        var mapping = PlagiarismMapping.empty();

        assertThat(mapping.getPlagiarismCase(1L, 10L)).isNull();
        assertThat(mapping.getPlagiarismCasesForStudent(1L)).isEmpty();
        assertThat(mapping.studentHasVerdict(1L, PlagiarismVerdict.PLAGIARISM)).isFalse();
    }
}
