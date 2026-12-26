package de.tum.cit.aet.artemis.plagiarism.web;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastInstructorInCourse;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.api.ExamAccessApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismCaseScoreDTO;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseDetailDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseInfoDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseOverviewDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseVerdictResponseDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismVerdictRequestDTO;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismCaseRepository;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismCaseService;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing Plagiarism Cases.
 */
@Conditional(PlagiarismEnabled.class)
@Lazy
@FeatureUsage(UserFeature.PLAGIARISM_CASES)
@RestController
@RequestMapping("api/plagiarism/")
public class PlagiarismCaseResource {

    private static final String ENTITY_NAME = "plagiarismCase";

    private final CourseRepository courseRepository;

    private final AuthorizationCheckService authenticationCheckService;

    private final UserRepository userRepository;

    private final PlagiarismCaseService plagiarismCaseService;

    private final PlagiarismCaseRepository plagiarismCaseRepository;

    private final ExerciseRepository exerciseRepository;

    private final Optional<ExamAccessApi> examAccessApi;

    private static final Logger log = LoggerFactory.getLogger(PlagiarismCaseResource.class);

    public PlagiarismCaseResource(CourseRepository courseRepository, AuthorizationCheckService authenticationCheckService, UserRepository userRepository,
            PlagiarismCaseService plagiarismCaseService, PlagiarismCaseRepository plagiarismCaseRepository, ExerciseRepository exerciseRepository,
            Optional<ExamAccessApi> examAccessApi) {
        this.courseRepository = courseRepository;
        this.authenticationCheckService = authenticationCheckService;
        this.userRepository = userRepository;
        this.plagiarismCaseService = plagiarismCaseService;
        this.plagiarismCaseRepository = plagiarismCaseRepository;
        this.exerciseRepository = exerciseRepository;
        this.examAccessApi = examAccessApi;
    }

    /**
     * Retrieves the score-relevant information of all plagiarism cases of the course exercises for the course scores view.
     * Team cases are resolved to one entry per team member, as in the course score calculation of the server.
     *
     * @param courseId the id of the course
     * @return the student, exercise, verdict and point deduction of the plagiarism cases of the course
     */
    @FeatureUsage(UserFeature.COURSE_SCORES)
    @GetMapping("courses/{courseId}/plagiarism-cases/for-scores")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<List<PlagiarismCaseScoreDTO>> getPlagiarismCasesForCourseScores(@PathVariable long courseId) {
        log.debug("REST request to get all plagiarism cases for instructor in course with id: {}", courseId);
        var plagiarismCases = plagiarismCaseRepository.findScoreInformationByCourseId(courseId);
        return ResponseEntity.ok(plagiarismCases);
    }

    /**
     * Retrieves all plagiarism cases related to a course for the instructor view.
     *
     * @param courseId the id of the course
     * @return all plagiarism cases of the course
     */
    @GetMapping("courses/{courseId}/plagiarism-cases/for-instructor")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<List<PlagiarismCaseOverviewDTO>> getPlagiarismCasesForCourseForInstructor(@PathVariable long courseId) {
        log.debug("REST request to get all plagiarism cases for instructor in course with id: {}", courseId);
        var plagiarismCases = plagiarismCaseRepository.findOverviewDtosByCourseId(courseId);
        return getPlagiarismCaseOverviewResponseEntity(plagiarismCases);
    }

    /**
     * Retrieves all plagiarism cases related to an exam for the instructor view.
     *
     * @param courseId the course id to which the exam belongs
     * @param examId   the id of the exam
     * @return all plagiarism cases of the course
     */
    @GetMapping("courses/{courseId}/exams/{examId}/plagiarism-cases/for-instructor")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<List<PlagiarismCaseOverviewDTO>> getPlagiarismCasesForExamForInstructor(@PathVariable long courseId, @PathVariable long examId) {
        log.debug("REST request to get all plagiarism cases for instructor in exam with id: {}", examId);
        ExamAccessApi api = examAccessApi.orElseThrow(() -> new ExamApiNotPresentException(ExamAccessApi.class));
        api.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
        var plagiarismCases = plagiarismCaseRepository.findOverviewDtosByExamId(examId);
        return getPlagiarismCaseOverviewResponseEntity(plagiarismCases);
    }

    /**
     * Retrieves the plagiarism case with the given ID for the instructor view.
     *
     * @param courseId         the id of the course
     * @param plagiarismCaseId the id of the plagiarism case
     * @return all plagiarism cases of the course
     */
    @GetMapping("courses/{courseId}/plagiarism-cases/{plagiarismCaseId}/for-instructor")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<PlagiarismCaseDetailDTO> getPlagiarismCaseForInstructor(@PathVariable long courseId, @PathVariable long plagiarismCaseId) {
        log.debug("REST request to get plagiarism case for instructor with id: {}", plagiarismCaseId);
        validatePlagiarismCaseCourse(plagiarismCaseId, courseId);
        var plagiarismCase = plagiarismCaseRepository.findDetailDtoByIdElseThrow(plagiarismCaseId);
        return ResponseEntity.ok(getPlagiarismCaseDetailResponse(plagiarismCase));
    }

