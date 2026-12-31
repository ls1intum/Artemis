package de.tum.cit.aet.artemis.programming.util;

import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.AssessmentNoteDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisCategory;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingAssessmentResultDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingAssessmentResultDTO.ProgrammingAssessmentFeedbackDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseTimelineUpdateDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingManualResultRequestDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingManualResultRequestDTO.GradingInstructionRefDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingManualResultRequestDTO.ProgrammingManualFeedbackDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingManualResultRequestDTO.TestCaseRefDTO;
import de.tum.cit.aet.artemis.programming.dto.StaticCodeAnalysisCategoryUpdateDTO;

/** Builds the request bodies that the client sends for programming exercises. */
public final class ProgrammingRequests {

    private ProgrammingRequests() {
    }

    public static ProgrammingManualResultRequestDTO manualResult(Result result) {
        return new ProgrammingManualResultRequestDTO(result.getId(), result.getScore(), result.isSuccessful(), result.isRated(), manualFeedbacks(result.getFeedbacks()),
                AssessmentNoteDTO.of(result.getAssessmentNote()));
    }

    /** Sends the automatic feedback of the result as the feedback of a test case, like the editor does with the automatic feedback that it loaded. */
    public static ProgrammingManualResultRequestDTO manualResult(Result result, Long testCaseId) {
        var feedbacks = result.getFeedbacks().stream().map(feedback -> manualFeedback(feedback, feedback.getType() == FeedbackType.AUTOMATIC ? testCaseId : null)).toList();
        return new ProgrammingManualResultRequestDTO(result.getId(), result.getScore(), result.isSuccessful(), result.isRated(), feedbacks,
                AssessmentNoteDTO.of(result.getAssessmentNote()));
    }

    /** Sends a loaded assessment back unchanged, like the editor does. */
    public static ProgrammingManualResultRequestDTO manualResult(ProgrammingAssessmentResultDTO result) {
        var feedbacks = Stream.ofNullable(result.feedbacks()).flatMap(List::stream).map(ProgrammingRequests::manualFeedback).toList();
        return new ProgrammingManualResultRequestDTO(result.id(), result.score(), result.successful(), result.rated(), feedbacks, result.assessmentNote());
    }

    public static List<ProgrammingManualFeedbackDTO> manualFeedbacks(Collection<Feedback> feedbacks) {
        return feedbacks.stream().map(feedback -> manualFeedback(feedback, null)).toList();
    }

    public static ProgrammingManualFeedbackDTO manualFeedback(Feedback feedback, @Nullable Long testCaseId) {
        var instruction = feedback.getGradingInstruction() == null ? null : new GradingInstructionRefDTO(feedback.getGradingInstruction().getId());
        var testCase = testCaseId == null ? null : new TestCaseRefDTO(testCaseId);
        return new ProgrammingManualFeedbackDTO(feedback.getId(), feedback.getText(), feedback.getDetailText(), feedback.getHasLongFeedbackText(), feedback.getReference(),
                feedback.getCredits(), feedback.isPositive(), feedback.getType(), feedback.getVisibility(), instruction, testCase, feedback.getSeverity(),
                feedback.getFeatureBonusPoints());
    }

    private static ProgrammingManualFeedbackDTO manualFeedback(ProgrammingAssessmentFeedbackDTO feedback) {
        var instruction = feedback.gradingInstruction() == null ? null : new GradingInstructionRefDTO(feedback.gradingInstruction().id());
        var testCase = feedback.testCase() == null ? null : new TestCaseRefDTO(feedback.testCase().id());
        return new ProgrammingManualFeedbackDTO(feedback.id(), feedback.text(), feedback.detailText(), feedback.hasLongFeedbackText(), feedback.reference(), feedback.credits(),
                feedback.positive(), feedback.type(), feedback.visibility(), instruction, testCase, feedback.severity(), feedback.featureBonusPoints());
    }

    public static List<StaticCodeAnalysisCategoryUpdateDTO> staticCodeAnalysisCategories(ProgrammingExercise exercise) {
        return exercise.getStaticCodeAnalysisCategories().stream().map(ProgrammingRequests::staticCodeAnalysisCategory).toList();
    }

    private static StaticCodeAnalysisCategoryUpdateDTO staticCodeAnalysisCategory(StaticCodeAnalysisCategory category) {
        var exercise = category.getExercise() == null ? null : new StaticCodeAnalysisCategoryUpdateDTO.ExerciseRefDTO(category.getExercise().getId());
        return new StaticCodeAnalysisCategoryUpdateDTO(category.getId(), category.getName(), category.getPenalty(), category.getMaxPenalty(), category.getState(), exercise);
    }

    public static ProgrammingExerciseTimelineUpdateDTO timeline(ProgrammingExercise exercise) {
        return new ProgrammingExerciseTimelineUpdateDTO(exercise.getId(), exercise.getReleaseDate(), exercise.getStartDate(), exercise.getDueDate(), exercise.getAssessmentType(),
                exercise.getAssessmentDueDate(), exercise.getExampleSolutionPublicationDate(), exercise.getBuildAndTestStudentSubmissionsAfterDueDate(),
                exercise.getAllowComplaintsForAutomaticAssessments(), exercise.getShowTestNamesToStudents(), exercise.isReleaseTestsWithExampleSolution());
    }
}
