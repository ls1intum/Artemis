package de.tum.cit.aet.artemis.assessment.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.CorrectionRoundCountDTO;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.DashboardTutorDTO;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.ExerciseRatingCountDTO;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.repository.ExampleSubmissionRepository;
import de.tum.cit.aet.artemis.assessment.repository.RatingRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.repository.TutorParticipationRepository;
import de.tum.cit.aet.artemis.core.dto.DueDateStat;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;

/**
 * Loads the course and exam assessment dashboards in a fixed number of queries.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class AssessmentDashboardService {

    private final ComplaintRepository complaintRepository;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final SubmissionRepository submissionRepository;

    private final RatingRepository ratingRepository;

    private final ResultRepository resultRepository;

    private final ExampleSubmissionRepository exampleSubmissionRepository;

    private final TutorParticipationRepository tutorParticipationRepository;

    public AssessmentDashboardService(ComplaintRepository complaintRepository, ProgrammingExerciseRepository programmingExerciseRepository,
            SubmissionRepository submissionRepository, ResultRepository resultRepository, ExampleSubmissionRepository exampleSubmissionRepository,
            RatingRepository ratingRepository, TutorParticipationRepository tutorParticipationRepository) {
        this.complaintRepository = complaintRepository;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.submissionRepository = submissionRepository;
        this.resultRepository = resultRepository;
        this.exampleSubmissionRepository = exampleSubmissionRepository;
        this.ratingRepository = ratingRepository;
        this.tutorParticipationRepository = tutorParticipationRepository;
    }

    /**
     * Attach transient statistics in batches. Keep the tutor's training state separate from the exercises' persistent associations.
     *
     * @param exercises            the visible exercises of one course or exam
     * @param tutorId              requesting tutor
     * @param examCorrectionRounds number of rounds for an exam (zero for a practice exam), or null for a course
     * @return the requesting tutor's dashboard state by exercise, including placeholders for exercises they have not started
     */
    public Map<Long, DashboardTutorDTO> prepareDashboard(Set<Exercise> exercises, long tutorId, @Nullable Integer examCorrectionRounds) {
        if (exercises.isEmpty()) {
            return Map.of();
        }
        boolean examMode = examCorrectionRounds != null;
        var byId = exercises.stream().collect(Collectors.toMap(Exercise::getId, Function.identity()));
        var ids = byId.keySet();
        var programming = exercises.stream().filter(ProgrammingExercise.class::isInstance).map(Exercise::getId).collect(Collectors.toSet());
        var other = exercises.stream().filter(exercise -> !(exercise instanceof ProgrammingExercise)).map(Exercise::getId).collect(Collectors.toSet());
        setSubmissionCounts(byId, programming, other, examMode);
        if (examCorrectionRounds != null) {
            setExamAssessmentCounts(byId, examCorrectionRounds);
        }
        else {
            setCourseAssessmentCounts(byId, programming, other);
        }
        setComplaintCounts(byId, examMode);
        var ratings = ratingRepository.averageRatingsByExercise(ids).stream().collect(Collectors.toMap(ExerciseRatingCountDTO::exerciseId, Function.identity()));
        byId.forEach((id, exercise) -> {
            var rating = ratings.get(id);
            exercise.setAverageRating(rating == null ? null : rating.averageRating());
            exercise.setNumberOfRatings(rating == null ? null : rating.numberOfRatings());
        });
        return getTutorState(ids, tutorId, examMode);
    }

    private Map<Long, DashboardTutorDTO> getTutorState(Set<Long> ids, long tutorId, boolean examMode) {
        var participations = examMode ? tutorParticipationRepository.findExamDashboardParticipations(ids, tutorId)
                : tutorParticipationRepository.findCourseDashboardParticipations(ids, tutorId);
        var byExercise = participations.stream().collect(Collectors.groupingBy(DashboardTutorDTO.ParticipationRowDTO::exerciseId));
        Map<Long, List<DashboardTutorDTO.ExampleRowDTO>> examples = examMode
                ? exampleSubmissionRepository.findForAssessmentDashboard(ids).stream().collect(Collectors.groupingBy(DashboardTutorDTO.ExampleRowDTO::exerciseId))
                : Map.of();
        Map<Long, DashboardTutorDTO> state = new HashMap<>();
        for (long id : ids) {
            state.put(id, DashboardTutorDTO.of(tutorId, byExercise.getOrDefault(id, List.of()), examples.getOrDefault(id, List.of())));
        }
        return state;
    }

    private void setComplaintCounts(Map<Long, Exercise> exercises, boolean examMode) {
        for (var exercise : exercises.values()) {
            exercise.setNumberOfComplaints(0L);
            exercise.setNumberOfOpenComplaints(0L);
            exercise.setNumberOfMoreFeedbackRequests(0L);
            exercise.setNumberOfOpenMoreFeedbackRequests(0L);
        }
        var counts = examMode ? complaintRepository.countForExamDashboard(exercises.keySet()) : complaintRepository.countForCourseDashboard(exercises.keySet());
        for (var count : counts) {
            var exercise = exercises.get(count.exerciseId());
            if (count.type() == ComplaintType.COMPLAINT) {
                exercise.setNumberOfComplaints(count.total());
                exercise.setNumberOfOpenComplaints(count.total() - count.answered());
            }
            else if (count.type() == ComplaintType.MORE_FEEDBACK) {
                exercise.setNumberOfMoreFeedbackRequests(count.total());
                exercise.setNumberOfOpenMoreFeedbackRequests(count.total() - count.answered());
            }
        }
    }

    private void setExamAssessmentCounts(Map<Long, Exercise> exercises, int rounds) {
        var counts = rounds == 0 ? List.<CorrectionRoundCountDTO>of() : resultRepository.countFinishedAssessmentRoundsByExercise(exercises.keySet());
        var byId = counts.stream().collect(Collectors.toMap(CorrectionRoundCountDTO::exerciseId, Function.identity()));
        exercises.forEach((id, exercise) -> {
            var count = byId.get(id);
            var stats = CorrectionRoundCountDTO.forRounds(rounds, count == null ? 0 : count.firstRound(), count == null ? 0 : count.secondRound());
            exercise.setNumberOfAssessmentsOfCorrectionRounds(stats);
            exercise.setTotalNumberOfAssessments(rounds == 0 ? null : stats[0]);
        });
    }

    private void setCourseAssessmentCounts(Map<Long, Exercise> exercises, Set<Long> programming, Set<Long> other) {
        Map<Long, Long> counts = new HashMap<>();
        if (!programming.isEmpty()) {
            programmingExerciseRepository.countSubmittedAssessmentsByExercise(programming).forEach(row -> counts.put(row.exerciseId(), row.value()));
        }
        if (!other.isEmpty()) {
            resultRepository.countFinishedAssessmentsByExercise(other).forEach(row -> counts.put(row.exerciseId(), row.value()));
        }
        exercises.forEach((id, exercise) -> {
            var total = new DueDateStat(counts.getOrDefault(id, 0L), 0);
            exercise.setTotalNumberOfAssessments(total);
            exercise.setNumberOfAssessmentsOfCorrectionRounds(new DueDateStat[] { total });
        });
    }

    private void setSubmissionCounts(Map<Long, Exercise> exercises, Set<Long> programming, Set<Long> other, boolean examMode) {
        Map<Long, Long> inTime = new HashMap<>();
        Map<Long, Long> late = new HashMap<>();
        if (!programming.isEmpty()) {
            programmingExerciseRepository.countSubmissionsByExerciseIdsSubmittedIgnoreTestRun(programming).forEach(row -> inTime.put(row.exerciseId(), row.value()));
        }
        if (!other.isEmpty()) {
            submissionRepository.countByExerciseIdsSubmittedBeforeDueDateIgnoreTestRuns(other).forEach(row -> inTime.put(row.exerciseId(), row.value()));
            if (!examMode) {
                submissionRepository.countByExerciseIdsSubmittedAfterDueDate(other).forEach(row -> late.put(row.exerciseId(), row.value()));
            }
        }
        exercises.forEach((id, exercise) -> exercise.setNumberOfSubmissions(new DueDateStat(inTime.getOrDefault(id, 0L), late.getOrDefault(id, 0L))));
    }
}