    /**
     * GET /courses/{courseId}/exercises/{exerciseId}/plagiarism-cases-count : Counts the number of plagiarism cases for the given exercise.
     *
     * @param courseId   the id of the course
     * @param exerciseId the id of the exercise
     * @return the ResponseEntity with status 200 (OK) and with body the number of plagiarism cases for the given exercise
     */
    @GetMapping("courses/{courseId}/exercises/{exerciseId}/plagiarism-cases-count")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<Long> getNumberOfPlagiarismCasesForExercise(@PathVariable long courseId, @PathVariable long exerciseId) {
        log.debug("REST request to get number of plagiarism cases for exercise with id: {}", exerciseId);
        // the role of the user in the course only covers the exercise if it belongs to the course
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        if (!Long.valueOf(courseId).equals(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId())) {
            throw new ConflictException("Exercise with id " + exerciseId + " is not related to the given course id " + courseId, ENTITY_NAME, "courseMismatch");
        }
        return ResponseEntity.ok(plagiarismCaseRepository.countByExerciseId(exerciseId));
    }

    /**
     * Update the verdict of the plagiarism case with the given ID.
     *
     * @param courseId             the id of the course
     * @param plagiarismCaseId     the id of the plagiarism case
     * @param plagiarismVerdictDTO the verdict of the plagiarism case
     * @return the updated plagiarism case
     */
    @PutMapping("courses/{courseId}/plagiarism-cases/{plagiarismCaseId}/verdict")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<PlagiarismCaseVerdictResponseDTO> savePlagiarismCaseVerdict(@PathVariable long courseId, @PathVariable long plagiarismCaseId,
            @Valid @RequestBody PlagiarismVerdictRequestDTO plagiarismVerdictDTO) {
        log.debug("REST request to save plagiarism verdict for plagiarism case with id: {}", plagiarismCaseId);
        validatePlagiarismCaseCourse(plagiarismCaseId, courseId);
        var plagiarismCase = plagiarismCaseService.updatePlagiarismCaseVerdict(plagiarismCaseId, plagiarismVerdictDTO);
        return ResponseEntity.ok(PlagiarismCaseVerdictResponseDTO.ofVerdict(plagiarismCase));
    }

    /**
     * Retrieves the plagiarismCase related to an exercise for the student if the plagiarism comparison was confirmed and the student was notified
     *
     * @param courseId   the id of the course
     * @param exerciseId the id of the exercise
     * @return the ResponseEntity with status 200 (OK) and with body the plagiarism case info for the exercise and student if and only if the comparison was confirmed
     *         and the student was notified, otherwise status 204 (No Content)
     */
    @GetMapping("courses/{courseId}/exercises/{exerciseId}/plagiarism-case")
    @ApiResponse(responseCode = "200", description = "The plagiarism case the student was notified about.")
    @ApiResponse(responseCode = "204", description = "The student was not notified about a plagiarism case in this exercise.", content = @Content)
    @EnforceAtLeastStudent
    public ResponseEntity<PlagiarismCaseInfoDTO> getPlagiarismCaseForExerciseForStudent(@PathVariable long courseId, @PathVariable long exerciseId) {
        log.debug("REST request to all plagiarism cases for student and exercise with id: {}", exerciseId);
        Course course = courseRepository.findByIdElseThrow(courseId);
        var user = userRepository.getUserWithAuthorities();
        authenticationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, user);

        return plagiarismCaseService.getPlagiarismCaseInfoForExerciseAndUser(exerciseId, user.getId()).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * Retrieves plagiarismCases related to given exercise ids for the student for the exercises where the plagiarism comparison was confirmed and the student was notified
     *
     * @param courseId    the id of the course
     * @param exerciseIds the ids of the exercises
     * @return a list of plagiarism case id and verdict values for the exercises only for the exercises where the comparison was confirmed and the student was notified
     */
    @GetMapping("courses/{courseId}/plagiarism-cases")
    @EnforceAtLeastStudent
    public ResponseEntity<Map<Long, PlagiarismCaseInfoDTO>> getPlagiarismCasesForExercisesForStudent(@PathVariable long courseId,
            @RequestParam(name = "exerciseId") Set<Long> exerciseIds) {
        log.debug("REST request to all plagiarism cases for student and exercises with ids: {}", exerciseIds);
        Course course = courseRepository.findByIdElseThrow(courseId);
        var user = userRepository.getUserWithAuthorities();
        authenticationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, user);

