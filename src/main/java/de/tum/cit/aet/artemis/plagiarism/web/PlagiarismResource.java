package de.tum.cit.aet.artemis.plagiarism.web;

import java.util.Objects;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastEditorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparisonSide;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismComparisonDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismComparisonStatusDTO;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismCaseRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismComparisonRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismResultRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismSubmissionRepository;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismService;

/**
 * REST controller for managing Plagiarism Cases.
 */
@Conditional(PlagiarismEnabled.class)
@Lazy
@FeatureUsage(UserFeature.PLAGIARISM_CHECKS)
@RestController
@RequestMapping("api/plagiarism/")
public class PlagiarismResource {

    private static final String PLAGIARISM_COMPARISON_ENTITY_NAME = "PlagiarismComparison";

    private final CourseRepository courseRepository;

    private final AuthorizationCheckService authCheckService;

    private final UserRepository userRepository;

    private static final Logger log = LoggerFactory.getLogger(PlagiarismResource.class);

    private final PlagiarismComparisonRepository plagiarismComparisonRepository;

    private final PlagiarismSubmissionRepository plagiarismSubmissionRepository;

    private final PlagiarismService plagiarismService;

    private final PlagiarismResultRepository plagiarismResultRepository;

    private final PlagiarismCaseRepository plagiarismCaseRepository;

    // correspond to the translation files (suffix) used in the client
    private static final String YOUR_SUBMISSION = "Your submission";

    private static final String OTHER_SUBMISSION = "Other submission";

    public PlagiarismResource(PlagiarismComparisonRepository plagiarismComparisonRepository, PlagiarismSubmissionRepository plagiarismSubmissionRepository,
            CourseRepository courseRepository, AuthorizationCheckService authCheckService, UserRepository userRepository, PlagiarismService plagiarismService,
            PlagiarismResultRepository plagiarismResultRepository, PlagiarismCaseRepository plagiarismCaseRepository) {
        this.plagiarismComparisonRepository = plagiarismComparisonRepository;
        this.plagiarismSubmissionRepository = plagiarismSubmissionRepository;
        this.courseRepository = courseRepository;
        this.authCheckService = authCheckService;
        this.userRepository = userRepository;
        this.plagiarismService = plagiarismService;
        this.plagiarismResultRepository = plagiarismResultRepository;
        this.plagiarismCaseRepository = plagiarismCaseRepository;
    }

    /**
     * Update the status of the plagiarism comparison with the given ID.
     * I.e. An editor or instructor sees a possible plagiarism case for the first time and decides if it should be further examined, or if it is not a plagiarism.
     *
     * @param comparisonId of the plagiarism comparison to update the status of
     * @param courseId     the id of the course
     * @param statusDTO    new status for the given comparison
     * @return the ResponseEntity with status 200 (Ok) or with status 400 (Bad Request) if the parameters are invalid
     */
    @PutMapping("courses/{courseId}/plagiarism-comparisons/{comparisonId}/status")
    @EnforceAtLeastEditorInCourse
    public ResponseEntity<Void> updatePlagiarismComparisonStatus(@PathVariable("courseId") long courseId, @PathVariable("comparisonId") long comparisonId,
            @Valid @RequestBody PlagiarismComparisonStatusDTO statusDTO) {
        log.info("REST request to update the status {} of the plagiarism comparison with id: {}", statusDTO.status(), comparisonId);
        var comparison = plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(comparisonId);
        var exercise = comparison.getPlagiarismResult().getExercise();
        var comparisonCourseId = plagiarismComparisonRepository.findCourseIdByIdElseThrow(comparisonId);
        if (!Objects.equals(comparisonCourseId, courseId)) {
            throw new BadRequestAlertException("The courseId does not belong to the given comparisonId", PLAGIARISM_COMPARISON_ENTITY_NAME, "idMismatch");
        }

        if (exercise.isTeamMode()) {
            throw new BadRequestAlertException("Updating the plagiarism status is not allowed for team exercises.", PLAGIARISM_COMPARISON_ENTITY_NAME, "noTeamExercise");
        }

        plagiarismService.updatePlagiarismComparisonStatus(comparisonId, statusDTO.status());
        log.info("Finished updating the status {} of the plagiarism comparison with id: {}", statusDTO.status(), comparisonId);
        return ResponseEntity.ok().build();
    }

    /**
     * Retrieves the plagiarismComparison specified by its ID.
     * If a studentLogin is passed the comparison is anonymized
     *
     * @param courseId     the id of the course
     * @param comparisonId the id of the PlagiarismComparison
     * @return the PlagiarismComparison
     * @throws EntityNotFoundException if a student is not affected by the comparison or was not notified about it yet, like for a nonexistent comparison
     */
    @GetMapping("courses/{courseId}/plagiarism-comparisons/{comparisonId}/for-split-view")
    @EnforceAtLeastStudent
    public ResponseEntity<PlagiarismComparisonDTO> getPlagiarismComparisonForSplitView(@PathVariable("courseId") long courseId, @PathVariable("comparisonId") Long comparisonId) {
        Course course = courseRepository.findByIdElseThrow(courseId);
        User user = userRepository.getUserWithAuthorities();
        authCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, user);

        var comparison = plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(comparisonId);
        // Read one side at a time: both element lists are bags, and a single query cannot fetch two of those.
        var submissionA = plagiarismSubmissionRepository.findWithElementsByComparisonIdAndSide(comparisonId, PlagiarismComparisonSide.FIRST).orElse(null);
        var submissionB = plagiarismSubmissionRepository.findWithElementsByComparisonIdAndSide(comparisonId, PlagiarismComparisonSide.SECOND).orElse(null);

