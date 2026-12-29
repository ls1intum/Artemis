package de.tum.cit.aet.artemis.exam.dto;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.dto.dashboard.DashboardExerciseDTO;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.DashboardTutorDTO;
import de.tum.cit.aet.artemis.core.dto.DueDateStat;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorParticipationStatus;

/**
 * Response DTO for the exam assessment dashboard, returned by both
 * {@link de.tum.cit.aet.artemis.exam.web.ExamResource#getExamForAssessmentDashboard} (the tutor dashboard) and
 * {@link de.tum.cit.aet.artemis.exam.web.ExamResource#getExamForTestRunAssessmentDashboard} (the instructor test-run
 * dashboard). It is deliberately <em>not</em> the detailed-editor {@link ExamWithExerciseGroupsDTO}: the assessment
 * dashboard carries the per-exercise <em>assessment statistics</em> that
 * {@code AssessmentDashboardService.loadDashboard} computes for each exercise
 * (submission / assessment counts, complaint & feedback counts, ratings, the tutor's participation status), which the
 * editor DTO neither computes nor serializes.
 * <p>
 * The client ({@code assessment-dashboard.component} + {@code tutor-participation-graph} + {@code tutor-leaderboard} +
 * {@code exam-start}/not-released tags) reads, off this response:
 * <ul>
 * <li>exam: {@code title}, {@code endDate}, {@code publishResultsDate}, {@code numberOfCorrectionRoundsInExam},
 * {@code id} (tutor-leaderboard complaint links) and {@code course} — the latter fed through {@code Course.from} then
 * {@code accountService.setAccessRightsForCourse}, which needs the course id, plus {@code complaintsEnabled} /
 * {@code requestMoreFeedbackEnabled} (bound into the dashboard-information sub-component);</li>
 * <li>each exercise: {@code type} (icon), {@code title}, {@code releaseDate} (not-released tag),
 * {@code includedInOverallScore} (hide-optional filter), {@code teamMode} (Teams button),
 * {@code allowComplaintsForAutomaticAssessments} (unfinished filter), {@code secondCorrectionEnabled} (toggle button),
 * {@code averageRating} / {@code numberOfRatings} (rating cell), the submission / assessment {@link DueDateStat}s and the
 * four complaint / feedback counts (tutor-participation graph) and {@code tutorParticipations[0].status} (tutor status
 * column).</li>
 * </ul>
 * <p>
 * The two endpoints share one shape and one factory. The test-run endpoint does not load the statistics (its client
 * screen renders in {@code isTestRun} mode, which hides the tutor-status column, the second-correction toggle and the
 * complaint graph), so they are absent there.
 * <p>
 * The tutor-participation graph's {@code calculateClasses} also compares each exercise's example submissions against
 * the current tutor's {@code trainedExampleSubmissions} to decide whether the TRAINED step renders orange (an
 * unreviewed/unassessed example still pending) or green: it filters both lists by {@code usedForTutorial} and compares
 * lengths. Both collections come from projections of the example IDs and tutorial flags. An empty dashboard
 * keeps these fields absent from the test-run dashboard.
 *
 * @param id                             the id of the exam (tutor-leaderboard complaint links read it)
 * @param title                          the exam title
 * @param endDate                        the exam end date (shown in the dashboard header)
 * @param publishResultsDate             the publish-results date (shown in the dashboard header)
 * @param numberOfCorrectionRoundsInExam the number of correction rounds (gates the second-correction hint / toggle)
 * @param course                         the slim course projection used for access rights + complaint/feedback flags
 * @param exerciseGroups                 the exercise groups with their (interesting) exercises and assessment stats
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamForAssessmentDashboardDTO(long id, @Nullable String title, @Nullable ZonedDateTime endDate, @Nullable ZonedDateTime publishResultsDate,
        @Nullable Integer numberOfCorrectionRoundsInExam, @Nullable CourseForAssessmentDashboardDTO course, @Nullable List<ExerciseGroupForAssessmentDashboardDTO> exerciseGroups) {

    /**
     * Builds the assessment-dashboard response from an exam whose exercise groups and (interesting) exercises are loaded,
     * together with the per-exercise assessment statistics (tutor dashboard) or without them (test-run dashboard).
     *
     * @param exam      the exam (groups + exercises)
     * @param dashboard the statistics and the state of the requesting tutor by exercise, empty for test runs
     * @return the assessment-dashboard DTO
     */
    public static ExamForAssessmentDashboardDTO of(Exam exam, Map<Long, DashboardExerciseDTO> dashboard) {
        var groups = exam.exerciseGroupsIfLoaded();
        List<ExerciseGroupForAssessmentDashboardDTO> groupDTOs = groups != null ? groups.stream().map(group -> ExerciseGroupForAssessmentDashboardDTO.of(group, dashboard)).toList()
                : null;
        return new ExamForAssessmentDashboardDTO(exam.getId(), exam.getTitle(), exam.getEndDate(), exam.getPublishResultsDate(), exam.getNumberOfCorrectionRoundsInExam(),
                CourseForAssessmentDashboardDTO.of(exam.getCourse()), groupDTOs);
    }

    /**
     * Slim course projection for the assessment dashboard: the id, from which the client derives
     * {@code isAtLeast{Tutor,Editor,Instructor}} via {@code accountService.setAccessRightsForCourse} (gating the scores /
     * grading / plagiarism / test-run action buttons and the exam-assessment buttons), plus the two feature flags the
     * dashboard-information sub-component binds.
     *
     * @param id                         the id of the course
     * @param complaintsEnabled          whether complaints are enabled (dashboard-information binding)
     * @param requestMoreFeedbackEnabled whether more-feedback requests are enabled (dashboard-information binding)
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CourseForAssessmentDashboardDTO(long id, boolean complaintsEnabled, boolean requestMoreFeedbackEnabled) {

        @Nullable
        static CourseForAssessmentDashboardDTO of(@Nullable Course course) {
            if (course == null) {
                return null;
            }
            return new CourseForAssessmentDashboardDTO(course.getId(), course.getComplaintsEnabled(), course.getRequestMoreFeedbackEnabled());
        }
    }

    /**
     * An exercise group with its (interesting) exercises. The client iterates the groups to collect their exercises and
     * re-attaches each group to its exercises client-side, so only {@code id} and {@code title} are read off the group.
     *
     * @param id        the id of the exercise group
     * @param title     the title of the exercise group
     * @param exercises the interesting exercises of the group, each with its assessment statistics
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExerciseGroupForAssessmentDashboardDTO(long id, @Nullable String title, @Nullable List<ExerciseForAssessmentDashboardDTO> exercises) {

        static ExerciseGroupForAssessmentDashboardDTO of(ExerciseGroup group, Map<Long, DashboardExerciseDTO> dashboard) {
            var exercises = group.getExercises();
            List<ExerciseForAssessmentDashboardDTO> exerciseDTOs = Hibernate.isInitialized(exercises) && exercises != null
                    ? exercises.stream().map(exercise -> ExerciseForAssessmentDashboardDTO.of(exercise, dashboard.get(exercise.getId()))).toList()
                    : null;
            return new ExerciseGroupForAssessmentDashboardDTO(group.getId(), group.getTitle(), exerciseDTOs);
        }
    }

    /**
     * A single exercise row on the assessment dashboard, carrying the base scalars the table renders plus the
     * assessment statistics of the dashboard service (all {@code null}/absent on the test-run dashboard, which
     * does not compute them). {@code type} is the {@link ExerciseType} discriminator string the icon column reads; no
     * type-specific (programming / quiz / …) fields are needed here — the dashboard renders none.
     *
     * @param id                                     the id of the exercise
     * @param type                                   the exercise type discriminator (icon column)
     * @param title                                  the exercise title
     * @param releaseDate                            the release date (not-released tag)
     * @param includedInOverallScore                 whether the exercise counts towards the overall score (hide-optional)
     * @param teamMode                               whether the exercise is a team exercise (Teams button)
     * @param allowComplaintsForAutomaticAssessments whether complaints are allowed for automatic assessments (unfinished filter)
     * @param secondCorrectionEnabled                whether the second correction round is enabled (toggle button)
     * @param averageRating                          the average tutor-facing rating (rating cell)
     * @param numberOfRatings                        the number of ratings (rating cell)
     * @param numberOfSubmissions                    the submission count split (graph)
     * @param totalNumberOfAssessments               the total assessment count split (graph)
     * @param numberOfAssessmentsOfCorrectionRounds  the per-correction-round assessment counts (graph)
     * @param numberOfComplaints                     the number of complaints (graph)
     * @param numberOfOpenComplaints                 the number of open complaints (graph)
     * @param numberOfMoreFeedbackRequests           the number of more-feedback requests (graph)
     * @param numberOfOpenMoreFeedbackRequests       the number of open more-feedback requests (graph)
     * @param tutorParticipations                    the current tutor's participation (id + status; tutor-status column)
     * @param exampleSubmissions                     the exercise's example submissions (id + usedForTutorial only; tutor-participation graph TRAINED-step color)
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExerciseForAssessmentDashboardDTO(long id, ExerciseType type, @Nullable String title, @Nullable ZonedDateTime releaseDate,
            @Nullable IncludedInOverallScore includedInOverallScore, boolean teamMode, boolean allowComplaintsForAutomaticAssessments, boolean secondCorrectionEnabled,
            @Nullable Double averageRating, @Nullable Long numberOfRatings, @Nullable DueDateStat numberOfSubmissions, @Nullable DueDateStat totalNumberOfAssessments,
            @Nullable List<DueDateStat> numberOfAssessmentsOfCorrectionRounds, @Nullable Long numberOfComplaints, @Nullable Long numberOfOpenComplaints,
            @Nullable Long numberOfMoreFeedbackRequests, @Nullable Long numberOfOpenMoreFeedbackRequests,
            @Nullable List<TutorParticipationForAssessmentDashboardDTO> tutorParticipations, @Nullable List<ExampleSubmissionForAssessmentDashboardDTO> exampleSubmissions) {

        static ExerciseForAssessmentDashboardDTO of(Exercise exercise, @Nullable DashboardExerciseDTO dashboard) {
            if (dashboard == null) {
                return new ExerciseForAssessmentDashboardDTO(exercise.getId(), exercise.getExerciseType(), exercise.getTitle(), exercise.getReleaseDate(),
                        exercise.getIncludedInOverallScore(), exercise.isTeamMode(), exercise.getAllowComplaintsForAutomaticAssessments(), exercise.getSecondCorrectionEnabled(),
                        null, null, null, null, null, null, null, null, null, null, null);
            }
            var statistics = dashboard.statistics();
            var tutorParticipationDTOs = List.of(TutorParticipationForAssessmentDashboardDTO.of(dashboard.tutor()));
            var exampleSubmissionDTOs = ExampleSubmissionForAssessmentDashboardDTO.fromRows(dashboard.tutor().examples());
            return new ExerciseForAssessmentDashboardDTO(exercise.getId(), exercise.getExerciseType(), exercise.getTitle(), exercise.getReleaseDate(),
                    exercise.getIncludedInOverallScore(), exercise.isTeamMode(), exercise.getAllowComplaintsForAutomaticAssessments(), exercise.getSecondCorrectionEnabled(),
                    statistics.averageRating(), statistics.ratings(), statistics.submissions(), statistics.assessments(), statistics.assessmentsByRound(), statistics.complaints(),
                    statistics.openComplaints(), statistics.moreFeedbackRequests(), statistics.openMoreFeedbackRequests(), tutorParticipationDTOs, exampleSubmissionDTOs);
        }
    }

    /**
     * The current tutor's participation for an exercise on the assessment dashboard.
     *
     * @param id                        the id of the tutor participation ({@code null} for the synthetic not-participated placeholder)
     * @param status                    the tutor participation status (defaults to {@code NOT_PARTICIPATED} when the tutor has not started)
     * @param trainedExampleSubmissions the example submissions this tutor has trained on (id + usedForTutorial only; tutor-participation
     *                                      graph TRAINED-step color — a TRAINED tutor with an unreviewed/unassessed example not yet in this
     *                                      list must still render orange, not green)
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TutorParticipationForAssessmentDashboardDTO(@Nullable Long id, @Nullable TutorParticipationStatus status,
            @Nullable List<ExampleSubmissionForAssessmentDashboardDTO> trainedExampleSubmissions) {

        static TutorParticipationForAssessmentDashboardDTO of(DashboardTutorDTO tutor) {
            return new TutorParticipationForAssessmentDashboardDTO(tutor.id(), tutor.status(), ExampleSubmissionForAssessmentDashboardDTO.fromRows(tutor.trainedExamples()));
        }
    }

    /**
     * Minimal example-submission leaf shared by {@link ExerciseForAssessmentDashboardDTO#exampleSubmissions} and
     * {@link TutorParticipationForAssessmentDashboardDTO#trainedExampleSubmissions}. The tutor-participation graph's
     * {@code calculateClasses} reads only {@code usedForTutorial} (to split "to review" from "to assess") and relies on
     * {@code id} for equality when matching a trained submission back to its exercise's example submission.
     *
     * @param id              the id of the example submission
     * @param usedForTutorial whether the example submission is used for tutorial (vs. review) purposes
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExampleSubmissionForAssessmentDashboardDTO(long id, boolean usedForTutorial) {

        static List<ExampleSubmissionForAssessmentDashboardDTO> fromRows(List<DashboardTutorDTO.ExampleRowDTO> rows) {
            return rows.stream().map(row -> new ExampleSubmissionForAssessmentDashboardDTO(row.id(), row.usedForTutorial())).toList();
        }
    }
}
