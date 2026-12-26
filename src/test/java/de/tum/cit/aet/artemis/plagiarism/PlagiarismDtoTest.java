package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismCaseScoreDTO;
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismMapping;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseDetailDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseInfoDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseOverviewDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismMatchDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismResultDetailsDTO;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

class PlagiarismDtoTest {

    @Test
    void detailConstructorHandlesPartialNamesAndLargeSubmissionCounts() {
        var dto = new PlagiarismCaseDetailDTO(1L, null, 2L, "student", null, "Student", null, null, null, null, 3L, "instructor", "Instructor", null, Long.MAX_VALUE, false, null,
                0);

        assertThat(dto.student().name()).isEqualTo("Student");
        assertThat(dto.verdictBy().name()).isEqualTo("Instructor");
        assertThat(dto.plagiarismSubmissionCount()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    void overviewConstructorHandlesPartialNamesAndLargeSubmissionCounts() {
        var dto = new PlagiarismCaseOverviewDTO(1L, null, 2L, "student", "Student", null, null, null, false, null, null, 3L, "instructor", null, "Instructor", Long.MAX_VALUE,
                false);

        assertThat(dto.student().name()).isEqualTo("Student");
        assertThat(dto.verdictBy().name()).isEqualTo("Instructor");
        assertThat(dto.plagiarismSubmissionCount()).isEqualTo(Integer.MAX_VALUE);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void mappingKeepsTheMoreSevereCaseOfAStudentInAnExercise(boolean moreSevereCaseFirst) {
        var lowerDeduction = new PlagiarismCaseScoreDTO(1L, 2L, PlagiarismVerdict.POINT_DEDUCTION, 10);
        var higherDeduction = new PlagiarismCaseScoreDTO(1L, 2L, PlagiarismVerdict.POINT_DEDUCTION, 50);
        var warning = new PlagiarismCaseScoreDTO(1L, 2L, PlagiarismVerdict.WARNING, 0);
        var withoutVerdict = new PlagiarismCaseScoreDTO(1L, 2L, null, 0);

        var mapping = PlagiarismMapping.fromScores(
                moreSevereCaseFirst ? List.of(higherDeduction, warning, withoutVerdict, lowerDeduction) : List.of(withoutVerdict, lowerDeduction, warning, higherDeduction));

        assertThat(mapping.getPlagiarismCase(1L, 2L)).isSameAs(higherDeduction);
    }

    @ParameterizedTest
    @EnumSource(value = PlagiarismVerdict.class, names = "POINT_DEDUCTION", mode = EnumSource.Mode.EXCLUDE)
    @NullSource
    void onlyAPointDeductionVerdictDeductsTheStoredPercentage(PlagiarismVerdict verdict) {
        var student = new User();
        student.setId(1L);
        var exercise = new TextExercise();
        exercise.setId(2L);
        // Earlier versions kept the percentage of a point deduction when the verdict changed to another one
        var earlierDeduction = plagiarismCase(student, exercise, verdict, 50);
        var pointDeduction = plagiarismCase(student, exercise, PlagiarismVerdict.POINT_DEDUCTION, 10);
        var detail = new PlagiarismCaseDetailDTO(1L, null, null, null, null, null, null, null, verdict, null, null, null, null, null, 0L, false, null, 50);

        assertThat(earlierDeduction.pointDeductionOfVerdict()).isZero();
        assertThat(pointDeduction.pointDeductionOfVerdict()).isEqualTo(10);
        assertThat(detail.verdictPointDeduction()).isZero();
        if (verdict != PlagiarismVerdict.PLAGIARISM) {
            var current = new PlagiarismCaseScoreDTO(1L, 2L, PlagiarismVerdict.POINT_DEDUCTION, 10);
            var mapping = PlagiarismMapping.fromScores(List.of(current, new PlagiarismCaseScoreDTO(1L, 2L, verdict, 50)));
            assertThat(mapping.getPlagiarismCase(1L, 2L)).isSameAs(current);
        }
    }

    private static PlagiarismCase plagiarismCase(User student, TextExercise exercise, PlagiarismVerdict verdict, int pointDeduction) {
        var plagiarismCase = new PlagiarismCase();
        plagiarismCase.setStudent(student);
        plagiarismCase.setExercise(exercise);
        plagiarismCase.setVerdict(verdict);
        plagiarismCase.setVerdictPointDeduction(pointDeduction);
        return plagiarismCase;
    }

    @Test
    void resultDetailsKeepsMissingSimilarityDistributionNull() {
        var dto = PlagiarismResultDetailsDTO.fromResult(new PlagiarismResult());

        assertThat(dto.similarityDistribution()).isNull();
    }

    /**
     * The OpenAPI specification marks these primitive components as required. {@code NON_EMPTY} must therefore keep {@code 0} and {@code false} in the JSON.
     */
    @Test
    void requiredPrimitivesSurviveNonEmptyInclusion() {
        var mapper = new JsonMapper();

        String detail = mapper
                .writeValueAsString(new PlagiarismCaseDetailDTO(1L, null, null, null, null, null, null, null, null, null, null, null, null, null, 0L, false, null, 0));
        assertThat(detail).contains("\"plagiarismSubmissionCount\":0", "\"createdByContinuousPlagiarismControl\":false", "\"verdictPointDeduction\":0");

        String overview = mapper
                .writeValueAsString(new PlagiarismCaseOverviewDTO(1L, null, null, null, null, null, null, null, false, null, null, null, null, null, null, 0L, false));
        assertThat(overview).contains("\"plagiarismSubmissionCount\":0", "\"createdByContinuousPlagiarismControl\":false", "\"hasStudentAnswer\":false");

        assertThat(mapper.writeValueAsString(new PlagiarismCaseInfoDTO(1L, null, false))).contains("\"createdByContinuousPlagiarismControl\":false");
        assertThat(mapper.writeValueAsString(new PlagiarismMatchDTO(0, 0, 0))).contains("\"startA\":0", "\"startB\":0", "\"length\":0");
    }
}