        // Students get the same answer as for a nonexistent comparison, so they cannot find out about comparisons of others or comparisons they were not notified about yet.
        // These checks come before the course check for the same reason.
        if (authCheckService.isOnlyStudentInCourse(course, user)) {
            // Note: this calls also checks that the student is allowed to see the complaint, and throws otherwise
            checkStudentAccess(submissionA, submissionB, user.getLogin(), comparisonId);
            // the comparison is only shown once the instructors have communicated the case to the student
            if (!plagiarismCaseRepository.existsCommunicatedCaseForComparisonAndUser(comparisonId, user.getLogin())) {
                throw new EntityNotFoundException(PLAGIARISM_COMPARISON_ENTITY_NAME, comparisonId);
            }
        }

        var comparisonCourseId = plagiarismComparisonRepository.findCourseIdByIdElseThrow(comparisonId);
        if (!Objects.equals(comparisonCourseId, courseId)) {
            throw new BadRequestAlertException("The courseId does not belong to the given comparisonId", PLAGIARISM_COMPARISON_ENTITY_NAME, "idMismatch");
        }

        return ResponseEntity.ok(PlagiarismComparisonDTO.fromComparison(comparison, submissionA, submissionB));
    }

    /**
     * Check if the passed userLogin is related to the plagiarism comparison. If this is not the case, the user is not allowed to access.
     * Also anonymizes the comparison for the student view.
     * A student should not have sensitive information (e.g. the userLogin of the other student)
     *
     * @param submissionA  the first submission in the comparison
     * @param submissionB  the second submission in the comparison
     * @param userLogin    of the student asking to see their plagiarism comparison.
     * @param comparisonId the id of the comparison, for the answer if the student is not related to it
     */
    private void checkStudentAccess(PlagiarismSubmission submissionA, PlagiarismSubmission submissionB, String userLogin, long comparisonId) {
        if (Objects.equals(submissionA.getStudentLogin(), userLogin)) {
            submissionA.setStudentLogin(YOUR_SUBMISSION);
            submissionB.setStudentLogin(OTHER_SUBMISSION);
        }
        else if (Objects.equals(submissionB.getStudentLogin(), userLogin)) {
            submissionA.setStudentLogin(OTHER_SUBMISSION);
            submissionB.setStudentLogin(YOUR_SUBMISSION);
        }
        else {
            throw new EntityNotFoundException(PLAGIARISM_COMPARISON_ENTITY_NAME, comparisonId);
        }
    }

    /**
     * Cleans up plagiarism results and comparisons
     * If deleteAll is set to true, all plagiarism results belonging to the exercise are deleted, otherwise only plagiarism comparisons or with status DENIED or CONFIRMED are
     * deleted and old results are deleted as well, except their comparisons that are the evidence for a plagiarism case with a verdict.
     *
     * @param exerciseId         the id of the exercise
     * @param plagiarismResultId the id of plagiarism result
     * @param deleteAll          optional parameter whether all plagiarism results belonging to the exercise and all dependent data should be deleted
     * @return the ResponseEntity with status 200 (Ok) or with status 400 (Bad Request) if the parameters are invalid
     */
    @DeleteMapping("exercises/{exerciseId}/plagiarism-results/{plagiarismResultId}/plagiarism-comparisons")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<Void> deletePlagiarismComparisons(@PathVariable("exerciseId") long exerciseId, @PathVariable("plagiarismResultId") long plagiarismResultId,
            @RequestParam() boolean deleteAll) {
        log.info("REST request to clean up plagiarism comparisons for exercise with id: {}", exerciseId);
        if (deleteAll) {
            // delete all elements for the given exercise
            plagiarismResultRepository.deletePlagiarismResultsByExerciseId(exerciseId);
        }
        else {
            if (!plagiarismResultRepository.existsByIdAndExerciseId(plagiarismResultId, exerciseId)) {
                throw new ConflictException("The plagiarism result does not belong to the exercise", "PlagiarismResult", "exerciseMismatch");
            }
            // delete all plagiarism comparisons which are not approved or denied
            plagiarismComparisonRepository.deletePlagiarismComparisonsByPlagiarismResultIdAndStatus(plagiarismResultId, PlagiarismStatus.NONE);
            // also clean up the older plagiarism results, but keep the comparisons that are the evidence for verdicts
            plagiarismResultRepository.findIdsByExerciseIdAndIdLessThan(exerciseId, plagiarismResultId).forEach(plagiarismService::deletePlagiarismResultKeepingEvidenceOfVerdicts);
        }
        return ResponseEntity.ok().build();
    }

    /**
     * GET /exercises/:exerciseId/potential-plagiarism-count : get the number of potential plagiarism cases for the given exercise
     * This endpoint returns the number of plagiarism submissions for the given exercise excluding submissions of deleted users.
     *
     * @param exerciseId the id of the exercise
     * @return the ResponseEntity with status 200 (OK) and with body the number of plagiarism results
     */
    @GetMapping("exercises/{exerciseId}/potential-plagiarism-count")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<Long> getNumberOfPotentialPlagiarismCasesForExercise(@PathVariable("exerciseId") long exerciseId) {
        return ResponseEntity.ok(plagiarismService.getNumberOfPotentialPlagiarismCasesForExercise(exerciseId));
    }
}
