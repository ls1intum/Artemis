package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismMapping;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * The mapping tells the score calculation which plagiarism case applies to a student in an exercise, so it has to find the case of individual and of team participants.
 */
class PlagiarismMappingTest {

    private static User user(long id) {
        var user = new User();
        user.setId(id);
        return user;
    }

    private static TextExercise exercise(long id) {
        var exercise = new TextExercise();
        exercise.setId(id);
        return exercise;
    }

    private static PlagiarismCase caseOf(User student, TextExercise exercise, PlagiarismVerdict verdict) {
        var plagiarismCase = new PlagiarismCase();
        plagiarismCase.setStudent(student);
        plagiarismCase.setExercise(exercise);
        plagiarismCase.setVerdict(verdict);
        return plagiarismCase;
    }

    @Test
    void createFromPlagiarismCases_mapsTheCaseOfAStudentPerExercise() {
        var student = user(1L);
        var firstCase = caseOf(student, exercise(10L), PlagiarismVerdict.WARNING);
        var secondCase = caseOf(student, exercise(11L), PlagiarismVerdict.POINT_DEDUCTION);
        var caseOfOtherStudent = caseOf(user(2L), exercise(10L), PlagiarismVerdict.PLAGIARISM);

        var mapping = PlagiarismMapping.createFromPlagiarismCases(List.of(firstCase, secondCase, caseOfOtherStudent));

        assertThat(mapping.getPlagiarismCase(1L, 10L)).isSameAs(firstCase);
        assertThat(mapping.getPlagiarismCase(1L, 11L)).isSameAs(secondCase);
        assertThat(mapping.getPlagiarismCase(2L, 10L)).isSameAs(caseOfOtherStudent);
        assertThat(mapping.getPlagiarismCase(2L, 11L)).as("no case of this student in this exercise").isNull();
        assertThat(mapping.getPlagiarismCase(3L, 10L)).as("no case of this student at all").isNull();
        assertThat(mapping.getPlagiarismCasesForStudent(1L)).containsOnlyKeys(10L, 11L);
    }

    @Test
    void createFromPlagiarismCases_mapsTheCaseOfATeamToEveryMember() {
        var firstMember = user(1L);
        var secondMember = user(2L);
        var team = new Team();
        team.setStudents(Set.of(firstMember, secondMember));
        var teamCase = new PlagiarismCase();
        teamCase.setTeam(team);
        teamCase.setExercise(exercise(10L));

        var mapping = PlagiarismMapping.createFromPlagiarismCases(List.of(teamCase));

        assertThat(mapping.getPlagiarismCase(1L, 10L)).isSameAs(teamCase);
        assertThat(mapping.getPlagiarismCase(2L, 10L)).isSameAs(teamCase);
    }

    @Test
    void createFromPlagiarismCases_ignoresACaseWithoutStudentAndTeam() {
        var plagiarismCase = new PlagiarismCase();
        plagiarismCase.setExercise(exercise(10L));

        var mapping = PlagiarismMapping.createFromPlagiarismCases(List.of(plagiarismCase));

        assertThat(mapping.studentIdToExerciseIdToPlagiarismCaseMap()).isEmpty();
    }

    @Test
    void studentHasVerdict_considersAllExercisesOfTheStudentOnly() {
        var student = user(1L);
        var mapping = PlagiarismMapping.createFromPlagiarismCases(List.of(caseOf(student, exercise(10L), PlagiarismVerdict.WARNING), caseOf(student, exercise(11L), null),
                caseOf(user(2L), exercise(10L), PlagiarismVerdict.PLAGIARISM)));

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
