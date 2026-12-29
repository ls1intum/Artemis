package de.tum.cit.aet.artemis.exercise.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseVariantGroup;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseWithExampleSolution;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.DashboardExerciseRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.DashboardParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationOverviewRowDTO;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/** Adapts the narrow dashboard rows to the existing exercise visibility and scoring rules. */
public final class DashboardExerciseMapper {

    private DashboardExerciseMapper() {
    }

    /**
     * Build an unmanaged input for the existing dashboard visibility, solution publication and grading rules. Never persisted.
     *
     * @param row the dashboard columns of one exercise
     * @return an exercise of the matching type that carries only those columns
     */
    public static Exercise toDashboardExercise(DashboardExerciseRowDTO row) {
        var details = row.details();
        Exercise exercise = switch (details.type()) {
            case TEXT -> new TextExercise();
            case FILE_UPLOAD -> new FileUploadExercise();
            case MODELING -> new ModelingExercise();
            case QUIZ -> new QuizExercise();
            case PROGRAMMING -> new ProgrammingExercise();
        };
        exercise.setId(details.id());
        exercise.setTitle(details.title());
        exercise.setMaxPoints(details.maxPoints());
        exercise.setBonusPoints(details.bonusPoints());
        exercise.setReleaseDate(details.releaseDate());
        exercise.setStartDate(details.startDate());
        exercise.setDueDate(details.dueDate());
        exercise.setAssessmentDueDate(details.assessmentDueDate());
        exercise.setAssessmentType(details.assessmentType());
        exercise.setDifficulty(details.difficulty());
        exercise.setMode(details.mode());
        exercise.setIncludedInOverallScore(details.includedInOverallScore());
        exercise.setPresentationScoreEnabled(details.presentationScoreEnabled());
        exercise.setExampleSolutionPublicationDate(row.solutionDate());
        exercise.setGradingInstructions(row.gradingInstructions());
        // Every group has a title, so it is missing only for an exercise without a group.
        var groupTitle = details.variantGroupTitle();
        if (groupTitle != null) {
            var group = new ExerciseVariantGroup();
            group.setId(details.variantGroupId());
            group.setTitle(groupTitle);
            group.setMaxPoints(details.variantGroupMaxPoints());
            group.setReleaseDate(details.variantGroupReleaseDate());
            group.setStartDate(details.variantGroupStartDate());
            group.setDueDate(details.variantGroupDueDate());
            group.setAssessmentDueDate(details.variantGroupAssessmentDueDate());
            group.setExampleSolutionPublicationDate(details.variantGroupExampleSolutionPublicationDate());
            exercise.setExerciseVariantGroup(group);
        }
        if (exercise instanceof ExerciseWithExampleSolution textual) {
            textual.setExampleSolution(row.exampleSolution());
        }
        if (exercise instanceof ModelingExercise modeling) {
            modeling.setExampleSolutionModel(row.solutionModel());
            modeling.setExampleSolutionExplanation(row.solutionExplanation());
        }
        if (exercise instanceof ProgrammingExercise programming) {
            programming.setAllowOnlineEditor(details.allowOnlineEditor());
            programming.setAllowOfflineIde(details.allowOfflineIde());
            programming.setStaticCodeAnalysisEnabled(details.staticCodeAnalysisEnabled());
            programming.setBuildAndTestStudentSubmissionsAfterDueDate(details.buildAndTestStudentSubmissionsAfterDueDate());
            programming.setAllowOnlineIde(Boolean.TRUE.equals(row.allowOnlineIde()));
            programming.setProgrammingLanguage(row.programmingLanguage());
            programming.setShowTestNamesToStudents(Boolean.TRUE.equals(row.showTestNames()));
            programming.setMaxStaticCodeAnalysisPenalty(row.maxPenalty());
        }
        return exercise;
    }

    /**
     * Assemble only the unmanaged inputs of the existing assessment visibility and grading rules.
     * Tied submission dates and pending assessments can yield several rows for one participation.
     *
     * @param rows      the participation rows of the dashboard, each with at most one submission and result
     * @param exercises the exercises from {@link #toDashboardExercise} by their id
     * @return the participations with their submissions and results by the id of their exercise
     */
    public static Map<Long, Set<StudentParticipation>> groupByExercise(List<DashboardParticipationRowDTO> rows, Map<Long, Exercise> exercises) {
        Map<Long, Set<StudentParticipation>> byExercise = new HashMap<>();
        Map<Long, StudentParticipation> participations = new HashMap<>();
        Map<Long, Submission> submissions = new HashMap<>();
        for (var entry : rows) {
            var row = entry.row();
            var exercise = exercises.get(row.exerciseId());
            var participation = participations.computeIfAbsent(row.participationId(), id -> {
                var value = participation(row, exercise);
                byExercise.computeIfAbsent(row.exerciseId(), key -> new HashSet<>()).add(value);
                return value;
            });
            if (row.submissionId() != null) {
                var submission = submissions.computeIfAbsent(row.submissionId(), id -> {
                    var value = submission(entry, exercise);
                    participation.addSubmission(value);
                    return value;
                });
                if (row.resultId() != null) {
                    submission.addResult(result(row));
                }
            }
        }
        return byExercise;
    }

    private static StudentParticipation participation(ParticipationOverviewRowDTO row, Exercise exercise) {
        StudentParticipation participation;
        if ("programming".equals(row.participationType())) {
            var programming = new ProgrammingExerciseStudentParticipation();
            programming.setRepositoryUri(row.repositoryUri());
            participation = programming;
        }
        else {
            participation = new StudentParticipation();
        }
        participation.setId(row.participationId());
        participation.setExercise(exercise);
        participation.setInitializationState(row.initializationState());
        participation.setInitializationDate(row.initializationDate());
        participation.setTestRun(Boolean.TRUE.equals(row.testRun()));
        participation.setIndividualDueDate(row.individualDueDate());
        participation.setPresentationScore(row.presentationScore());
        return participation;
    }

    private static Submission submission(DashboardParticipationRowDTO entry, Exercise exercise) {
        var row = entry.row();
        Submission submission = switch (exercise.getExerciseType()) {
            case TEXT -> new TextSubmission();
            case MODELING -> new ModelingSubmission();
            case FILE_UPLOAD -> new FileUploadSubmission();
            case QUIZ -> new QuizSubmission();
            case PROGRAMMING -> {
                var programming = new ProgrammingSubmission();
                programming.setBuildFailed(Boolean.TRUE.equals(row.submissionBuildFailed()));
                programming.setCommitHash(entry.commitHash());
                yield programming;
            }
        };
        submission.setId(row.submissionId());
        submission.setSubmissionDate(row.submissionDate());
        submission.setSubmitted(Boolean.TRUE.equals(row.submitted()));
        submission.setType(row.submissionType());
        return submission;
    }

    private static Result result(ParticipationOverviewRowDTO row) {
        var result = new Result().score(row.resultScore());
        result.setId(row.resultId());
        result.setCompletionDate(row.resultCompletionDate());
        result.setRated(Boolean.TRUE.equals(row.resultRated()));
        result.setSuccessful(row.resultSuccessful());
        result.setAssessmentType(row.resultAssessmentType());
        if (row.resultCodeIssueCount() != null) {
            result.setCodeIssueCount(row.resultCodeIssueCount());
        }
        if (row.resultTestCaseCount() != null) {
            result.setTestCaseCount(row.resultTestCaseCount());
        }
        if (row.resultPassedTestCaseCount() != null) {
            result.setPassedTestCaseCount(row.resultPassedTestCaseCount());
        }
        return result;
    }
}
