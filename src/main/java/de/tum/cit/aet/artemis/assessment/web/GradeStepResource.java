package de.tum.cit.aet.artemis.assessment.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.GradeStep;
import de.tum.cit.aet.artemis.assessment.domain.GradeType;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.dto.GradeDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradeStepDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradeStepsDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradingScaleSettingsDTO;
import de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository;
import de.tum.cit.aet.artemis.core.config.openapi.NullableSuccessBody;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.api.ExamRepositoryApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.plagiarism.api.PlagiarismCaseApi;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;

/**
 * REST controller for managing grade steps of a grading scale
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.GRADING_KEYS)
@RestController
@RequestMapping("api/assessment/")
public class GradeStepResource {

    private static final Logger log = LoggerFactory.getLogger(GradeStepResource.class);

    private final AuthorizationCheckService authCheckService;

    private final GradingScaleRepository gradingScaleRepository;

    private final CourseRepository courseRepository;

    private final Optional<ExamRepositoryApi> examRepositoryApi;

    private final UserRepository userRepository;

    private final Optional<PlagiarismCaseApi> plagiarismCaseApi;

    private final StudentParticipationRepository studentParticipationRepository;

    public GradeStepResource(GradingScaleRepository gradingScaleRepository, AuthorizationCheckService authCheckService, CourseRepository courseRepository,
            Optional<ExamRepositoryApi> examRepositoryApi, UserRepository userRepository, Optional<PlagiarismCaseApi> plagiarismCaseApi,
            StudentParticipationRepository studentParticipationRepository) {
        this.gradingScaleRepository = gradingScaleRepository;
        this.authCheckService = authCheckService;
        this.courseRepository = courseRepository;
        this.examRepositoryApi = examRepositoryApi;
        this.userRepository = userRepository;
        this.plagiarismCaseApi = plagiarismCaseApi;
        this.studentParticipationRepository = studentParticipationRepository;
    }

    /**
     * GET /courses/{courseId}/grading-scale/grade-steps : Find all grade steps for the grading scale of a course
     *
     * @param courseId the course to which the grading scale belongs
     * @return the ResponseEntity with status 200 (OK) and with body the grade steps, or with an empty body if the course has no grading scale
     */
    @FeatureUsage(UserFeature.STUDENT_COURSE_STATISTICS)
    @GetMapping("courses/{courseId}/grading-scale/grade-steps")
    @EnforceAtLeastStudent
    @NullableSuccessBody
    public ResponseEntity<GradeStepsDTO> getAllGradeStepsForCourse(@PathVariable Long courseId) {
        log.debug("REST request to get all grade steps for course: {}", courseId);
        Course course = courseRepository.findByIdElseThrow(courseId);
        authCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, null);
        Optional<GradingScaleSettingsDTO> gradingScale = gradingScaleRepository.findSettingsByCourseId(courseId);
        if (gradingScale.isEmpty()) {
            return ResponseEntity.ok(null);
        }
        GradeStepsDTO gradeStepsDTO = prepareGradeStepsDTO(gradingScale.get(), course.getMaxPoints(), course.getTitle());
        return ResponseEntity.ok(gradeStepsDTO);
    }

    /**
     * GET /courses/{courseId}/exams/{examId}/grading-scale/grade-steps : Find all grade steps for the grading scale of an exam
     *
     * @param courseId the course to which the exam belongs
     * @param examId   the exam to which the grading scale belongs
     * @return ResponseEntity with status 200 (Ok) with body a list of grade steps if the grading scale exists and 404 (Not found) otherwise
     */
    @FeatureUsage(UserFeature.EXAM_RESULTS)
    @GetMapping("courses/{courseId}/exams/{examId}/grading-scale/grade-steps")
    @EnforceAtLeastStudent
    public ResponseEntity<GradeStepsDTO> getAllGradeStepsForExam(@PathVariable Long courseId, @PathVariable Long examId) {
        log.debug("REST request to get all grade steps for exam: {}", examId);
        ExamRepositoryApi api = examRepositoryApi.orElseThrow(() -> new ExamApiNotPresentException(ExamRepositoryApi.class));

        Course course = courseRepository.findByIdElseThrow(courseId);
        Exam exam = api.findByIdElseThrow(examId);
        if (!courseId.equals(exam.getCourse().getId())) {
            throw new AccessForbiddenException("The exam does not belong to the course");
        }
        authCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, null);
        GradingScaleSettingsDTO gradingScale = gradingScaleRepository.findSettingsByExamId(examId)
                .orElseThrow(() -> new EntityNotFoundException("Grading scale of exam " + examId + " not found"));
        if (exam.getExamMode().isReal() && !exam.resultsPublished()) {
            throw new AccessForbiddenException();
        }
        GradeStepsDTO gradeStepsDTO = prepareGradeStepsDTO(gradingScale, exam.getExamMaxPoints(), exam.getTitle());
        return ResponseEntity.ok(gradeStepsDTO);
    }

    private GradeStepsDTO prepareGradeStepsDTO(GradingScaleSettingsDTO gradingScale, Integer maxPoints, String title) {
        Set<GradeStepDTO> gradeSteps = gradingScaleRepository.findGradeStepsByGradingScaleId(gradingScale.id());
        String plagiarismGrade = Objects.requireNonNullElse(gradingScale.plagiarismGrade(), GradingScale.DEFAULT_PLAGIARISM_GRADE);
        String noParticipationGrade = Objects.requireNonNullElse(gradingScale.noParticipationGrade(), GradingScale.DEFAULT_NO_PARTICIPATION_GRADE);
        return new GradeStepsDTO(title, gradingScale.gradeType(), gradeSteps, maxPoints, plagiarismGrade, noParticipationGrade, gradingScale.presentationsNumber(),
                gradingScale.presentationsWeight());
    }

    /**
     * GET /courses/{courseId}/grading-scale/grade-steps/match-grade-step : Find a grade step for the grading scale of a course by grade percentage
     *
     * @param courseId        the course to which the grading scale belongs
     * @param gradePercentage the overall percentage to match to the course grading scale
     * @param bonusPercentage the percentage of attainable points earned, used for bonus scales when supplied
     * @return the ResponseEntity with status 200 (OK) and with body the grade, or with an empty body if the course has no grading scale
     */
    @FeatureUsage(UserFeature.STUDENT_COURSE_STATISTICS)
    @GetMapping("courses/{courseId}/grading-scale/match-grade-step")
    @EnforceAtLeastStudent
    @NullableSuccessBody
    public ResponseEntity<GradeDTO> getGradeStepByPercentageForCourse(@PathVariable Long courseId, @RequestParam Double gradePercentage,
            @RequestParam(required = false) Double bonusPercentage) {
        log.debug("REST request to get grade step for grade percentage {} for course: {}", gradePercentage, courseId);
        Course course = courseRepository.findByIdElseThrow(courseId);
        User user = userRepository.getUserWithAuthorities();
        authCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, user);
        Optional<GradingScale> optionalGradingScale = gradingScaleRepository.findByCourseId(courseId);
        if (optionalGradingScale.isEmpty()) {
            return ResponseEntity.ok(null);
        }
        GradingScale gradingScale = optionalGradingScale.get();
        GradeStep gradeStep;
        if (!studentParticipationRepository.existsByCourseIdAndStudentId(courseId, user.getId())) {
            gradeStep = new GradeStep();
            gradeStep.setGradeName(gradingScale.getNoParticipationGradeOrDefault());
        }
        else if (plagiarismCaseApi.isPresent() && plagiarismCaseApi.get().existsByCourseIdAndStudentIdAndVerdict(courseId, user.getId(), PlagiarismVerdict.PLAGIARISM)) {
            gradeStep = new GradeStep();
            gradeStep.setGradeName(gradingScale.getPlagiarismGradeOrDefault());
        }
        else {
            double percentage = gradingScale.getGradeType() == GradeType.BONUS && bonusPercentage != null ? bonusPercentage : gradePercentage;
            gradeStep = gradingScaleRepository.matchPercentageToGradeStep(percentage, gradingScale);
        }
        GradeDTO gradeDTO = new GradeDTO(gradeStep.getGradeName(), gradeStep.getIsPassingGrade(), gradingScale.getGradeType());
        return ResponseEntity.ok(gradeDTO);
    }

    /**
     * GET /courses/{courseId}/exams/{examId}/grading-scale/grade-steps/match-grade-step : Find a grade step for the grading scale of a course by grade percentage
     *
     * @param courseId        the course to which the exam belongs
     * @param examId          the exam to which the grading scale belongs
     * @param gradePercentage the grade percentage the has to be mapped to a grade step
     * @return the ResponseEntity with status 200 (OK) and with body the grade, or with an empty body if the exam has no grading scale
     */
    @FeatureUsage(UserFeature.EXAM_RESULTS)
    @GetMapping("courses/{courseId}/exams/{examId}/grading-scale/match-grade-step")
    @EnforceAtLeastStudent
    @NullableSuccessBody
    public ResponseEntity<GradeDTO> getGradeStepByPercentageForExam(@PathVariable Long courseId, @PathVariable Long examId, @RequestParam Double gradePercentage) {
        log.debug("REST request to get grade step for grade percentage {} for exam: {}", gradePercentage, examId);
        ExamRepositoryApi api = examRepositoryApi.orElseThrow(() -> new ExamApiNotPresentException(ExamRepositoryApi.class));

        Course course = courseRepository.findByIdElseThrow(courseId);
        authCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, null);
        Exam exam = api.findByIdElseThrow(examId);
        if (!courseId.equals(exam.getCourse().getId())) {
            throw new AccessForbiddenException("The exam does not belong to the course");
        }
        Optional<GradingScale> gradingScale = gradingScaleRepository.findByExamId(examId);
        if (gradingScale.isEmpty()) {
            return ResponseEntity.ok(null);
        }
        else if (!exam.resultsPublished()) {
            throw new AccessForbiddenException();
        }
        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(gradePercentage, gradingScale.get());
        GradeDTO gradeDTO = new GradeDTO(gradeStep.getGradeName(), gradeStep.getIsPassingGrade(), gradeStep.getGradingScale().getGradeType());
        return ResponseEntity.ok(gradeDTO);
    }
}
