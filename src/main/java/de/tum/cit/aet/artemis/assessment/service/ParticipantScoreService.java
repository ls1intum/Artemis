package de.tum.cit.aet.artemis.assessment.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.util.RoundingUtil.roundScoreSpecifiedByCourseSettings;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.dto.ExerciseAverageScoreDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScoreDTO;
import de.tum.cit.aet.artemis.assessment.repository.ParticipantScoreRepository;
import de.tum.cit.aet.artemis.assessment.repository.StudentScoreRepository;
import de.tum.cit.aet.artemis.assessment.repository.TeamScoreRepository;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.dto.UserWithIdAndLoginDTO;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseScoringDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseScoringRepository;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class ParticipantScoreService {

    private final UserRepository userRepository;

    private final StudentScoreRepository studentScoreRepository;

    private final TeamScoreRepository teamScoreRepository;

    private final GradingScaleService gradingScaleService;

    private final PresentationPointsCalculationService presentationPointsCalculationService;

    private final ExerciseScoringRepository exerciseScoringRepository;

    private final ParticipantScoreRepository participantScoreRepository;

    public ParticipantScoreService(UserRepository userRepository, StudentScoreRepository studentScoreRepository, TeamScoreRepository teamScoreRepository,
            GradingScaleService gradingScaleService, PresentationPointsCalculationService presentationPointsCalculationService, ExerciseScoringRepository exerciseScoringRepository,
            ParticipantScoreRepository participantScoreRepository) {
        this.userRepository = userRepository;
        this.studentScoreRepository = studentScoreRepository;
        this.teamScoreRepository = teamScoreRepository;
        this.gradingScaleService = gradingScaleService;
        this.presentationPointsCalculationService = presentationPointsCalculationService;
        this.exerciseScoringRepository = exerciseScoringRepository;
        this.participantScoreRepository = participantScoreRepository;
    }

    /**
     * @param exam         authorized exam with its course and maximum points
     * @param participants registered users to include, even those without scores
     * @return the scores of the registered exam participants
     */
    public List<ScoreDTO> calculateExamScores(Exam exam, List<UserWithIdAndLoginDTO> participants) {
        if (exam.getExamMaxPoints() == 0 || participants.isEmpty()) {
            return List.of();
        }
        var exercises = exerciseScoringRepository.findScoredExamExercises(exam.getId());
        return calculateScores(exam.getCourse(), exercises, participants, exam.getExamMaxPoints(), 0.0, null);
    }

    /**
     * @param course authorized course
     * @return one score for each eligible course member, including those with no participation
     */
    public List<ScoreDTO> calculateCourseScores(Course course) {
        var exercises = exerciseScoringRepository.findScoredCourseExercises(course.getId(), ZonedDateTime.now());
        double regularPoints = exercises.stream().filter(exercise -> exercise.includedInOverallScore() == IncludedInOverallScore.INCLUDED_COMPLETELY)
                .mapToDouble(ExerciseScoringDTO::maxPoints).sum();
        GradingScale gradingScale = gradingScaleService.findGradingScaleByCourseId(course.getId()).orElse(null);
        double presentationPoints = presentationPointsCalculationService.calculateReachablePresentationPoints(gradingScale, regularPoints);
        double denominator = regularPoints + presentationPoints;
        if (denominator == 0) {
            return List.of();
        }
        var participants = userRepository.findCourseScoreParticipants(course.getId(), Set.of(CourseRole.STUDENT, CourseRole.TEACHING_ASSISTANT, CourseRole.INSTRUCTOR));
        return calculateScores(course, exercises, participants, denominator, presentationPoints, gradingScale);
    }

    private List<ScoreDTO> calculateScores(Course course, List<ExerciseScoringDTO> exercises, List<UserWithIdAndLoginDTO> participants, double denominator,
            double presentationPoints, GradingScale gradingScale) {
        if (exercises.isEmpty()) {
            throw new EntityNotFoundException("The result you are referring to does not exist");
        }
        Set<Long> individual = new HashSet<>();
        Set<Long> team = new HashSet<>();
        for (var exercise : exercises) {
            (exercise.mode() == ExerciseMode.TEAM ? team : individual).add(exercise.id());
        }
        Map<Long, Double> points = new HashMap<>();
        if (!individual.isEmpty()) {
            studentScoreRepository.getAchievedPointsOfStudents(individual).forEach(row -> points.put(row.userId(), row.sumPointsAchieved()));
        }
        if (!team.isEmpty()) {
            teamScoreRepository.getAchievedPointsByStudent(team).forEach(row -> points.merge(row.userId(), row.sumPointsAchieved(), Double::sum));
        }
        presentationPointsCalculationService.addPresentationPointsToPointsAchieved(gradingScale, points, presentationPoints);
        return participants.stream().map(user -> {
            double achieved = points.getOrDefault(user.id(), 0D);
            double percentage = roundScoreSpecifiedByCourseSettings(achieved / denominator * 100.0, course);
            return new ScoreDTO(user.id(), user.login(), achieved, percentage, denominator);
        }).toList();
    }

    /**
     * @param user      student on the learning path
     * @param exercises exercises linked to the competency
     * @return latest points across individual and team participations
     */
    public double getStudentAndTeamParticipationPoints(User user, Set<Exercise> exercises) {
        if (exercises.isEmpty()) {
            return 0;
        }
        return participantScoreRepository.sumLatestPoints(user.getId(), exercises.stream().map(Exercise::getId).collect(Collectors.toSet()));
    }

    /**
     * @param userId     student whose progress is checked
     * @param exerciseId exercise to check
     * @param threshold  required percentage
     * @return whether an individual or team score reaches the threshold
     */
    public boolean hasScoreAtLeast(long userId, long exerciseId, double threshold) {
        return participantScoreRepository.hasScoreAtLeast(userId, exerciseId, threshold);
    }

    public double getAverageOfAverageScores(Set<Exercise> exercises) {
        return participantScoreRepository.findAverageScoreForExercises(exercises).stream().mapToDouble(ExerciseAverageScoreDTO::averageScore).average().orElse(0.0);
    }

    /**
     * Get all users that participated in the given exercise.
     *
     * @param exercise the exercise for which to get all users that participated
     * @return set of users that participated in the exercise
     */
    public Set<User> getAllParticipatedUsersInExercise(Exercise exercise) {
        if (exercise.isTeamMode()) {
            return teamScoreRepository.findAllUsersWithScoresByExercise(exercise);
        }
        else {
            return studentScoreRepository.findAllUsersWithScoresByExercise(exercise);
        }
    }
}
