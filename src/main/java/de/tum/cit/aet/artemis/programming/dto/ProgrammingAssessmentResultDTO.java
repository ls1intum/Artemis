package de.tum.cit.aet.artemis.programming.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.annotation.JsonSerialize;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackSeverity;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.assessment.dto.AssessmentNoteDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradingInstructionDTO;
import de.tum.cit.aet.artemis.core.dto.UserNameDTO;
import de.tum.cit.aet.artemis.core.util.KeepEmptyStringSerializer;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResultRowDTO;
import de.tum.cit.aet.artemis.programming.service.ProgrammingResultMapper;

/**
 * A {@link Result} as the manual-assessment surfaces serialize it.
 * <p>
 * This is deliberately NOT {@code assessment.dto.ResultDTO}, which only carries stored feedback. The tutor assessment
 * editor also shows the automatic feedback of the tests and the static code analysis and echoes it straight back into the
 * manual-results write, which recognizes it by its id and {@code testCase} and drops it. It is also not
 * {@code programming.dto.ResultDTO}: the assessment surfaces additionally need the assessor (the editor decides
 * "am I the assessor?" from it), the assessment note and the full nested grading instruction (the client recomputes
 * the score from {@code gradingInstruction.credits} / {@code usageCount}; a flat id silently mis-computes it).
 * <p>
 * Every sub-graph is mapped only when it is already loaded: results are not fetched uniformly across the endpoints
 * that use this record (the unlocked dashboard query deliberately omits feedback and test cases), and open-in-view is
 * disabled, so an unguarded dereference would throw instead of producing today's "absent" wire shape.
 *
 * @param id                  the result id
 * @param completionDate      when the assessment was submitted; {@code null} while the assessment is only saved
 * @param successful          whether the result is successful
 * @param score               the relative score in percent
 * @param rated               whether the result counts towards the student's score
 * @param assessmentType      automatic, semi-automatic or manual
 * @param correctionRound     which correction round this result belongs to; {@code null} for automatic results
 * @param hasComplaint        whether a complaint exists for this result
 * @param testCaseCount       the number of executed test cases
 * @param passedTestCaseCount the number of passed test cases
 * @param codeIssueCount      the number of static code analysis issues
 * @param assessor            the assessor; {@code null} when it is not loaded
 * @param assessmentNote      the internal assessment note; {@code null} when there is none
 * @param feedbacks           the feedback items; {@code null} when they are not loaded
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProgrammingAssessmentResultDTO(Long id, ZonedDateTime completionDate, Boolean successful, Double score, Boolean rated, AssessmentType assessmentType,
        Integer correctionRound, Boolean hasComplaint, Integer testCaseCount, Integer passedTestCaseCount, Integer codeIssueCount, UserNameDTO assessor,
        AssessmentNoteDTO assessmentNote, List<ProgrammingAssessmentFeedbackDTO> feedbacks) implements Serializable {

    /**
     * A feedback item as the manual-assessment surfaces serialize it.
     * <p>
     * The union of what the tutor editor reads AND what it echoes back on save: {@code testCase} tells the server on the
     * way back that an item is automatic feedback, {@code gradingInstruction} is a nested object because the
     * client's score computation reads its credits and usage count, and {@code hasLongFeedbackText} is what tells the
     * server on the way back that an existing long feedback text must be re-attached rather than deleted.
     *
     * @param id                  the feedback id
     * @param text                the short feedback text (test case name for automatic feedback)
     * @param detailText          the detail text, or its preview when a long feedback text exists
     * @param hasLongFeedbackText whether the detail text is stored in a separate long-feedback row
     * @param reference           the reference to the assessed element (file and line for programming exercises)
     * @param credits             the points awarded by this feedback
     * @param positive            whether the feedback is positive
     * @param type                automatic, manual, unreferenced manual or adapted
     * @param visibility          when the feedback becomes visible to the student
     * @param gradingInstruction  the structured grading instruction this feedback was created from
     * @param testCase            the test case that created this feedback; {@code null} for manual feedback
     * @param severity            the impact of an AI feedback issue; {@code null} when unclassified
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ProgrammingAssessmentFeedbackDTO(Long id, String text, @JsonSerialize(using = KeepEmptyStringSerializer.class) String detailText, boolean hasLongFeedbackText,
            String reference, Double credits, Boolean positive, FeedbackType type, Visibility visibility, GradingInstructionDTO gradingInstruction, ResultDTO.TestCaseDTO testCase,
            FeedbackSeverity severity) implements Serializable {

        /**
         * Converts a feedback item.
         *
         * @param item the feedback item to convert
         * @return the converted DTO
         */
        public static ProgrammingAssessmentFeedbackDTO of(FeedbackItemDTO item) {
            return new ProgrammingAssessmentFeedbackDTO(item.id(), item.text(), item.detailText(), item.hasLongFeedbackText(), item.reference(), item.credits(), item.positive(),
                    item.type(), item.visibility(), item.gradingInstruction(), ProgrammingResultMapper.testCase(item.testCase()), item.severity());
        }
    }

    /**
     * Converts a result including every already-loaded sub-graph. The response only carries the stored feedback, not the automatic feedback of the tests and the static code
     * analysis: endpoints that open or save an assessment use {@link #of(Result, List)}.
     *
     * @param result the result to convert (may be {@code null})
     * @return the converted DTO, or {@code null} if the input was {@code null}
     */
    public static ProgrammingAssessmentResultDTO of(Result result) {
        if (result == null) {
            return null;
        }
        return of(result, Hibernate.isInitialized(result.getFeedbacks()) ? FeedbackItemDTO.ofStored(result) : null);
    }

    /**
     * Converts a result including every already-loaded sub-graph, with an explicit feedback list.
     *
     * @param result   the result to convert
     * @param feedback the feedback items of the result, {@code null} when they are not loaded
     * @return the converted DTO
     */
    public static ProgrammingAssessmentResultDTO of(Result result, @Nullable List<FeedbackItemDTO> feedback) {
        // Sort by id so the wire order is stable for the client (and for tests that assert on positions), keeping items without an id last.
        List<ProgrammingAssessmentFeedbackDTO> feedbacks = feedback == null ? null
                : feedback.stream().sorted(Comparator.comparing(FeedbackItemDTO::id, Comparator.nullsLast(Comparator.naturalOrder()))).map(ProgrammingAssessmentFeedbackDTO::of)
                        .toList();
        // Hibernate.isInitialized(null) is true, so the guard needs its own null check.
        var assessorEntity = result.getAssessor();
        UserNameDTO assessor = assessorEntity != null && Hibernate.isInitialized(assessorEntity) ? UserNameDTO.of(assessorEntity) : null;
        // Result#getAssessmentNote already guards the lazy backing list itself.
        AssessmentNoteDTO assessmentNote = AssessmentNoteDTO.of(result.getAssessmentNote());
        return new ProgrammingAssessmentResultDTO(result.getId(), result.getCompletionDate(), result.isSuccessful(), result.getScore(), result.isRated(),
                result.getAssessmentType(), result.getCorrectionRound(), result.hasComplaint(), result.getTestCaseCount(), result.getPassedTestCaseCount(),
                result.getCodeIssueCount(), assessor, assessmentNote, feedbacks);
    }

    /**
     * Maps a selected result without its feedback and assessment note.
     *
     * @param result the selected result
     * @return the result as the assessment dashboard lists it
     */
    public static ProgrammingAssessmentResultDTO of(SubmissionResultRowDTO result) {
        return new ProgrammingAssessmentResultDTO(result.id(), result.completionDate(), result.successful(), result.score(), result.rated(), result.assessmentType(),
                result.correctionRound(), result.hasComplaint(), result.testCaseCount(), result.passedTestCaseCount(), result.codeIssueCount(), result.assessor(), null, null);
    }
}
