package de.tum.cit.aet.artemis.plagiarism.api.dtos;

import java.util.Comparator;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The plagiarism information needed by the course score calculation.
 *
 * @param studentId      the affected student
 * @param exerciseId     the affected exercise
 * @param verdict        the plagiarism verdict, if one has been made
 * @param pointDeduction the percentage deducted from the exercise score for a point-deduction verdict, 0 for any other verdict
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PlagiarismCaseScoreDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long studentId, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long exerciseId,
        @Nullable PlagiarismVerdict verdict, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int pointDeduction) {

    /**
     * Keeps a percentage stored with another verdict, see {@link PlagiarismVerdict#pointDeductionOf}, out of the score calculation.
     */
    public PlagiarismCaseScoreDTO {
        pointDeduction = PlagiarismVerdict.pointDeductionOf(verdict, pointDeduction);
    }

    /**
     * Orders cases by how strongly they affect the score: by the severity of their verdict, and between two point deductions by the deducted percentage.
     */
    private static final Comparator<PlagiarismCaseScoreDTO> BY_SEVERITY = Comparator.comparing(PlagiarismCaseScoreDTO::verdict, PlagiarismVerdict.BY_SEVERITY)
            .thenComparingInt(PlagiarismCaseScoreDTO::pointDeduction);

    /**
     * Chooses which of two cases of the same student and exercise counts for the score. Such duplicates should not exist, but if they do, the more severe case counts,
     * so that the choice does not depend on the order in which the database returns the cases.
     *
     * @param first  one case of the student and exercise
     * @param second another case of the same student and exercise
     * @return the more severe of the two cases
     */
    public static PlagiarismCaseScoreDTO moreSevere(PlagiarismCaseScoreDTO first, PlagiarismCaseScoreDTO second) {
        return BY_SEVERITY.compare(first, second) >= 0 ? first : second;
    }
}
