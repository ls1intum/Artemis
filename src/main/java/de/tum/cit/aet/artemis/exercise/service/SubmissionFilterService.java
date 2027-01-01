package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.dto.GradingResultRowDTO;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * A service that filters the submissions of a participation mainly for the course dashboard. Different logic is
 * required for the different types of exercises.
 */
@Lazy
@Service
@Profile(PROFILE_CORE)
public class SubmissionFilterService {

    /**
     * Filters a set of submissions from a participation and determines the latest submission with a valid result, based
     * on the type of the exercise.
     * <p>
     * This method can be used for example to get data for the course dashboard, in which case the
     * assessment due date matters, but also to get the latest results for each participation with points for each
     * grading criterion, where the assessment due date can be ignored, because the corresponding endpoint is only
     * visible for instructors.
     *
     * @param submissions             the submissions to filter
     * @param ignoreAssessmentDueDate if the assessment due date should be ignored
     * @return an optional containing the latest submission with a valid result if it exists, otherwise an empty optional
     */
    public Optional<Submission> getLatestSubmissionWithResult(Set<Submission> submissions, boolean ignoreAssessmentDueDate) {
        if (submissions == null || submissions.isEmpty()) {
            return Optional.empty();
        }
        return submissions.stream().filter(submission -> isSubmissionRelevantForCourseDashboard(submission, ignoreAssessmentDueDate)).max(Comparator.naturalOrder());
    }

    /**
     * Finds the official result of the latest eligible submission for the grade export.
     *
     * @param results  the results of all submissions of one participation
     * @param exercise the exercise of the participation
     * @return the selected result
     */
    public Optional<GradingResultRowDTO> getLatestResultForExport(Collection<GradingResultRowDTO> results, Exercise exercise) {
        if (exercise instanceof QuizExercise quizExercise && quizExercise.shouldFilterForStudents() && !quizExercise.isExamExercise()) {
            // results are never relevant before quiz has ended
            return Optional.empty();
        }
        return results.stream().collect(Collectors.groupingBy(GradingResultRowDTO::submissionId)).values().stream()
                .flatMap(resultsOfSubmission -> selectResultForExport(resultsOfSubmission, exercise.getExerciseType()).stream())
                .max((left, right) -> Submission.compareSubmissionDates(left.submissionDate(), left.submissionId(), right.submissionDate(), right.submissionId()));
    }

    private static Optional<GradingResultRowDTO> selectResultForExport(List<GradingResultRowDTO> results, ExerciseType exerciseType) {
        boolean programming = exerciseType == ExerciseType.PROGRAMMING;
        Comparator<GradingResultRowDTO> byId = Comparator.comparing(GradingResultRowDTO::resultId);
        Optional<GradingResultRowDTO> latestResult = results.stream().filter(result -> result.isGradeRelevant(programming)).max(byId);
        if (programming && latestResult.filter(result -> result.isManual() && result.completionDate() == null).isPresent()) {
            // the tutor is still assessing the submission, so the latest automatic result counts, see selectProgrammingResult
            return results.stream().filter(result -> result.assessmentType() == AssessmentType.AUTOMATIC && result.completionDate() != null)
                    .filter(result -> Boolean.TRUE.equals(result.rated())).max(byId);
        }
        return latestResult.filter(result -> Boolean.TRUE.equals(result.rated())).filter(result -> exerciseType != ExerciseType.QUIZ || result.completionDate() != null);
    }

    /**
     * Determines if a submission is relevant for the course dashboard, and is safe to display there.
     *
     * @param submission the submission that is being checked.
     * @return true if the submission can be displayed, false otherwise.
     */
    private boolean isSubmissionRelevantForCourseDashboard(Submission submission, boolean ignoreAssessmentDueDate) {
        return switch (submission) {
            case ProgrammingSubmission programmingSubmission -> isProgrammingSubmissionRelevantForCourseDashboard(programmingSubmission, ignoreAssessmentDueDate);
            case ModelingSubmission modelingSubmission -> isModelingSubmissionRelevantForCourseDashboard(modelingSubmission, ignoreAssessmentDueDate);
            case TextSubmission textSubmission -> isTextSubmissionRelevantForCourseDashboard(textSubmission, ignoreAssessmentDueDate);
            case FileUploadSubmission fileUploadSubmission -> isFileUploadSubmissionRelevantForCourseDashboard(fileUploadSubmission, ignoreAssessmentDueDate);
            case QuizSubmission quizSubmission -> isQuizSubmissionRelevantForCourseDashboard(quizSubmission);
            default -> throw new IllegalArgumentException("Unsupported submission type: " + submission.getClass());
        };
    }

