package de.tum.cit.aet.artemis.assessment.dto;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackDetailText;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackSeverity;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.LongFeedbackText;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.ScaFeedback;
import de.tum.cit.aet.artemis.assessment.domain.TestCaseFeedback;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;

/**
 * One feedback item of a result as it is shown to somebody, no matter how it is stored: a row of the feedback table, or the automatic feedback of a programming result, which
 * is stored as {@link TestCaseFeedback} and {@link ScaFeedback}.
 * <p>
 * This is a value, not an entity. Filtering creates new lists and items and never changes the stored feedback or its test cases. The responses are built from these items and
 * keep their own records, because each of them sends a different part.
 *
 * @param id                  the id of the stored feedback, or a negative id that names the row of a {@link TestCaseFeedback} or {@link ScaFeedback}
 * @param text                the title
 * @param detailText          the text, or the preview of a long text
 * @param hasLongFeedbackText whether {@code detailText} is only a preview
 * @param longText            the full text of a long feedback, if it is loaded; it is never part of a response that contains the preview
 * @param reference           the assessed element
 * @param credits             the points
 * @param positive            whether the feedback is positive, {@code null} if a test was not executed
 * @param type                how the feedback was created
 * @param visibility          when students may see it
 * @param severity            the severity of an AI feedback issue
 * @param gradingInstruction  the grading instruction that was applied, if it is loaded
 * @param testCase            the test case of automatic test feedback
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FeedbackItemDTO(@Nullable Long id, @Nullable String text, @Nullable String detailText, boolean hasLongFeedbackText, @Nullable String longText,
        @Nullable String reference, @Nullable Double credits, @Nullable Boolean positive, @Nullable FeedbackType type, @Nullable Visibility visibility,
        @Nullable FeedbackSeverity severity, @Nullable GradingInstructionDTO gradingInstruction, FeedbackDTO.@Nullable TestCaseDTO testCase) {

    /**
     * Maps a row of the feedback table. Nothing is loaded for it.
     *
     * @param feedback the stored feedback
     * @return the item
     */
    public static FeedbackItemDTO of(Feedback feedback) {
        String longText = Hibernate.isInitialized(feedback.getLongFeedbackText()) ? feedback.getLongFeedback().map(LongFeedbackText::getText).orElse(null) : null;
        var instruction = feedback.getGradingInstruction();
        return new FeedbackItemDTO(feedback.getId(), feedback.getText(), feedback.getDetailText(), feedback.getHasLongFeedbackText(), longText, feedback.getReference(),
                feedback.getCredits(), feedback.isPositive(), feedback.getType(), feedback.getVisibility(), feedback.getSeverity(),
                instruction != null && Hibernate.isInitialized(instruction) ? GradingInstructionDTO.of(instruction) : null, null);
    }

    /**
     * Maps the rows that a result has in the feedback table. They do not contain the automatic feedback of a programming result.
     *
     * @param result the result
     * @return the items, empty if the feedback of the result was not loaded
     */
    public static List<FeedbackItemDTO> ofStored(Result result) {
        if (!Hibernate.isInitialized(result.getFeedbacks())) {
            return List.of();
        }
        return result.getFeedbacks().stream().filter(Objects::nonNull).map(FeedbackItemDTO::of).toList();
    }

    /**
     * Maps the automatic feedback of a test case.
     *
     * @param id       the negative id that names the row
     * @param feedback the feedback, with its test case and message loaded
     * @param credits  the points, which follow from the settings of all test cases of the exercise
     * @return the item
     */
    public static FeedbackItemDTO ofTestCase(long id, TestCaseFeedback feedback, double credits) {
        var detailText = FeedbackDetailText.of(feedback.getMessageText());
        return new FeedbackItemDTO(id, null, detailText.detailText(), detailText.isLong(), detailText.longText(), null, credits, feedback.isPositive(), FeedbackType.AUTOMATIC,
                feedback.getVisibility(), null, null, FeedbackDTO.TestCaseDTO.of(feedback.getTestCase()));
    }

    /**
     * Maps an issue of the static code analysis.
     *
     * @param id       the negative id that names the row
     * @param feedback the feedback
     * @param issue    the issue in the form the client reads, short enough for a detail text
     * @return the item
     */
    public static FeedbackItemDTO ofCodeIssue(long id, ScaFeedback feedback, @Nullable String issue) {
        String text = Feedback.STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER + Objects.requireNonNullElse(feedback.getCategory(), "");
        String reference = feedback.getTool() == null ? null : feedback.getTool().name();
        return new FeedbackItemDTO(id, text, issue, false, null, reference, feedback.getCredits(), false, FeedbackType.AUTOMATIC, null, null, null, null);
    }

    /**
     * Keeps what a student may see: no invisible feedback, no feedback that is held back until after the due date, and no names of test cases if the exercise hides them.
     *
     * @param items            the items of one result
     * @param hideAfterDueDate whether feedback for after the due date is still held back
     * @param exercise         the exercise of the result
     * @return a new list with the remaining items
     */
    public static List<FeedbackItemDTO> filterForStudents(Collection<FeedbackItemDTO> items, boolean hideAfterDueDate, Exercise exercise) {
        return filterForStudents(items, hideAfterDueDate,
                exercise instanceof ProgrammingExercise programmingExercise && !Boolean.TRUE.equals(programmingExercise.getShowTestNamesToStudents()));
    }

    /**
     * Form of {@link #filterForStudents(Collection, boolean, Exercise)} for callers that do not hold the exercise.
     *
     * @param items            the items of one result
     * @param hideAfterDueDate whether feedback for after the due date is still held back
     * @param hideTestNames    whether the exercise hides the names of its test cases
     * @return a new list with the remaining items
     */
    public static List<FeedbackItemDTO> filterForStudents(Collection<FeedbackItemDTO> items, boolean hideAfterDueDate, boolean hideTestNames) {
        return items.stream().filter(item -> item.visibility() != Visibility.NEVER).filter(item -> !hideAfterDueDate || item.visibility() != Visibility.AFTER_DUE_DATE)
                .map(item -> hideTestNames ? item.withoutTestName() : item).toList();
    }

    /**
     * Whether the item reports the outcome of a test.
     *
     * @return true for automatic feedback that comes neither from the static code analysis nor from a submission policy
     */
    public boolean isTestFeedback() {
        return type == FeedbackType.AUTOMATIC && !isStaticCodeAnalysisFeedback() && !isSubmissionPolicyFeedback();
    }

    public boolean isStaticCodeAnalysisFeedback() {
        return type == FeedbackType.AUTOMATIC && text != null && text.startsWith(Feedback.STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER);
    }

    public boolean isSubmissionPolicyFeedback() {
        return type == FeedbackType.AUTOMATIC && text != null && text.startsWith(Feedback.SUBMISSION_POLICY_FEEDBACK_IDENTIFIER);
    }

    /**
     * @return the full text, even if the detail text is only a preview of it
     */
    public @Nullable String fullText() {
        if (!hasLongFeedbackText) {
            return detailText;
        }
        if (longText == null) {
            throw new IllegalStateException("The long text of feedback " + id + " is not loaded");
        }
        return longText;
    }

    /**
     * The item without the parts of its grading instruction that are only meant for assessors.
     *
     * @return this item, or a copy with a reduced grading instruction
     */
    public FeedbackItemDTO withoutGradingInstructionDetails() {
        if (gradingInstruction == null) {
            return this;
        }
        var visibleInstruction = new GradingInstructionDTO(gradingInstruction.id(), gradingInstruction.credits(), null, null, gradingInstruction.feedback(),
                gradingInstruction.usageCount());
        return new FeedbackItemDTO(id, text, detailText, hasLongFeedbackText, longText, reference, credits, positive, type, visibility, severity, visibleInstruction, testCase);
    }

    private FeedbackItemDTO withoutTestName() {
        if (testCase == null) {
            return this;
        }
        var unnamed = new FeedbackDTO.TestCaseDTO(testCase.id(), null, testCase.weight(), testCase.active(), testCase.visibility(), testCase.bonusMultiplier(),
                testCase.bonusPoints(), testCase.type());
        return new FeedbackItemDTO(id, text, detailText, hasLongFeedbackText, longText, reference, credits, positive, type, visibility, severity, gradingInstruction, unnamed);
    }
}
