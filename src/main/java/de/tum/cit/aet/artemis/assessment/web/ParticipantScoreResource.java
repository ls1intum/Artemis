package de.tum.cit.aet.artemis.assessment.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.dto.score.CourseScoreRowDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.CourseScoreSummaryDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScoreDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageRequestDTO;
import de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository;
import de.tum.cit.aet.artemis.assessment.service.AssessmentScoreService;
import de.tum.cit.aet.artemis.assessment.service.CourseScoreCalculationService;
import de.tum.cit.aet.artemis.assessment.service.CourseScoreTable;
import de.tum.cit.aet.artemis.assessment.service.ScorePageService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastInstructorInCourse;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.api.ExamRepositoryApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeInformationDTO;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeOverviewDTO;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentDTO;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository.FeatureBonusSum;

@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.COURSE_SCORES)
@RestController
@RequestMapping("api/assessment/")
public class ParticipantScoreResource {

    private static final Logger log = LoggerFactory.getLogger(ParticipantScoreResource.class);

    private final AssessmentScoreService assessmentScoreService;

    private final AuthorizationCheckService authorizationCheckService;

    private final Optional<ExamRepositoryApi> examRepositoryApi;

    private final CourseRepository courseRepository;

    private final StudentParticipationRepository studentParticipationRepository;

    private final UserRepository userRepository;

    private final GradingScaleRepository gradingScaleRepository;

    private final ScorePageService scorePageService;

    private final CourseScoreCalculationService courseScoreCalculationService;

    public ParticipantScoreResource(AuthorizationCheckService authorizationCheckService, CourseRepository courseRepository, Optional<ExamRepositoryApi> examRepositoryApi,
            AssessmentScoreService assessmentScoreService, StudentParticipationRepository studentParticipationRepository, UserRepository userRepository,
            GradingScaleRepository gradingScaleRepository, CourseScoreCalculationService courseScoreCalculationService, ScorePageService scorePageService) {
        this.scorePageService = scorePageService;
        this.authorizationCheckService = authorizationCheckService;
        this.courseRepository = courseRepository;
        this.examRepositoryApi = examRepositoryApi;
        this.assessmentScoreService = assessmentScoreService;
        this.studentParticipationRepository = studentParticipationRepository;
        this.userRepository = userRepository;
        this.gradingScaleRepository = gradingScaleRepository;
        this.courseScoreCalculationService = courseScoreCalculationService;
    }

    /**
     * Returns course totals from the latest eligible rated results. The course scores page computes grades from submissions and results.
     *
     * @param courseId the id of the course for which to calculate the course scores
     * @return list of scores for every member of the course
     */
    @GetMapping("courses/{courseId}/course-scores")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<List<ScoreDTO>> getScoresOfCourse(@PathVariable Long courseId) {
        long start = System.currentTimeMillis();
        log.debug("REST request to get course scores for course : {}", courseId);
        Course course = courseRepository.findByIdElseThrow(courseId);
        List<ScoreDTO> scoreDTOS = assessmentScoreService.calculateCourseScores(course);
        log.info("getScoresOfCourse took {}ms", System.currentTimeMillis() - start);
        return ResponseEntity.ok().body(scoreDTOS);
    }

