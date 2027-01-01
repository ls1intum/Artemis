package de.tum.cit.aet.artemis.assessment.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.BonusSourceResultDTO;
import de.tum.cit.aet.artemis.assessment.dto.CourseScoreContextDTO;
import de.tum.cit.aet.artemis.assessment.dto.CourseScoreSettingsDTO;
import de.tum.cit.aet.artemis.assessment.dto.ExerciseCourseScoreDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradedPresentationConfigDTO;
import de.tum.cit.aet.artemis.assessment.dto.MaxAndReachablePointsDTO;
import de.tum.cit.aet.artemis.assessment.dto.StudentCourseScoreInputDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.CourseScoreRowDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.StudentScoresDTO;
import de.tum.cit.aet.artemis.core.util.TimeUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseDashboardDTO;
import de.tum.cit.aet.artemis.course.dto.CourseDashboardExerciseDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForDashboardDTO;
import de.tum.cit.aet.artemis.course.dto.CourseScoresDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeInformationDTO.StudentCoursePointsDTO;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationResultDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.plagiarism.api.PlagiarismCaseApi;
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismCaseScoreDTO;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;

/**
 * Service Implementation for calculating course scores.
 * Adapted from the implementation at course-score-calculation.service.ts.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class CourseScoreCalculationService {

    private final StudentParticipationRepository studentParticipationRepository;

    private final ExerciseRepository exerciseRepository;

    private final Optional<PlagiarismCaseApi> plagiarismCaseApi;

    public CourseScoreCalculationService(StudentParticipationRepository studentParticipationRepository, ExerciseRepository exerciseRepository,
            Optional<PlagiarismCaseApi> plagiarismCaseApi) {
        this.studentParticipationRepository = studentParticipationRepository;
        this.exerciseRepository = exerciseRepository;
        this.plagiarismCaseApi = plagiarismCaseApi;
    }

    private MaxAndReachablePointsDTO calculateMaxAndReachablePoints(CourseScoreSettingsDTO settings, @Nullable GradingScale gradingScale, Set<ExerciseCourseScoreDTO> exercises) {
        GradedPresentationConfigDTO presentationConfig = gradedPresentationConfig(gradingScale);
        return CourseScoreCalculator.createContext(settings, presentationConfig, exercises, TimeUtil.now()).maxAndReachablePoints();
    }

    private static @Nullable GradedPresentationConfigDTO gradedPresentationConfig(@Nullable GradingScale gradingScale) {
        if (gradingScale == null || gradingScale.getCourse() == null) {
            return null;
        }
        return new GradedPresentationConfigDTO(Objects.requireNonNullElse(gradingScale.getPresentationsNumber(), 0),
                Objects.requireNonNullElse(gradingScale.getPresentationsWeight(), 0.0));
    }

    /**
     * Prepares all entities required for calculateCourseScoresForStudent and calls it to retrieve the total scores for each specified student in the specified course.
     * If there is a single student id in studentIds, the student id will be filtered in the database as an optimization wherever possible.
     *
     * @param course          the course to calculate the total scores for.
     * @param gradingScale    the grading scale with the presentation configuration to use for calculating the scores.
     * @param studentIds      the id of the students whose scores in the course will be calculated.
     * @param courseExercises the same course projection used to calculate reachable points
     * @return the student scores and associated verdicts
     */
    @Nullable
    public Map<Long, BonusSourceResultDTO> calculateCourseScoresForExamBonusSource(Course course, GradingScale gradingScale, Collection<Long> studentIds,
            Set<ExerciseCourseScoreDTO> courseExercises) {
        if (course == null) {
            return null;
        }
        long courseId = course.getId();
        if (courseExercises.isEmpty()) {
            return null;
        }

        var context = CourseScoreCalculator.createContext(CourseScoreSettingsDTO.from(course), gradedPresentationConfig(gradingScale), courseExercises, TimeUtil.now());

        var ids = Set.copyOf(studentIds);
        if (ids.isEmpty()) {
            return Map.of();
        }
        Collection<CourseGradeScoreDTO> grades = ids.size() == 1 ? studentParticipationRepository.findGradeScoresForAllExercisesForCourseAndStudent(courseId, ids.iterator().next())
                : studentParticipationRepository.findCourseGradeScoresForStudents(courseId, ids);
        var gradesByStudent = grades.stream().collect(Collectors.groupingBy(CourseGradeScoreDTO::userId));
        var casesByStudent = plagiarismCaseApi.map(api -> api.findScoreInformationByCourseAndStudents(courseId, ids)).orElse(List.of()).stream()
                .collect(Collectors.groupingBy(PlagiarismCaseScoreDTO::studentId));
        Map<Long, Double> presentations = context.usesGradedPresentations()
                ? studentParticipationRepository.mapStudentIdToPresentationScoreSumByCourseIdAndStudentIds(courseId, gradesByStudent.keySet())
                : Map.of();

        return gradesByStudent.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> constructBonusSourceResultDTO(course, entry.getKey(), entry.getValue(),
                context, casesByStudent.getOrDefault(entry.getKey(), List.of()), presentations.getOrDefault(entry.getKey(), 0.0))));
    }

    /**
     * Calculates the overall and per-type points for the instructor's Scores tab using the same scoring rules as the student views.
     *
     * @param course       the course whose scores are displayed
     * @param gradingScale the grading scale, if the course has one
     * @param gradeScores  the grade-relevant results for the course
     * @param students     the filtered grade roster
     * @return the credited points and participation counts per student
     */
    public List<CourseScoreRowDTO> calculateInstructorCourseScores(Course course, @Nullable GradingScale gradingScale, Collection<CourseGradeScoreDTO> gradeScores,
            List<StudentDTO> students) {
        var now = TimeUtil.now();
        var settings = CourseScoreSettingsDTO.from(course);
        var exercises = exerciseRepository.findCourseExerciseScoreInformationByCourseId(course.getId(), false, now);
        var context = CourseScoreCalculator.createContext(settings, gradedPresentationConfig(gradingScale), exercises, now);
        var contextsByType = new EnumMap<ExerciseType, CourseScoreContextDTO>(ExerciseType.class);
        for (var entry : exercises.stream().collect(Collectors.groupingBy(ExerciseCourseScoreDTO::type, Collectors.toSet())).entrySet()) {
            contextsByType.put(entry.getKey(), CourseScoreCalculator.createContext(settings, null, entry.getValue(), now));
        }
        var plagiarismCases = plagiarismCaseApi.map(api -> api.findScoreInformationByCourseId(course.getId())).orElse(List.of()).stream()
                .collect(Collectors.groupingBy(PlagiarismCaseScoreDTO::studentId));
        var gradesByStudent = gradeScores.stream().collect(Collectors.groupingBy(CourseGradeScoreDTO::userId));
        var rows = new ArrayList<CourseScoreRowDTO>();
        for (var student : students) {
            long studentId = student.id();
            var grades = gradesByStudent.get(studentId);
            var bestRatedScoreByExercise = CourseScoreCalculator.bestRatedScoreByExercise(grades);
            var presentationScores = grades.stream().filter(grade -> grade.presentationScore() != null)
                    .collect(Collectors.toMap(CourseGradeScoreDTO::participationId, CourseGradeScoreDTO::presentationScore, Math::max));
            var input = new StudentCourseScoreInputDTO(studentId, bestRatedScoreByExercise.values(), plagiarismCases.getOrDefault(studentId, List.of()),
                    presentationScores.values().stream().mapToDouble(Double::doubleValue).sum(), 0);
            var overall = CourseScoreCalculator.calculateCourseScoreForStudent(context, input, bestRatedScoreByExercise);
            var pointsByType = new EnumMap<ExerciseType, Double>(ExerciseType.class);
            var typeInput = input.forExerciseType(0);
            contextsByType.forEach((type, typeContext) -> pointsByType.put(type,
                    CourseScoreCalculator.calculateCourseScoreForStudent(typeContext, typeInput, bestRatedScoreByExercise).absoluteScore()));
            var points = new StudentCoursePointsDTO(overall.absoluteScore(), overall.absoluteScoreTotal(), overall.presentationScore(), pointsByType);
            rows.add(CourseScoreTable.row(student, points, context, input, bestRatedScoreByExercise));
        }
        return rows;
    }

    private BonusSourceResultDTO constructBonusSourceResultDTO(Course course, long studentId, List<CourseGradeScoreDTO> grades, CourseScoreContextDTO context,
            List<PlagiarismCaseScoreDTO> cases, double presentationSum) {
        var verdict = PlagiarismVerdict.findMostSevereVerdict(cases.stream().map(PlagiarismCaseScoreDTO::verdict).toList());
        boolean plagiarized = verdict == PlagiarismVerdict.PLAGIARISM;
        var input = new StudentCourseScoreInputDTO(studentId, grades, cases, plagiarized ? 0.0 : presentationSum, countBasicPresentations(grades));
        var scores = CourseScoreCalculator.calculateCourseScoreForStudent(context, input);
        boolean eligible = !plagiarized && isPresentationScoreSufficientForBonus(scores.presentationScore(), course.getPresentationScore());
        return new BonusSourceResultDTO(eligible ? scores.absoluteScore() : 0.0, verdict, scores.presentationScore(), course.getPresentationScore(), true);
    }

    /**
     * Get all the items needed for the CourseForDashboardDTO.
     * This includes scoresPerExerciseType and participationResults.
     *
     * @param course          the columns of the course to calculate the items for.
     * @param exercises       the exercises of the course that the user sees, with the participations of the user.
     * @param gradingScale    the grading scale with the presentation configuration to use for calculating the presentation points.
     * @param unseenCount     unseen notifications for this course and user
     * @param userId          the id of the students whose scores in the course will be calculated.
     * @param assignedTeamIds the teams of the user by exercise
     * @return the CourseForDashboardDTO containing all the mentioned items.
     */
    public CourseForDashboardDTO getScoresAndParticipationResults(CourseDashboardDTO course, Set<Exercise> exercises, @Nullable GradingScale gradingScale, long userId,
            long unseenCount, Map<Long, Long> assignedTeamIds) {
        CourseScoreSettingsDTO settings = new CourseScoreSettingsDTO(course.accuracyOfScores(), course.presentationScore());
        Set<StudentParticipation> gradedStudentParticipations = new HashSet<>();
        for (Exercise exercise : exercises) {
            // The dashboard attaches viewer participations explicitly. Never initialize a lazy collection of all students here.
            if (Hibernate.isInitialized(exercise.getStudentParticipations())) {
                exercise.getStudentParticipations().stream().filter(participation -> !participation.isPracticeMode()).forEach(participation -> {
                    participation.setExercise(exercise);
                    gradedStudentParticipations.add(participation);
                });
            }
        }

        Set<ExerciseCourseScoreDTO> exerciseCourseScores = exercises.stream().map(exercise -> ExerciseCourseScoreDTO.from(exercise, course.id())).collect(Collectors.toSet());

        MaxAndReachablePointsDTO maxAndReachablePoints = calculateMaxAndReachablePoints(settings, gradingScale, exerciseCourseScores);

        List<PlagiarismCase> plagiarismCases = new ArrayList<>();
        for (Exercise exercise : exercises) {
            // TODO: implement this differently
            if (Hibernate.isInitialized(exercise.getPlagiarismCases())) {
                plagiarismCases.addAll(exercise.getPlagiarismCases());
            }
        }

        // Get the total scores for the course.
        StudentScoresDTO totalStudentScores = calculateCourseScoreForStudentParticipations(course.id(), settings, gradingScale, userId, gradedStudentParticipations,
                maxAndReachablePoints, plagiarismCases);
        CourseScoresDTO totalScores = new CourseScoresDTO(maxAndReachablePoints.maxPoints(), maxAndReachablePoints.reachablePoints(),
                maxAndReachablePoints.reachablePresentationPoints(), totalStudentScores);

        // Get scores per exercise type for the course (used in course-statistics.component i.a.).
        Map<ExerciseType, CourseScoresDTO> scoresPerExerciseType = calculateCourseScoresForStudentParticipations(course.id(), settings, exercises, gradedStudentParticipations,
                userId, plagiarismCases);

        // Computed before the loop below nulls each participation's exercise, while the group membership is still available.
        Map<Long, Double> achievedPointsPerVariantGroup = calculateAchievedPointsPerVariantGroup(course.id(), settings, userId, gradedStudentParticipations, plagiarismCases);

        // Get participation results (used in course-statistics.component).
        Set<ParticipationResultDTO> participationResults = new HashSet<>();
        for (StudentParticipation studentParticipation : gradedStudentParticipations) {
            Result result = getResultForParticipation(studentParticipation, studentParticipation.getIndividualDueDate());
            var participationResult = new ParticipationResultDTO(result.getScore(), result.isRated(), studentParticipation.getId());
            participationResults.add(participationResult);
            // this line is an important workaround. It prevents that the whole tree
            // "result -> participation -> exercise -> course -> exercises -> studentParticipations -> submissions -> results" is sent again to the client which is useless
            // TODO: in the future, we need a better solution to prevent this
            studentParticipation.setExercise(null);
        }

        var exerciseDTOs = exercises.stream().map(exercise -> CourseDashboardExerciseDTO.of(exercise, assignedTeamIds.get(exercise.getId()))).collect(Collectors.toSet());
        return new CourseForDashboardDTO(course.withExercises(exerciseDTOs), totalScores, scoresPerExerciseType.get(ExerciseType.TEXT),
                scoresPerExerciseType.get(ExerciseType.PROGRAMMING), scoresPerExerciseType.get(ExerciseType.MODELING), scoresPerExerciseType.get(ExerciseType.FILE_UPLOAD),
                scoresPerExerciseType.get(ExerciseType.QUIZ), participationResults, unseenCount, achievedPointsPerVariantGroup);
    }

    /**
     * Calculates the plagiarism-adjusted points a student earns per variant group, keyed by group id. Groups with a
     * configured {@code maxPoints} are capped at it; groups without one contribute their raw sum. A course-wide
     * {@link PlagiarismVerdict#PLAGIARISM} verdict zeroes the whole course (empty map); otherwise each contribution runs
     * through {@link #calculatePointsAchievedFromExercise}, applying the per-exercise plagiarism deduction.
     *
     * @param courseId                the id of the course
     * @param settings                the score settings of the course
     * @param userId                  the id of the student whose per-group points are calculated
     * @param participationsOfStudent the student's graded participations (exercises must still be attached)
     * @param plagiarismCases         the plagiarism verdicts relevant for the student
     * @return the plagiarism-adjusted points per variant group id (capped where a cap is configured); empty when no
     *         variant group contributes
     */
    Map<Long, Double> calculateAchievedPointsPerVariantGroup(long courseId, CourseScoreSettingsDTO settings, long userId, Collection<StudentParticipation> participationsOfStudent,
            Collection<PlagiarismCase> plagiarismCases) {
        var variantParticipations = participationsOfStudent.stream().filter(participation -> participation.getExercise().getExerciseVariantGroup() != null).toList();
        if (variantParticipations.isEmpty()) {
            return Map.of();
        }
        Set<ExerciseCourseScoreDTO> exercises = variantParticipations.stream().map(StudentParticipation::getExercise)
                .map(exercise -> ExerciseCourseScoreDTO.from(exercise, courseId)).collect(Collectors.toSet());
        var context = new CourseScoreContextDTO(settings, null, exercises, TimeUtil.now(), new MaxAndReachablePointsDTO(0.0, 0.0, 0.0));
        var studentInput = new StudentCourseScoreInputDTO(userId, gradeScoresFromParticipations(variantParticipations, userId), plagiarismScoreDTOs(plagiarismCases), 0.0, 0L);
        return CourseScoreCalculator.calculateAchievedPointsPerVariantGroup(context, studentInput);
    }

    /**
     * Prepares all entities required for calculateCourseScoresForStudent and calls it multiple times to retrieve the scores per exercise type for the specified student in the
     * specified course.
     * In addition to the scores per exercise type, the total scores per course are calculated.
     *
     * @param courseId              the id of the course to calculate the scores for
     * @param settings              the score settings of the course
     * @param exercises             the exercises of the course that the user sees
     * @param studentParticipations the graded participations of the user in these exercises
     * @param userId                the id of the user whose scores will be calculated
     * @param plagiarismCases       the plagiarism verdicts relevant for the user
     * @return a map of the scores for the different exercise types (total, for programming exercises etc.). For each type, the map contains the max and reachable max points and
     *         the scores of the current user.
     */
    private Map<ExerciseType, CourseScoresDTO> calculateCourseScoresForStudentParticipations(long courseId, CourseScoreSettingsDTO settings, Set<Exercise> exercises,
            Collection<StudentParticipation> studentParticipations, long userId, Collection<PlagiarismCase> plagiarismCases) {

        Map<ExerciseType, CourseScoresDTO> scoresPerExerciseType = new HashMap<>();

        // Get scores per exercise type.
        for (ExerciseType type : ExerciseType.values()) {
            // Filter out the entities per exercise type.
            var exercisesOfExerciseType = exercises.stream().filter(exercise -> exercise.getExerciseType() == type).collect(Collectors.toSet());
            var exerciseCourseScores = exercisesOfExerciseType.stream().map(exercise -> ExerciseCourseScoreDTO.from(exercise, courseId)).collect(Collectors.toSet());
            var maxAndReachablePoints = calculateMaxAndReachablePoints(settings, null, exerciseCourseScores);
            var studentParticipationsOfType = studentParticipations.stream().filter(participation -> participation.getExercise().getExerciseType() == type).toList();

            // Hand over all plagiarism cases (not just the ones for the current exercise type) because a student will receive a 0 score for all exercises if there is any
            // PLAGIARISM verdict.
            var studentScoresOfExerciseType = calculateCourseScoreForStudentParticipations(courseId, settings, null, userId, studentParticipationsOfType, maxAndReachablePoints,
                    plagiarismCases);
            var scoresOfExerciseType = new CourseScoresDTO(maxAndReachablePoints.maxPoints(), maxAndReachablePoints.reachablePoints(), 0.0, studentScoresOfExerciseType);
            scoresPerExerciseType.put(type, scoresOfExerciseType);
        }

        return scoresPerExerciseType;
    }

    /**
     * Calculates the presentation score, relative and absolute points for the given studentId and corresponding courseGradeScoreDTOsOfStudent
     * and takes the effects of related plagiarism verdicts on the grade into account.
     *
     * @param course                        the course the scores are calculated for.
     * @param gradingScale                  the grading scale of the course.
     * @param studentId                     the id of the student who has participated in the course exercises.
     * @param courseGradeScoreDTOsOfStudent should be non-empty. The exercise participations of the given student.
     * @param maxAndReachablePoints         max points and max reachable points in the given course.
     * @param plagiarismCases               the plagiarism verdicts for the student.
     * @param courseExercises               the exercises of the course with their properties relevant for the score calculation.
     * @return a StudentScoresDTO instance with the presentation score, relative and absolute points achieved by the given student.
     */
    public StudentScoresDTO calculateCourseScoreForStudent(Course course, @Nullable GradingScale gradingScale, Long studentId,
            Collection<CourseGradeScoreDTO> courseGradeScoreDTOsOfStudent, MaxAndReachablePointsDTO maxAndReachablePoints, Collection<PlagiarismCase> plagiarismCases,
            Set<ExerciseCourseScoreDTO> courseExercises) {
        var presentationConfig = gradedPresentationConfig(gradingScale);
        var context = new CourseScoreContextDTO(CourseScoreSettingsDTO.from(course), presentationConfig, courseExercises, TimeUtil.now(), maxAndReachablePoints);
        return calculateProjectedCourseScore(course.getId(), studentId, courseGradeScoreDTOsOfStudent, plagiarismCases, context);
    }

    private StudentScoresDTO calculateProjectedCourseScore(long courseId, long studentId, Collection<CourseGradeScoreDTO> gradeScores, Collection<PlagiarismCase> plagiarismCases,
            CourseScoreContextDTO context) {
        var studentInput = studentScoreInput(courseId, studentId, gradeScores, plagiarismCases, context);
        return CourseScoreCalculator.calculateCourseScoreForStudent(context, studentInput);
    }

    /**
     * Converts participation results into the projected input consumed by the shared score calculator.
     *
     * @param participations the student's persisted participations; each must have an id for the grade-score projection
     * @param studentId      the student whose scores are projected
     * @return one score input per participation, with unrated results marked as such
     */
    private List<CourseGradeScoreDTO> gradeScoresFromParticipations(Collection<StudentParticipation> participations, long studentId) {
        List<CourseGradeScoreDTO> gradeScores = new ArrayList<>();
        for (StudentParticipation participation : participations) {
            Exercise exercise = participation.getExercise();
            boolean exerciseExcludedFromScore = exercise.getIncludedInOverallScore() == IncludedInOverallScore.NOT_INCLUDED;
            Result result = exerciseExcludedFromScore ? null : getResultForParticipation(participation, exercise.getDueDate());
            gradeScores.add(new CourseGradeScoreDTO(participation.getId(), studentId, exercise.getId(), result != null && result.getScore() != null ? result.getScore() : 0.0,
                    result != null && result.isRated(), participation.getPresentationScore(), exercise.getExerciseType()));
        }
        return gradeScores;
    }

    /**
     * Adds the student-level presentation inputs and projected plagiarism cases to the shared calculator input.
     *
     * @param courseId        the id of the course whose presentation scores are read if needed
     * @param studentId       the student whose scores are calculated
     * @param gradeScores     the student's exercise scores
     * @param plagiarismCases the relevant course plagiarism cases
     * @param context         the shared course score context
     * @return the complete input for calculating this student's scores
     */
    private StudentCourseScoreInputDTO studentScoreInput(long courseId, long studentId, Collection<CourseGradeScoreDTO> gradeScores, Collection<PlagiarismCase> plagiarismCases,
            CourseScoreContextDTO context) {
        var projectedPlagiarismCases = plagiarismScoreDTOs(plagiarismCases);
        boolean plagiarized = projectedPlagiarismCases.stream()
                .anyMatch(plagiarismCase -> plagiarismCase.studentId() == studentId && plagiarismCase.verdict() == PlagiarismVerdict.PLAGIARISM);
        double gradedPresentationScoreSum = context.usesGradedPresentations() && !plagiarized
                ? studentParticipationRepository.sumPresentationScoreByStudentIdAndCourseId(courseId, studentId)
                : 0.0;
        return new StudentCourseScoreInputDTO(studentId, gradeScores, projectedPlagiarismCases, gradedPresentationScoreSum, countBasicPresentations(gradeScores));
    }

    private static long countBasicPresentations(Collection<CourseGradeScoreDTO> gradeScores) {
        return gradeScores.stream().filter(score -> score.presentationScore() != null && score.presentationScore() > 0.0).mapToLong(CourseGradeScoreDTO::participationId).distinct()
                .count();
    }

    private static List<PlagiarismCaseScoreDTO> plagiarismScoreDTOs(Collection<PlagiarismCase> plagiarismCases) {
        return plagiarismCases.stream().flatMap(plagiarismCase -> plagiarismCase.getStudents().stream().map(student -> new PlagiarismCaseScoreDTO(student.getId(),
                plagiarismCase.getExercise().getId(), plagiarismCase.getVerdict(), plagiarismCase.getVerdictPointDeduction()))).toList();
    }

    /**
     * Calculates course scores for a given set of student participations for a particular student.
     *
     * @param courseId                the id of the course the scores are calculated for.
     * @param settings                the score settings of the course.
     * @param gradingScale            the grading scale of the course.
     * @param studentId               the id of the student who has participated in the course exercises.
     * @param participationsOfStudent the persisted exercise participations of the given student; every participation must have an id.
     * @param maxAndReachablePoints   max points and max reachable points in the given course.
     * @param plagiarismCases         the plagiarism verdicts for the student.
     * @return a StudentScoresDTO instance with the presentation score, relative and absolute points achieved by the given student.
     */
    public StudentScoresDTO calculateCourseScoreForStudentParticipations(long courseId, CourseScoreSettingsDTO settings, @Nullable GradingScale gradingScale, Long studentId,
            Collection<StudentParticipation> participationsOfStudent, MaxAndReachablePointsDTO maxAndReachablePoints, Collection<PlagiarismCase> plagiarismCases) {
        Set<ExerciseCourseScoreDTO> exercises = participationsOfStudent.stream().map(StudentParticipation::getExercise)
                .map(exercise -> ExerciseCourseScoreDTO.from(exercise, courseId)).collect(Collectors.toSet());
        var context = new CourseScoreContextDTO(settings, gradedPresentationConfig(gradingScale), exercises, TimeUtil.now(), maxAndReachablePoints);
        var gradeScores = gradeScoresFromParticipations(participationsOfStudent, studentId);
        var studentInput = studentScoreInput(courseId, studentId, gradeScores, plagiarismCases, context);
        return CourseScoreCalculator.calculateCourseScoreForStudent(context, studentInput);
    }

    /**
     * Returns the result of the participation that should be used for the score calculation.
     *
     * @param participation the participation for which the result should be returned.
     * @param dueDate       the due date of the exercise.
     * @return the result that should be used for the score calculation.
     */
    public Result getResultForParticipation(Participation participation, ZonedDateTime dueDate) {
        if (participation == null) {
            return null;
        }
        var ratedResults = participation.getSubmissions().stream().flatMap(submission -> submission.getResults().stream()).filter(Objects::nonNull)
                .filter(result -> result.isRated() && result.getCompletionDate() != null).toList();
        if (ratedResults.size() == 1) {
            return ratedResults.getFirst();
        }

        // A later unrated assessment or an unfinished result must not displace a rated result.
        return ratedResults.stream().filter(result -> dueDate == null || result.getCompletionDate().isBefore(dueDate)).max(Comparator.comparing(Result::getCompletionDate))
                .orElseGet(() -> new Result().score(0.0));
    }

    /**
     * Checks the presentation score requirement to get the bonus from this course applied to the final exam.
     *
     * @param achievedPresentationScore presentation score achieved by the student
     * @param coursePresentationScore   presentation score limit of the course that needs to be passed to get the bonus for the final exam
     * @return True if presentation score limit is not set or surpassed, otherwise false.
     */
    public boolean isPresentationScoreSufficientForBonus(double achievedPresentationScore, Integer coursePresentationScore) {
        return coursePresentationScore == null || achievedPresentationScore >= coursePresentationScore;
    }

    /**
     * Calculates the reachable points for a course given its grading scale and exercises.
     *
     * @param gradingScale the grading scale of the course.
     * @param exercises    the exercises of the course.
     * @return the reachable points for a course excluding bonus and optional points.
     */
    public double calculateReachablePoints(GradingScale gradingScale, Set<ExerciseCourseScoreDTO> exercises) {
        Course course = gradingScale != null ? gradingScale.getCourse() : null;
        CourseScoreSettingsDTO settings = course != null ? CourseScoreSettingsDTO.from(course) : new CourseScoreSettingsDTO(2, null);
        return calculateMaxAndReachablePoints(settings, gradingScale, exercises).reachablePoints();
    }

}