    private boolean isProgrammingSubmissionRelevantForCourseDashboard(ProgrammingSubmission programmingSubmission, boolean ignoreAssessmentDueDate) {
        Result latestResult = programmingSubmission.getLatestGradingResult();
        Participation participation = programmingSubmission.getParticipation();

        // if the result is missing from this submission, we still consider it valid for the dashboard if it was created
        // during the allowed timeframe of the exercise (or participation, if the participant has a different due date)
        if (latestResult == null) {
            Optional<ZonedDateTime> optionalDueDate = ExerciseDateService.getDueDate(participation);
            return optionalDueDate.map(dueDate -> programmingSubmission.getSubmissionDate() != null && programmingSubmission.getSubmissionDate().isBefore(dueDate)).orElse(true);
        }
        Result selectedResult = selectProgrammingResult(programmingSubmission, latestResult, ignoreAssessmentDueDate);
        if (selectedResult != null && selectedResult != latestResult) {
            programmingSubmission.setResults(Set.of(selectedResult));
        }
        return selectedResult != null;
    }

    private Result selectProgrammingResult(ProgrammingSubmission submission, Result latestResult, boolean ignoreAssessmentDueDate) {
        Exercise exercise = submission.getParticipation().getExercise();
        // the latest official automatic result can always be chosen if it is rated, a result that is not rated is not considered
        if (!latestResult.isManual()) {
            return latestResult.isRated() ? latestResult : null;
        }
        // a manual result may only be shared if it is rated, its assessment is complete and the assessment due date has passed
        boolean isAssessmentPeriodOverOrIgnored = ignoreAssessmentDueDate || ExerciseDateService.isAfterAssessmentDueDate(exercise);
        if (isAssessmentPeriodOverOrIgnored && latestResult.isAssessmentComplete()) {
            return latestResult.isRated() ? latestResult : null;
        }
        /*
         * The last submission of manually graded programming exercises can contain automatic and manual results:
         * The first result is automatic, because that is the code that the student submitted and is evaluated by the automatic tests.
         * There can also be multiple automatic results, e.g. when the instructor triggers the tests manually.
         * Sometimes we cannot show the last submission because the assessment due date has not yet passed or the tutor is still assessing it
         * (this already creates an empty manual result which is neither rated nor complete), but we should still show the student the latest
         * automatically determined score.
         */
        Result automaticResult = submission.getAutomaticResults().stream().filter(Result::isRated).filter(result -> !result.isAthenaBased())
                .filter(result -> !result.isBuildInProgress()).max(Comparator.comparing(Result::getId)).orElse(null);
        if (automaticResult != null) {
            automaticResult.setSubmission(submission);
        }
        return automaticResult;
    }

    private boolean isNonProgrammingSubmissionRelevantForCourseDashboard(Submission submission, boolean ignoreAssessmentDueDate) {
        Exercise exercise = submission.getParticipation().getExercise();
        Result result = submission.getLatestGradingResult();
        boolean isAssessmentPeriodOverOrIgnored = ignoreAssessmentDueDate || ExerciseDateService.isAfterAssessmentDueDate(exercise);
        return result != null && result.isRated() && isAssessmentPeriodOverOrIgnored;
    }

    private boolean isModelingSubmissionRelevantForCourseDashboard(ModelingSubmission modelingSubmission, boolean ignoreAssessmentDueDate) {
        return isNonProgrammingSubmissionRelevantForCourseDashboard(modelingSubmission, ignoreAssessmentDueDate);
    }

    private boolean isTextSubmissionRelevantForCourseDashboard(TextSubmission textSubmission, boolean ignoreAssessmentDueDate) {
        return isNonProgrammingSubmissionRelevantForCourseDashboard(textSubmission, ignoreAssessmentDueDate);
    }

    private boolean isFileUploadSubmissionRelevantForCourseDashboard(FileUploadSubmission fileUploadSubmission, boolean ignoreAssessmentDueDate) {
        return isNonProgrammingSubmissionRelevantForCourseDashboard(fileUploadSubmission, ignoreAssessmentDueDate);
    }

    private boolean isQuizSubmissionRelevantForCourseDashboard(QuizSubmission quizSubmission) {
        Participation participation = quizSubmission.getParticipation();
        QuizExercise exercise = (QuizExercise) participation.getExercise();
        // The shouldFilterForStudents() method uses the exercise release/due dates, not the ones of the exam,
        // therefore we can only use them if this exercise is not part of an exam
        // In exams, all results should be seen as relevant as they will only be created once the exam is over
        if (exercise.shouldFilterForStudents() && !exercise.isExamExercise()) {
            // results are never relevant before quiz has ended
            return false;
        }
        else {
            Result result = quizSubmission.getLatestGradingResult();
            return result != null && result.isRated() && result.isAssessmentComplete();
        }
    }
}
