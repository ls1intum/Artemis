package de.tum.cit.aet.artemis.assessment.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.util.RoundingUtil.roundScoreSpecifiedByCourseSettings;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.dto.score.ScoreDTO;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.dto.UserWithIdAndLoginDTO;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseScoringDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseScoringRepository;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class AssessmentScoreService {

    private final UserRepository userRepository;

    private final GradingScaleService gradingScaleService;

    private final PresentationPointsCalculationService presentationPointsCalculationService;

    private final ExerciseScoringRepository exerciseScoringRepository;

    private final ResultRepository resultRepository;

    public AssessmentScoreService(UserRepository userRepository, GradingScaleService gradingScaleService, PresentationPointsCalculationService presentationPointsCalculationService,
            ExerciseScoringRepository exerciseScoringRepository, ResultRepository resultRepository) {
        this.userRepository = userRepository;
        this.gradingScaleService = gradingScaleService;
        this.presentationPointsCalculationService = presentationPointsCalculationService;
        this.exerciseScoringRepository = exerciseScoringRepository;
        this.resultRepository = resultRepository;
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
        Map<Long, Double> maximum = new HashMap<>();
        exercises.forEach(exercise -> maximum.put(exercise.id(), exercise.maxPoints()));
        Map<Long, Double> points = new HashMap<>();
        for (var row : resultRepository.findEarnedScores(maximum.keySet())) {
            double earned = roundScoreSpecifiedByCourseSettings(row.score() * 0.01 * maximum.get(row.exerciseId()), course);
            points.merge(row.userId(), earned, Double::sum);
        }
        presentationPointsCalculationService.addPresentationPointsToPointsAchieved(gradingScale, points, presentationPoints);
        return participants.stream().map(user -> {
            double achieved = points.getOrDefault(user.id(), 0D);
            double percentage = roundScoreSpecifiedByCourseSettings(achieved / denominator * 100.0, course);
            return new ScoreDTO(user.id(), user.login(), achieved, percentage, denominator);
        }).toList();
    }

}
