package de.tum.cit.aet.artemis.course.dto;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import de.tum.cit.aet.artemis.assessment.dto.dashboard.DashboardExerciseDTO;
import de.tum.cit.aet.artemis.core.dto.DueDateStat;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorParticipationStatus;

/** Course and derived exercise statistics displayed on the tutor assessment dashboard. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseAssessmentDashboardDTO(@JsonUnwrapped CourseManagementDTO course, Set<AssessmentExerciseDTO> exercises) {

    /** Maps the course together with the dashboard data of each of its exercises. */
    public static CourseAssessmentDashboardDTO of(Course course, Map<Long, DashboardExerciseDTO> dashboard) {
        return new CourseAssessmentDashboardDTO(CourseManagementDTO.of(course),
                course.getExercises().stream().map(exercise -> AssessmentExerciseDTO.of(exercise, dashboard.get(exercise.getId()))).collect(Collectors.toSet()));
    }

    /** Exercise statistics needed by the assessment dashboard. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record AssessmentExerciseDTO(long id, String type, String title, @Nullable ZonedDateTime dueDate, @Nullable ZonedDateTime assessmentDueDate,
            IncludedInOverallScore includedInOverallScore, boolean allowComplaintsForAutomaticAssessments, boolean secondCorrectionEnabled, boolean teamMode,
            @Nullable DueDateStat numberOfSubmissions, @Nullable DueDateStat totalNumberOfAssessments, List<DueDateStat> numberOfAssessmentsOfCorrectionRounds,
            @Nullable Long numberOfComplaints, @Nullable Long numberOfOpenComplaints, @Nullable Long numberOfMoreFeedbackRequests, @Nullable Long numberOfOpenMoreFeedbackRequests,
            @Nullable Double averageRating, @Nullable Long numberOfRatings, Set<TutorParticipationDTO> tutorParticipations) {

        private static AssessmentExerciseDTO of(Exercise exercise, DashboardExerciseDTO dashboard) {
            var statistics = dashboard.statistics();
            var tutor = dashboard.tutor();
            return new AssessmentExerciseDTO(exercise.getId(), exercise.getType(), exercise.getTitle(), exercise.getDueDate(), exercise.getAssessmentDueDate(),
                    exercise.getIncludedInOverallScore(), exercise.getAllowComplaintsForAutomaticAssessments(), exercise.getSecondCorrectionEnabled(), exercise.isTeamMode(),
                    statistics.submissions(), statistics.assessments(), statistics.assessmentsByRound(), statistics.complaints(), statistics.openComplaints(),
                    statistics.moreFeedbackRequests(), statistics.openMoreFeedbackRequests(), statistics.averageRating(), statistics.ratings(),
                    Set.of(new TutorParticipationDTO(tutor.id(), tutor.tutorId(), tutor.status())));
        }
    }

    /** Tutor participation state attached to one assessed exercise. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TutorParticipationDTO(@Nullable Long id, @Nullable Long tutorId, TutorParticipationStatus status) {
    }
}