    /**
     * Returns exam totals from the latest eligible rated results. The exam scores page computes grades from submissions and results.
     *
     * @param examId the id of the exam for which to calculate the exam scores
     * @return list of scores for every registered user in the exam or 404 not found if scores are empty
     */
    @FeatureUsage(UserFeature.EXAM_SCORES)
    @GetMapping("exams/{examId}/exam-scores")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<List<ScoreDTO>> getScoresOfExam(@PathVariable Long examId) {
        long start = System.currentTimeMillis();
        log.debug("REST request to get exam scores for exam : {}", examId);
        ExamRepositoryApi api = examRepositoryApi.orElseThrow(() -> new ExamApiNotPresentException(ExamRepositoryApi.class));

        Exam exam = api.findByIdElseThrow(examId);
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.INSTRUCTOR, exam.getCourse(), null);
        List<ScoreDTO> scoreDTOS = assessmentScoreService.calculateExamScores(exam, api.findExamScoreParticipants(examId));
        log.info("getScoresOfExam took {}ms", System.currentTimeMillis() - start);
        return scoreDTOS.isEmpty() ? ResponseEntity.notFound().build() : ResponseEntity.ok().body(scoreDTOS);
    }

    /**
     * GET /courses/:courseId/grade-scores : get all grade information (scores) for a course
     * <p>
     * Only grade-relevant results count. An unrated assessment of a late submission does not award points.
     * Users who currently hold a teaching role (tutor, editor or instructor) in the course are excluded, so that the course scores view, its statistics (average,
     * median, standard deviation) and its export only contain students. Users without any role in the course (e.g. students who left it later) are kept.
     *
     * @param courseId The id of the course
     * @return a {@link CourseGradeInformationDTO}
     */
    @GetMapping("courses/{courseId}/grade-scores")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<CourseGradeInformationDTO> getGradeScoresForCourse(@PathVariable long courseId) {
        return ResponseEntity.ok(loadCourseGrades(courseId).details());
    }

    /**
     * Returns the compact grade rows used by the course scores page with the same roster as the detailed endpoint.
     *
     * @param courseId course to calculate grades for
     * @return grade overview excluding current teaching staff
     */
    @GetMapping("courses/{courseId}/grade-scores/overview")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<CourseGradeOverviewDTO> getGradeOverviewForCourse(@PathVariable long courseId) {
        return ResponseEntity.ok(CourseGradeOverviewDTO.of(loadCourseGrades(courseId).details()));
    }

    /**
     * Returns one page of course results to an instructor. The export loads full details separately.
     *
     * @param courseId course the instructor manages
     * @param request  filters, sort order and requested page
     * @return the matching rows and, on a fresh calculation, statistics for the complete roster
     */
    @PostMapping("courses/{courseId}/grade-scores/page")
    @UsageInteraction(FeatureInteraction.VIEW)
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ScorePageDTO<CourseScoreRowDTO, CourseScoreSummaryDTO>> getCourseScorePage(@PathVariable long courseId, @Valid @RequestBody ScorePageRequestDTO request) {
        var viewer = userRepository.findCourseAccessByLogin(userRepository.getCurrentUserLogin(), courseId, CourseRole.valuesAtLeast(CourseRole.INSTRUCTOR))
                .filter(user -> user.hasRequiredRole() || authorizationCheckService.isCurrentUserAdminAccessEnabled()).orElseThrow(AccessForbiddenException::new);
        return ResponseEntity
                .ok(scorePageService.page(viewer.id(), "course:" + courseId, request, CourseScoreRowDTO.class, () -> CourseScoreTable.table(loadCourseGrades(courseId).rows()),
                        row -> CourseScoreTable.matches(request, row), CourseScoreTable.order(request.sort()), Comparator.comparingLong(row -> row.student().id())));
    }

    private record CourseGrades(Set<CourseGradeScoreDTO> grades, List<CourseScoreRowDTO> rows, Map<Long, Double> featureBonusPoints) {

        CourseGradeInformationDTO details() {
            return new CourseGradeInformationDTO(grades, rows.stream().map(CourseScoreRowDTO::student).toList(),
                    rows.stream().collect(Collectors.toMap(row -> row.student().id(), CourseScoreRowDTO::points)), featureBonusPoints);
        }
    }

    private CourseGrades loadCourseGrades(long courseId) {
        log.info("REST request to get grade scores for Course {}", courseId);
        long start = System.nanoTime();
        Set<Long> teachingStaffIds = userRepository.findIdsOfTeachingStaffByCourseId(courseId);
        Set<CourseGradeScoreDTO> gradeScores = studentParticipationRepository.findGradeScoresForAllExercisesForCourse(courseId).stream()
                .filter(grade -> !teachingStaffIds.contains(grade.userId())).collect(Collectors.toSet());
        Set<Long> userIds = gradeScores.stream().map(CourseGradeScoreDTO::userId).collect(Collectors.toSet());
        Map<Long, Double> featureBonusPoints = studentParticipationRepository.findFeatureBonusSumsByCourseId(courseId).stream()
                .filter(bonus -> !teachingStaffIds.contains(bonus.studentId())).collect(Collectors.toMap(FeatureBonusSum::studentId, FeatureBonusSum::points));
        userIds.addAll(featureBonusPoints.keySet());
        List<StudentDTO> students = userIds.isEmpty() ? List.of() : userRepository.findAllStudentsByIdIn(userIds);
        log.info("Found {} grade scores, {} students, in {}", gradeScores.size(), students.size(), TimeLogUtil.formatDurationFrom(start));

        if (students.isEmpty()) {
            return new CourseGrades(gradeScores, List.of(), featureBonusPoints);
        }
        var course = courseRepository.findByIdElseThrow(courseId);
        var gradingScale = gradingScaleRepository.findByCourseId(courseId).orElse(null);
        return new CourseGrades(gradeScores, courseScoreCalculationService.calculateInstructorCourseScores(course, gradingScale, gradeScores, students), featureBonusPoints);
    }
}
