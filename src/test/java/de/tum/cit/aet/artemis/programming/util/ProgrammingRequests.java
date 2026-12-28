package de.tum.cit.aet.artemis.programming.util;

import java.util.Collection;
import java.util.List;

import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.AssessmentNoteDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisCategory;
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

    public static List<ProgrammingManualFeedbackDTO> manualFeedbacks(Collection<Feedback> feedbacks) {
        return feedbacks.stream().map(ProgrammingRequests::manualFeedback).toList();
    }

    private static ProgrammingManualFeedbackDTO manualFeedback(Feedback feedback) {
        var instruction = feedback.getGradingInstruction() == null ? null : new GradingInstructionRefDTO(feedback.getGradingInstruction().getId());
        var testCase = feedback.getTestCase() == null ? null : new TestCaseRefDTO(feedback.getTestCase().getId());
        return new ProgrammingManualFeedbackDTO(feedback.getId(), feedback.getText(), feedback.getDetailText(), feedback.getHasLongFeedbackText(), feedback.getReference(),
                feedback.getCredits(), feedback.isPositive(), feedback.getType(), feedback.getVisibility(), instruction, testCase, feedback.getSeverity());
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
