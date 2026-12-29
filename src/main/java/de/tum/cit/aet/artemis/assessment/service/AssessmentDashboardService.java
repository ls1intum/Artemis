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
import de.tum.cit.aet.artemis.assessment.dto.dashboard.DashboardExerciseDTO;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.DashboardTutorDTO;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.ExerciseComplaintCountDTO;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.ExerciseRatingCountDTO;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.repository.ExampleParticipationRepository;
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

    private final ExampleParticipationRepository exampleParticipationRepository;

    private final TutorParticipationRepository tutorParticipationRepository;

    public AssessmentDashboardService(ComplaintRepository complaintRepository, ProgrammingExerciseRepository programmingExerciseRepository,
            SubmissionRepository submissionRepository, ResultRepository resultRepository, ExampleParticipationRepository exampleParticipationRepository,
            RatingRepository ratingRepository, TutorParticipationRepository tutorParticipationRepository) {
        this.complaintRepository = complaintRepository;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.submissionRepository = submissionRepository;
        this.resultRepository = resultRepository;
        this.exampleParticipationRepository = exampleParticipationRepository;
        this.ratingRepository = ratingRepository;
        this.tutorParticipationRepository = tutorParticipationRepository;
    }

    /**
     * Loads the statistics of the exercises and the training state of the requesting tutor in batches.
     *
     * @param exercises            the visible exercises of one course or exam
     * @param tutorId              requesting tutor
     * @param examCorrectionRounds number of rounds for an exam (zero for a practice exam), or null for a course
     * @return the dashboard data by exercise, including placeholders for exercises that the tutor has not started
     */
    public Map<Long, DashboardExerciseDTO> loadDashboard(Set<Exercise> exercises, long tutorId, @Nullable Integer examCorrectionRounds) {
        if (exercises.isEmpty()) {
            return Map.of();
        }
        boolean examMode = examCorrectionRounds != null;
        var ids = exercises.stream().map(Exercise::getId).collect(Collectors.toSet());
        var programming = exercises.stream().filter(ProgrammingExercise.class::isInstance).map(Exercise::getId).collect(Collectors.toSet());
        var other = exercises.stream().filter(exercise -> !(exercise instanceof ProgrammingExercise)).map(Exercise::getId).collect(Collectors.toSet());

        var submissions = countSubmissions(programming, other, examMode);
        var assessmentsByRound = examMode ? countExamAssessments(ids, examCorrectionRounds) : countCourseAssessments(ids, programming, other);
        var complaintCounts = (examMode ? complaintRepository.countForExamDashboard(ids) : complaintRepository.countForCourseDashboard(ids)).stream()
                .collect(Collectors.groupingBy(ExerciseComplaintCountDTO::exerciseId, Collectors.toMap(ExerciseComplaintCountDTO::type, Function.identity())));
        var ratings = ratingRepository.averageRatingsByExercise(ids).stream().collect(Collectors.toMap(ExerciseRatingCountDTO::exerciseId, Function.identity()));
        var tutorStates = getTutorState(ids, tutorId, examMode);

        Map<Long, DashboardExerciseDTO> dashboard = new HashMap<>();
        for (long id : ids) {
            var rounds = assessmentsByRound.get(id);
            var complaints = complaintCounts.getOrDefault(id, Map.of());
            var rating = ratings.get(id);
            var statistics = new DashboardExerciseDTO.StatisticsDTO(submissions.getOrDefault(id, new DueDateStat(0, 0)), rounds.isEmpty() ? null : rounds.getFirst(), rounds,
                    total(complaints.get(ComplaintType.COMPLAINT)), open(complaints.get(ComplaintType.COMPLAINT)), total(complaints.get(ComplaintType.MORE_FEEDBACK)),
                    open(complaints.get(ComplaintType.MORE_FEEDBACK)), rating == null ? null : rating.averageRating(), rating == null ? null : rating.numberOfRatings());
            dashboard.put(id, new DashboardExerciseDTO(tutorStates.get(id), statistics));
        }
        return dashboard;
    }

    private Map<Long, DashboardTutorDTO> getTutorState(Set<Long> ids, long tutorId, boolean examMode) {
        var participations = examMode ? tutorParticipationRepository.findExamDashboardParticipations(ids, tutorId)
                : tutorParticipationRepository.findCourseDashboardParticipations(ids, tutorId);
        var byExercise = participations.stream().collect(Collectors.groupingBy(DashboardTutorDTO.ParticipationRowDTO::exerciseId));
        Map<Long, List<DashboardTutorDTO.ExampleRowDTO>> examples = examMode
                ? exampleParticipationRepository.findForAssessmentDashboard(ids).stream().collect(Collectors.groupingBy(DashboardTutorDTO.ExampleRowDTO::exerciseId))
                : Map.of();
        Map<Long, DashboardTutorDTO> state = new HashMap<>();
        for (long id : ids) {
            state.put(id, DashboardTutorDTO.of(tutorId, byExercise.getOrDefault(id, List.of()), examples.getOrDefault(id, List.of())));
        }
        return state;
    }

    private static long total(@Nullable ExerciseComplaintCountDTO count) {
        return count == null ? 0 : count.total();
    }

    private static long open(@Nullable ExerciseComplaintCountDTO count) {
        return count == null ? 0 : count.total() - count.answered();
    }

    private Map<Long, List<DueDateStat>> countExamAssessments(Set<Long> exerciseIds, int rounds) {
        var counts = rounds == 0 ? List.<CorrectionRoundCountDTO>of() : resultRepository.countFinishedAssessmentRoundsByExercise(exerciseIds);
        var byId = counts.stream().collect(Collectors.toMap(CorrectionRoundCountDTO::exerciseId, Function.identity()));
        return exerciseIds.stream().collect(Collectors.toMap(Function.identity(), id -> {
            var count = byId.get(id);
            return List.of(CorrectionRoundCountDTO.forRounds(rounds, count == null ? 0 : count.firstRound(), count == null ? 0 : count.secondRound()));
        }));
    }

    private Map<Long, List<DueDateStat>> countCourseAssessments(Set<Long> exerciseIds, Set<Long> programming, Set<Long> other) {
        Map<Long, Long> counts = new HashMap<>();
        if (!programming.isEmpty()) {
            programmingExerciseRepository.countSubmittedAssessmentsByExercise(programming).forEach(row -> counts.put(row.exerciseId(), row.value()));
        }
        if (!other.isEmpty()) {
            resultRepository.countFinishedAssessmentsByExercise(other).forEach(row -> counts.put(row.exerciseId(), row.value()));
        }
        return exerciseIds.stream().collect(Collectors.toMap(Function.identity(), id -> List.of(new DueDateStat(counts.getOrDefault(id, 0L), 0))));
    }

    private Map<Long, DueDateStat> countSubmissions(Set<Long> programming, Set<Long> other, boolean examMode) {
        Map<Long, DueDateStat> submissions = new HashMap<>();
        if (!programming.isEmpty()) {
            programmingExerciseRepository.countSubmissionsByExerciseIdsSubmittedIgnoreTestRun(programming)
                    .forEach(row -> submissions.put(row.exerciseId(), new DueDateStat(row.value(), 0)));
        }
        if (!other.isEmpty()) {
            submissionRepository.countSubmittedParticipationsByExercise(other)
                    .forEach(counts -> submissions.put(counts.exerciseId(), new DueDateStat(counts.onTime(), examMode ? 0 : counts.late())));
        }
        return submissions;
    }
}