        List<PlagiarismCase> plagiarismCasePerExerciseList = plagiarismCaseRepository.findByStudentIdAndExerciseIdsWithPost(user.getId(), exerciseIds);
        for (PlagiarismCase plagiarismCase : plagiarismCasePerExerciseList) {
            var plagiarismCaseCourse = plagiarismCase.getExercise().getCourseViaExerciseGroupOrCourseMember();
            if (!plagiarismCaseCourse.getId().equals(courseId)) {
                throw new ConflictException("Plagiarism case with id " + plagiarismCase.getId() + " is not related to the given course id " + courseId, ENTITY_NAME,
                        "courseMismatch");
            }
        }
        Map<Long, PlagiarismCaseInfoDTO> plagiarismCaseInfoDTOs = plagiarismCasePerExerciseList.stream()
                // the following line is already checked in the SQL statement, but we want to ensure it 100%
                .filter(plagiarismCase -> plagiarismCase.getPost() != null)
                .collect(Collectors.toMap(plagiarismCase -> plagiarismCase.getExercise().getId(),
                        plagiarismCase -> new PlagiarismCaseInfoDTO(plagiarismCase.getId(), plagiarismCase.getVerdict(), plagiarismCase.isCreatedByContinuousPlagiarismControl()),
                        (case1, case2) -> case1));

        return ResponseEntity.ok(plagiarismCaseInfoDTOs);
    }

    private ResponseEntity<List<PlagiarismCaseOverviewDTO>> getPlagiarismCaseOverviewResponseEntity(List<PlagiarismCaseOverviewDTO> plagiarismCases) {
        return ResponseEntity.ok(plagiarismCases);
    }

    private void validatePlagiarismCaseCourse(long plagiarismCaseId, long courseId) {
        Long plagiarismCaseCourseId = plagiarismCaseRepository.findCourseIdByIdElseThrow(plagiarismCaseId);
        if (!Objects.equals(plagiarismCaseCourseId, courseId)) {
            throw new ConflictException("Plagiarism case with id " + plagiarismCaseId + " is not related to the given course id " + courseId, ENTITY_NAME, "courseMismatch");
        }
    }

    private PlagiarismCaseDetailDTO getPlagiarismCaseDetailResponse(PlagiarismCaseDetailDTO plagiarismCase) {
        var plagiarismSubmissions = plagiarismCaseRepository.findSubmissionDtosByPlagiarismCaseId(plagiarismCase.id());
        return new PlagiarismCaseDetailDTO(plagiarismCase.id(), plagiarismCase.exercise(), plagiarismCase.student(), plagiarismCase.post(), plagiarismCase.verdict(),
                plagiarismCase.verdictDate(), plagiarismCase.verdictBy(), plagiarismCase.plagiarismSubmissionCount(), plagiarismCase.createdByContinuousPlagiarismControl(),
                plagiarismCase.verdictMessage(), plagiarismCase.verdictPointDeduction(), plagiarismSubmissions);
    }

    /**
     * Retrieves the plagiarism case with the given ID for the student view.
     *
     * @param courseId         the id of the course
     * @param plagiarismCaseId the id of the plagiarism case
     * @return all plagiarism cases of the course
     */
    @GetMapping("courses/{courseId}/plagiarism-cases/{plagiarismCaseId}/for-student")
    @EnforceAtLeastStudent
    public ResponseEntity<PlagiarismCaseDetailDTO> getPlagiarismCaseForStudent(@PathVariable long courseId, @PathVariable long plagiarismCaseId) {
        log.debug("REST request to get plagiarism case for student with id: {}", plagiarismCaseId);
        Course course = courseRepository.findByIdElseThrow(courseId);
        User user = userRepository.getUserWithAuthorities();
        authenticationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, user);

        var plagiarismCase = plagiarismCaseRepository.findDetailDtoByIdElseThrow(plagiarismCaseId);
        // Students get the same answer as for a nonexistent case, so they cannot find out about cases of others or cases they were not notified about yet.
        // These checks come before the course check for the same reason.
        boolean isOnlyStudent = authenticationCheckService.isOnlyStudentInCourse(course, user);
        if (plagiarismCase.student() == null || !Objects.equals(plagiarismCase.student().login(), user.getLogin())) {
            if (isOnlyStudent) {
                throw new EntityNotFoundException(ENTITY_NAME, plagiarismCaseId);
            }
            throw new AccessForbiddenException("Students only have access to plagiarism cases by which they are affected");
        }
        if (plagiarismCase.post() == null) {
            if (isOnlyStudent) {
                throw new EntityNotFoundException(ENTITY_NAME, plagiarismCaseId);
            }
            throw new AccessForbiddenException("The plagiarism case has not been communicated to the student yet");
        }
        validatePlagiarismCaseCourse(plagiarismCaseId, courseId);

        return ResponseEntity.ok(getPlagiarismCaseDetailResponse(plagiarismCase));
    }
}
