package de.tum.cit.aet.artemis.programming.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;

import org.hibernate.Hibernate;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.annotation.JsonSerialize;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackSeverity;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.core.util.KeepEmptyStringSerializer;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionDTO;
import de.tum.cit.aet.artemis.exercise.service.ParticipationMapper;
import de.tum.cit.aet.artemis.exercise.service.SubmissionMapper;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;

/**
 * Client response containing {@link Result} information, including feedback severity.
 * Kept separate from {@link ResultDTO}, whose serialized shape is shared with queued build jobs.
 * This does not include large reference attributes in order to send minimal data to the client.
 */
// TODO: the result should include an actual string calculated and rounded on server side (based on exercise and course settings), this should not be done on the client side
// this would also simplify the logic in result.component.ts and and result.service.ts and make the experience more consistent among different clients (webapp, ios, android)
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ResultResponseDTO(Long id, ZonedDateTime completionDate, Boolean successful, Double score, Boolean rated, SubmissionDTO submission, ParticipationDTO participation,
        List<FeedbackDTO> feedbacks, AssessmentType assessmentType, Integer correctionRound, Boolean hasComplaint, Boolean exampleResult, Integer testCaseCount,
        Integer passedTestCaseCount, Integer codeIssueCount) implements Serializable {

    // An empty description distinguishes a title from a legacy comment in live results.
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record FeedbackDTO(Long id, String text, @JsonSerialize(using = KeepEmptyStringSerializer.class) String detailText, boolean hasLongFeedbackText, String reference,
            Double credits, Boolean positive, FeedbackType type, Visibility visibility, TestCaseDTO testCase, FeedbackSeverity severity,
            GradingInstructionFeedbackDTO gradingInstruction) implements Serializable {

        /**
         * Maps feedback for the result view, including the student comment of a linked grading instruction.
         *
         * @param feedback the feedback to display
         * @return the feedback without the private grading instructions
         */
        public static FeedbackDTO of(Feedback feedback) {
            var instruction = feedback.getGradingInstruction();
            var gradingInstruction = instruction == null ? null : new GradingInstructionFeedbackDTO(instruction.getId(), instruction.getFeedback(), instruction.getUsageCount());
            return new FeedbackDTO(feedback.getId(), feedback.getText(), feedback.getDetailText(), feedback.getHasLongFeedbackText(), feedback.getReference(),
                    feedback.getCredits(), feedback.isPositive(), feedback.getType(), feedback.getVisibility(), TestCaseDTO.of(feedback.getTestCase()), feedback.getSeverity(),
                    gradingInstruction);
        }
    }

    /** Students see the comment. The editor uses the instruction id and usage limit to mark repeated feedback. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record GradingInstructionFeedbackDTO(Long id, String feedback, int usageCount) implements Serializable {
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TestCaseDTO(String testName, Long id) implements Serializable {

        public static TestCaseDTO of(ProgrammingExerciseTestCase testCase) {
            if (testCase == null) {
                return null;
            }
            return new TestCaseDTO(testCase.getTestName(), testCase.getId());
        }
    }

    public static ResultResponseDTO of(Result result) {
        return of(result, result.getFeedbacks());
    }

    /**
     * Converts a Result into a ResultResponseDTO
     *
     * @param result           to convert
     * @param filteredFeedback feedback that should get send to the client, will get converted into {@link FeedbackDTO} objects.
     * @return the converted DTO
     */
    public static ResultResponseDTO of(Result result, Collection<Feedback> filteredFeedback) {
        SubmissionDTO submissionDTO = null;
        // Hibernate.isInitialized(null) is true, so the null check has to stand next to it.
        if (result.getSubmission() != null && Hibernate.isInitialized(result.getSubmission())) {
            submissionDTO = SubmissionMapper.of(result.getSubmission(), false, null, null);
        }
        return fromResult(result, submissionDTO, ParticipationMapper.of(result.getSubmission().getParticipation()), filteredFeedback);
    }

    /**
     * Converts a Result that is serialized <em>nested under its own submission</em> into a ResultResponseDTO.
     * <p>
     * Both {@code submission} and {@code participation} are left {@code null}: the entity wire suppresses them via
     * {@code @JsonIgnoreProperties({"submission", "participation"})} on {@code Submission.results}, and re-emitting
     * them would repeat the whole submission/participation/exercise/course subtree once per result. Unlike
     * {@link #of(Result, Collection)} this never dereferences {@code result.getSubmission()}, so a result with a
     * {@code null} submission maps without a {@link NullPointerException}.
     * <p>
     * The feedback collection is only mapped when it is already initialized, so this never triggers a lazy load.
     *
     * @param result the result to convert
     * @return the converted DTO
     */
    public static ResultResponseDTO ofNested(Result result) {
        var feedbacks = result.getFeedbacks();
        return ofNested(result, feedbacks != null && Hibernate.isInitialized(feedbacks) ? feedbacks : null);
    }

    /**
     * Converts a Result that is serialized <em>nested under its own submission</em> into a ResultResponseDTO, with an
     * explicit feedback list. Callers that filter feedback (sensitive-information filtering) use this overload so
     * they never have to mutate the managed result to shape the JSON; callers that just want whatever is loaded use
     * {@link #ofNested(Result)}.
     *
     * @param result           the result to convert
     * @param filteredFeedback the feedback that should be sent to the client; {@code null} maps to no feedback list
     * @return the converted DTO
     */
    public static ResultResponseDTO ofNested(Result result, Collection<Feedback> filteredFeedback) {
        return fromResult(result, null, null, filteredFeedback);
    }

    private static ResultResponseDTO fromResult(Result result, SubmissionDTO submission, ParticipationDTO participation, Collection<Feedback> feedbacks) {
        List<FeedbackDTO> feedbackDTOs = feedbacks == null ? null : feedbacks.stream().map(FeedbackDTO::of).toList();
        return new ResultResponseDTO(result.getId(), result.getCompletionDate(), result.isSuccessful(), result.getScore(), result.isRated(), submission, participation,
                feedbackDTOs, result.getAssessmentType(), result.getCorrectionRound(), result.hasComplaint(), result.isExampleResult(), result.getTestCaseCount(),
                result.getPassedTestCaseCount(), result.getCodeIssueCount());
    }
}
