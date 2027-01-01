package de.tum.cit.aet.artemis.localvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.domain.UserActivity;
import de.tum.cit.aet.artemis.account.repository.UserActivityRepository;
import de.tum.cit.aet.artemis.account.service.UserActivityService;
import de.tum.cit.aet.artemis.account.service.user.UserService;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.dto.StudentDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.util.SessionTestUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.service.CourseAccessService;
import de.tum.cit.aet.artemis.localvc.service.StaffGitTokenService;
import de.tum.cit.aet.artemis.localvc.service.StudentGitTokenService;
import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationIndependentTest;
import de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository;
import de.tum.cit.aet.artemis.programming.domain.GitTokenType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.StaffGitToken;
import de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO;
import de.tum.cit.aet.artemis.programming.dto.GitTokenOverviewDTO;
import de.tum.cit.aet.artemis.programming.repository.StaffGitTokenRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseDeletionService;
import de.tum.cit.aet.artemis.programming.service.RepositoryAccessService;
import de.tum.cit.aet.artemis.programming.test_repository.StudentGitTokenTestRepository;
import de.tum.cit.aet.artemis.programming.web.repository.RepositoryActionType;

class StaffGitTokenIntegrationTest extends AbstractProgrammingIntegrationIndependentTest {

    @Autowired
    private RepositoryAccessService repositoryAccessService;

    private static final String TEST_PREFIX = "repovcsat";

    @Autowired
    private StaffGitTokenService staffGitTokenService;

    @Autowired
    private StaffGitTokenRepository staffGitTokenRepository;

    @Autowired
    private StudentGitTokenTestRepository studentGitTokenRepository;

    @Autowired
    private ProgrammingExerciseDeletionService programmingExerciseDeletionService;

    @Autowired
    private UserService userService;

    @Autowired
    private CourseAccessService courseAccessService;

    @Autowired
    private StudentGitTokenService studentGitTokenService;

    @Autowired
    private UserActivityService userActivityService;

    @Autowired
    private UserActivityRepository userActivityRepository;

    private Optional<UserActivity> tutorActivityBeforeTest = Optional.empty();

    private boolean restoreTutorActivity;

    private ProgrammingExercise exercise;

    private Course course;

    private String templateUri;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 0, 1);
        restoreTutorActivity = false;
        tutorActivityBeforeTest = userActivityRepository.findByUserId(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1").getId());
        course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        long exerciseId = programmingExerciseRepository.findIdsByCourseId(course.getId()).getFirst();
        exercise = programmingExerciseRepository.findWithTemplateAndSolutionParticipationAndAuxiliaryRepositoriesById(exerciseId).orElseThrow();
        // Keep the in-memory course attached so the service can resolve staff without a lazy load in the test.
        exercise.setCourse(course);

        // The util-created exercise does not set base repository URIs, so we set deterministic ones here (the token is scoped by exactly this URI).
        templateUri = "http://localhost/git/TESTREPOVCSAT/testrepovcsat-exercise.git";
        exercise.getTemplateParticipation().setRepositoryUri(templateUri);
        exercise.getSolutionParticipation().setRepositoryUri("http://localhost/git/TESTREPOVCSAT/testrepovcsat-solution.git");
        exercise.setTestRepositoryUri("http://localhost/git/TESTREPOVCSAT/testrepovcsat-tests.git");
        participationRepository.save(exercise.getTemplateParticipation());
        participationRepository.save(exercise.getSolutionParticipation());
        programmingExerciseRepository.save(exercise);
    }

    @AfterEach
    void tearDown() {
        // The base repository URIs are reused across test methods, but tokens are unique per (user, repository URI). Remove this test's tokens (scoped to its exercise) so they do
        // not leak into the next method and make an otherwise-empty lookup return a stale token.
        staffGitTokenService.deleteByExerciseId(exercise.getId());
        // The tutor is reused across methods. Restore its activity, including absence of a row,
        // so stale-session checks cannot backdate credentials for later tests.
        if (restoreTutorActivity) {
            tutorActivityBeforeTest.ifPresentOrElse(userActivityRepository::save,
                    () -> userActivityRepository.deleteById(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1").getId()));
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getOrCreateToken_isScopedIdempotentAndDeletable() {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");

        StaffGitToken token = staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.TEMPLATE, null);
        assertThat(token.getToken()).startsWith("vcpat-").hasSize(50);
        assertThat(token.getRepositoryUri()).isEqualTo(templateUri);

        // Calling again returns the same token (idempotent).
        StaffGitToken again = staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.TEMPLATE, null);
        assertThat(again.getId()).isEqualTo(token.getId());

        // The solution repository gets a different, separate token (scope is one repository).
        StaffGitToken solutionToken = staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.SOLUTION, null);
        assertThat(solutionToken.getId()).isNotEqualTo(token.getId());
        assertThat(solutionToken.getToken()).isNotEqualTo(token.getToken());

        staffGitTokenService.deleteByExerciseId(exercise.getId());
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), templateUri)).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void ensureTokensForExerciseAsync_provisionsTokensForStaffOnly() {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), templateUri)).isEmpty();

        // The exercise create/update path provisions the staff tokens ASYNCHRONOUSLY by exercise id (re-fetching the exercise off the request thread), so the request returns
        // without waiting for token generation for all staff members.
        staffGitTokenService.ensureTokensForExerciseAsync(exercise.getId());

        // Poll until the asynchronously created tokens for the course's staff exist for all base repositories.
        await().atMost(15, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), templateUri)).isPresent();
            assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(instructor.getId(), templateUri)).isPresent();
            assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(instructor.getId(), exercise.getSolutionRepositoryUri())).isPresent();
        });
        // A student of the course must still not receive a staff repository token.
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(student.getId(), templateUri)).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void cleanupReadsOnlyProgrammingExerciseIdsOfTheSelectedCourse() {
        var otherCourse = programmingExerciseUtilService.addCourseWithOneProgrammingExercise();

        var ids = assertThatDb(() -> programmingExerciseRepository.findIdsByCourseId(course.getId())).hasBeenCalledTimes(1);

        assertThat(ids).containsExactly(exercise.getId());
        assertThat(programmingExerciseRepository.findIdsByCourseId(otherCourse.getId())).hasSize(1).doesNotContain(exercise.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void staffMembershipLifecycle_createsAndRemovesTokens() {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");

        // Joining the course as staff pre-provisions the tokens for the course's base repositories — asynchronously, exactly as the staff-join request path does.
        staffGitTokenService.ensureTokensForStaffUserInCourseAsync(tutor, course);
        await().atMost(15, TimeUnit.SECONDS).untilAsserted(() -> assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), templateUri)).isPresent());

        // While the user is still at least a tutor in the course, their tokens must be kept. The keep/delete decision lives in the synchronous core method that the async wrapper
        // merely delegates to; assert it directly so "keep" is deterministic instead of racing an asynchronous no-op (a "stays present" condition cannot be awaited reliably).
        staffGitTokenService.deleteForUserInCourseIfNoLongerStaff(tutor, course);
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), templateUri)).isPresent();

        // Once the user is no longer staff in the course, their tokens for that course's exercises are removed — asynchronously, as the staff-leave request path does.
        userService.removeUserFromCourse(tutor, course, CourseRole.TEACHING_ASSISTANT);
        staffGitTokenService.deleteForUserInCourseIfNoLongerStaffAsync(tutor, course);
        await().atMost(15, TimeUnit.SECONDS).untilAsserted(() -> assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), templateUri)).isEmpty());

        // Deleting the user's account removes any remaining repository tokens (softDeleteUser does this synchronously).
        staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.SOLUTION, null);
        staffGitTokenService.deleteAllByUserId(tutor.getId());
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), exercise.getSolutionRepositoryUri())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void addStaffToCourse_asynchronouslyProvisionsTokens_andRemovalDeletesThem() {
        // A dedicated user that is not yet staff in the course (so soft state of the shared per-prefix users is untouched).
        User joiningStaff = userUtilService.createAndSaveUser(TEST_PREFIX + "joiningstaff");
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(joiningStaff.getId(), templateUri)).isEmpty();

        // Adding the user as a staff role triggers ASYNCHRONOUS provisioning of repository tokens for every base repository of the course's exercises (the request itself returns
        // without waiting for token creation).
        courseAccessService.addUserToCourse(joiningStaff, course, CourseRole.INSTRUCTOR);

        // The provisioning runs off the request thread, so poll until the tokens for all base repositories of the exercise exist.
        await().atMost(15, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(joiningStaff.getId(), templateUri)).isPresent();
            assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(joiningStaff.getId(), exercise.getSolutionRepositoryUri())).isPresent();
            assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(joiningStaff.getId(), exercise.getTestRepositoryUri())).isPresent();
        });

        // Removing the user's staff role (they are no longer staff in the course) deletes their repository tokens for the course — also asynchronously, so poll again.
        courseAccessService.removeUserFromCourse(joiningStaff, course, CourseRole.INSTRUCTOR);
        await().atMost(15, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(joiningStaff.getId(), templateUri)).isEmpty();
            assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(joiningStaff.getId(), exercise.getSolutionRepositoryUri())).isEmpty();
            assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(joiningStaff.getId(), exercise.getTestRepositoryUri())).isEmpty();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void registerUsersForCourse_asynchronouslyProvisionsTokensForStaff() {
        // A dedicated user, added the same way the course-member registration modal and CSV import add staff (the bulk endpoint), not the single-user add endpoint.
        User joiningStaff = userUtilService.createAndSaveUser(TEST_PREFIX + "bulkjoiningstaff");
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(joiningStaff.getId(), templateUri)).isEmpty();

        List<StudentDTO> notFound = courseAccessService.registerUsersForCourse(course.getId(), List.of(new StudentDTO(joiningStaff.getLogin(), null, null, null, null)),
                CourseRole.INSTRUCTOR);
        assertThat(notFound).isEmpty();

        await().atMost(15, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(joiningStaff.getId(), templateUri)).isPresent();
            assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(joiningStaff.getId(), exercise.getSolutionRepositoryUri())).isPresent();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getAndCreateStaffGitToken_asTutor() throws Exception {
        String url = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=TEMPLATE";
        // No token exists yet.
        request.get(url, HttpStatus.NOT_FOUND, String.class);
        // Create it via PUT.
        String token = request.putWithResponseBody(url, null, String.class, HttpStatus.OK);
        assertThat(token).startsWith("vcpat-");
        // GET now returns the same token.
        String fetched = request.get(url, HttpStatus.OK, String.class);
        assertThat(fetched).isEqualTo(token);
    }

    /**
     * Regression test: a repository access token is a credential that survives a password reset, so the session that was in use during
     * an intrusion must not be able to create one after the credentials changed.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createStaffGitToken_isRefusedForASessionThatPredatesTheCredentialsChange() throws Exception {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        Instant credentialsChangedAt = Instant.parse("2026-01-01T12:00:00Z");
        restoreTutorActivity = true;
        userActivityService.recordCredentialsChanged(tutor.getId(), credentialsChangedAt);
        SessionTestUtil.actAsSessionStartedAt(tutor.getLogin(), credentialsChangedAt.minus(Duration.ofHours(1)));
        String url = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=TEMPLATE";

        request.put(url, null, HttpStatus.UNAUTHORIZED);

        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), templateUri)).isEmpty();
    }

    /**
     * The tokens of course staff are provisioned whenever an exercise is created or updated, so reading one back is how a session would get a
     * credential that outlives it.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getStaffGitToken_isRefusedForASessionThatPredatesTheCredentialsChange() throws Exception {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.TEMPLATE, null);
        Instant credentialsChangedAt = Instant.parse("2026-01-01T12:00:00Z");
        restoreTutorActivity = true;
        userActivityService.recordCredentialsChanged(tutor.getId(), credentialsChangedAt);
        SessionTestUtil.actAsSessionStartedAt(tutor.getLogin(), credentialsChangedAt.minus(Duration.ofHours(1)));
        String url = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=TEMPLATE";

        request.get(url, HttpStatus.UNAUTHORIZED, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void staffGitTokenEndpoints_auxiliaryWithoutIdIsBadRequest() throws Exception {
        String url = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=AUXILIARY";
        request.get(url, HttpStatus.BAD_REQUEST, String.class);
        request.put(url, null, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void staffGitTokenEndpoints_userRepositoryWithoutParticipationIdIsBadRequest() throws Exception {
        // A USER (student) repository token is scoped by its participation. Requesting it without a participationId must be rejected with 400 (participationIdMissing) instead of
        // letting it reach the service and surface as a 500.
        String url = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=USER";
        request.get(url, HttpStatus.BAD_REQUEST, String.class);
        request.put(url, null, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void staffGitTokenEndpoints_forbiddenForStudent() throws Exception {
        String url = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=TEMPLATE";
        request.get(url, HttpStatus.FORBIDDEN, String.class);
        request.put(url, null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void staffGitTokenEndpoints_auxiliaryIdNotBelongingToExerciseIsNotFound() throws Exception {
        // An auxiliaryRepositoryId that is not one of THIS exercise's auxiliary repositories (a non-existent id, or one belonging to a different exercise) must not resolve to a
        // token. The service only ever looks at the requested exercise's own auxiliary repositories, so a foreign id cannot be used to mint a token for a repository the caller
        // should not reach.
        String url = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=AUXILIARY&auxiliaryRepositoryId=999999";
        request.get(url, HttpStatus.NOT_FOUND, String.class);
        request.put(url, null, HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getOrCreateToken_forAuxiliaryRepository_isScopedToTheAuxiliaryRepository() {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        AuxiliaryRepository auxiliaryRepository = persistAuxiliaryRepository("http://localhost/git/TESTREPOVCSAT/testrepovcsat-aux.git");

        StaffGitToken token = staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.AUXILIARY, auxiliaryRepository.getId());
        assertThat(token.getToken()).startsWith("vcpat-").hasSize(50);
        assertThat(token.getRepositoryType()).isEqualTo(RepositoryType.AUXILIARY);
        assertThat(token.getRepositoryUri()).isEqualTo(auxiliaryRepository.getRepositoryUri());
        assertThat(token.getAuxiliaryRepository()).isNotNull();
        assertThat(token.getAuxiliaryRepository().getId()).isEqualTo(auxiliaryRepository.getId());

        // The auxiliary token is separate from the template token (scope is exactly one repository), and idempotent on a second call.
        StaffGitToken templateToken = staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.TEMPLATE, null);
        assertThat(templateToken.getId()).isNotEqualTo(token.getId());
        StaffGitToken again = staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.AUXILIARY, auxiliaryRepository.getId());
        assertThat(again.getId()).isEqualTo(token.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getOrCreateToken_forUnknownAuxiliaryRepository_throws() {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        // No auxiliary repository with this id is attached to the exercise.
        assertThatThrownBy(() -> staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.AUXILIARY, 999999L)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getAndCreateStaffGitToken_forAuxiliaryRepository_asTutor() throws Exception {
        AuxiliaryRepository auxiliaryRepository = persistAuxiliaryRepository("http://localhost/git/TESTREPOVCSAT/testrepovcsat-aux2.git");
        String url = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=AUXILIARY&auxiliaryRepositoryId=" + auxiliaryRepository.getId();
        // No token exists yet.
        request.get(url, HttpStatus.NOT_FOUND, String.class);
        // Create it via PUT.
        String token = request.putWithResponseBody(url, null, String.class, HttpStatus.OK);
        assertThat(token).startsWith("vcpat-");
        // GET now returns the same token.
        assertThat(request.get(url, HttpStatus.OK, String.class)).isEqualTo(token);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteExercise_withRepositoryTokens_doesNotThrowAndRemovesTokens() {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        long exerciseId = exercise.getId();
        // Provision several tokens (multiple staff users, multiple base repositories) that all reference the exercise via the RESTRICT exercise_id foreign key.
        staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.TEMPLATE, null);
        staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.SOLUTION, null);
        staffGitTokenService.getOrCreateToken(instructor, exercise, RepositoryType.TEMPLATE, null);
        assertThat(staffGitTokenRepository.findRepositoryUrisByUserIdAndExerciseIdIn(tutor.getId(), Set.of(exerciseId))).isNotEmpty();

        // Deleting the exercise must NOT throw despite the RESTRICT exercise_id foreign key: the service removes the tokens before deleting the exercise.
        assertThatCode(() -> programmingExerciseDeletionService.delete(exerciseId, false)).doesNotThrowAnyException();

        // The exercise and every token referencing it are gone.
        assertThat(programmingExerciseRepository.findById(exerciseId)).isEmpty();
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), templateUri)).isEmpty();
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), exercise.getSolutionRepositoryUri())).isEmpty();
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(instructor.getId(), templateUri)).isEmpty();
        assertThat(staffGitTokenRepository.findRepositoryUrisByUserIdAndExerciseIdIn(tutor.getId(), Set.of(exerciseId))).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteUser_withRepositoryTokens_doesNotThrowAndRemovesTokens() {
        // A dedicated user so soft-deleting it does not affect the shared per-prefix users used by the other test methods.
        User user = userUtilService.createAndSaveUser(TEST_PREFIX + "todelete");
        staffGitTokenService.getOrCreateToken(user, exercise, RepositoryType.TEMPLATE, null);
        staffGitTokenService.getOrCreateToken(user, exercise, RepositoryType.SOLUTION, null);
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(user.getId(), templateUri)).isPresent();
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(user.getId(), exercise.getSolutionRepositoryUri())).isPresent();

        // Deleting the user must NOT throw despite the RESTRICT user_id foreign key: softDeleteUser removes the user's tokens before deleting the account.
        assertThatCode(() -> userService.softDeleteUser(user.getLogin())).doesNotThrowAnyException();

        // All tokens owned by the user are gone.
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(user.getId(), templateUri)).isEmpty();
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(user.getId(), exercise.getSolutionRepositoryUri())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteAuxiliaryRepository_withRepositoryToken_cascadesAndDoesNotThrow() {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        AuxiliaryRepository auxiliaryRepository = persistAuxiliaryRepository("http://localhost/git/TESTREPOVCSAT/testrepovcsat-aux-delete.git");
        StaffGitToken token = staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.AUXILIARY, auxiliaryRepository.getId());
        assertThat(staffGitTokenRepository.findById(token.getId())).isPresent();

        // Deleting the auxiliary repository must NOT throw and must cascade-delete the token (the auxiliary_repository_id foreign key uses ON DELETE CASCADE).
        assertThatCode(() -> auxiliaryRepositoryRepository.delete(auxiliaryRepository)).doesNotThrowAnyException();

        // The token that referenced the removed auxiliary repository is gone via the database cascade.
        assertThat(staffGitTokenRepository.findById(token.getId())).isEmpty();
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), auxiliaryRepository.getRepositoryUri())).isEmpty();
    }

    /**
     * Deleting a programming exercise that still has repository tokens (template, solution, tests and an auxiliary repository) referencing it must succeed. The
     * {@code exercise_id} foreign key is {@code ON DELETE RESTRICT}, so the deletion service has to remove the tokens up front; otherwise the delete would throw a
     * {@code DataIntegrityViolationException}. This is the regression guard for that ordering.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingExerciseWithReferencingTokensSucceeds() {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        AuxiliaryRepository auxiliaryRepository = persistAuxiliaryRepository("http://localhost/git/TESTREPOVCSAT/testrepovcsat-aux-exercise-delete.git");

        // Tokens of every base-repository type (including an auxiliary-scoped one) reference the exercise via the RESTRICT foreign key.
        staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.TEMPLATE, null);
        staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.SOLUTION, null);
        staffGitTokenService.getOrCreateToken(instructor, exercise, RepositoryType.TESTS, null);
        staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.AUXILIARY, auxiliaryRepository.getId());
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), templateUri)).isPresent();

        long exerciseId = exercise.getId();
        assertThatCode(() -> programmingExerciseDeletionService.delete(exerciseId, false)).doesNotThrowAnyException();

        // The exercise and all of its referencing tokens are gone, and no foreign-key exception was thrown.
        assertThat(programmingExerciseRepository.findById(exerciseId)).isEmpty();
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), templateUri)).isEmpty();
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), exercise.getSolutionRepositoryUri())).isEmpty();
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(instructor.getId(), exercise.getTestRepositoryUri())).isEmpty();
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), auxiliaryRepository.getRepositoryUri())).isEmpty();
    }

    /**
     * Soft-deleting a user account that still owns repository tokens must succeed. The {@code user_id} foreign key is {@code ON DELETE RESTRICT}, so {@code softDeleteUser} has to
     * remove the user's tokens before anonymizing the account. This guards against a foreign-key exception during user deletion.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingUserWithReferencingTokensSucceeds() {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        String solutionUri = exercise.getSolutionRepositoryUri();
        staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.TEMPLATE, null);
        staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.SOLUTION, null);
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), templateUri)).isPresent();

        assertThatCode(() -> userService.softDeleteUser(tutor.getLogin())).doesNotThrowAnyException();

        // The user's tokens were removed during the deletion, and no foreign-key exception was thrown.
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), templateUri)).isEmpty();
        assertThat(staffGitTokenRepository.findByUserIdAndRepositoryUri(tutor.getId(), solutionUri)).isEmpty();
    }

    /**
     * Deleting only an auxiliary repository (e.g. when it is removed during an exercise update, while the exercise itself remains) must remove its token automatically. The
     * {@code auxiliary_repository_id} foreign key is {@code ON DELETE CASCADE}, so no explicit token cleanup is needed and the delete must not throw.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingAuxiliaryRepositoryWithReferencingTokenCascades() {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        AuxiliaryRepository auxiliaryRepository = persistAuxiliaryRepository("http://localhost/git/TESTREPOVCSAT/testrepovcsat-aux-cascade.git");

        StaffGitToken token = staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.AUXILIARY, auxiliaryRepository.getId());
        assertThat(staffGitTokenRepository.findById(token.getId())).isPresent();

        // This mirrors the production path (AuxiliaryRepositoryService#handleAuxiliaryRepositoriesWhenUpdatingExercises deletes removed auxiliary repositories directly).
        assertThatCode(() -> {
            auxiliaryRepositoryRepository.delete(auxiliaryRepository);
            auxiliaryRepositoryRepository.flush();
        }).doesNotThrowAnyException();

        // The ON DELETE CASCADE removed the token along with the auxiliary repository, while the exercise and unrelated tokens remain untouched.
        assertThat(staffGitTokenRepository.findById(token.getId())).isEmpty();
        assertThat(programmingExerciseRepository.findById(exercise.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getOrCreateForStudentRepository_isScopedToTheStudentRepositoryAndLinksTheParticipation() {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        ProgrammingExerciseStudentParticipation studentParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");

        StaffGitToken token = staffGitTokenService.getOrCreateForStudentRepository(tutor, exercise, studentParticipation);
        assertThat(token.getToken()).startsWith("vcpat-").hasSize(50);
        assertThat(token.getRepositoryType()).isEqualTo(RepositoryType.USER);
        assertThat(token.getRepositoryUri()).isEqualTo(studentParticipation.getRepositoryUri());
        assertThat(token.getParticipation()).isNotNull();
        assertThat(token.getParticipation().getId()).isEqualTo(studentParticipation.getId());

        // Idempotent: a second call for the same (staff user, student repository) returns the same token.
        StaffGitToken again = staffGitTokenService.getOrCreateForStudentRepository(tutor, exercise, studentParticipation);
        assertThat(again.getId()).isEqualTo(token.getId());

        // A different staff member gets a separate token for the same student repository (scope is one (user, repository) pair).
        StaffGitToken instructorToken = staffGitTokenService.getOrCreateForStudentRepository(instructor, exercise, studentParticipation);
        assertThat(instructorToken.getId()).isNotEqualTo(token.getId());
        assertThat(instructorToken.getToken()).isNotEqualTo(token.getToken());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getAndCreateStudentStaffGitToken_asTutor() throws Exception {
        ProgrammingExerciseStudentParticipation studentParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");
        String url = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=USER&participationId=" + studentParticipation.getId();
        // No token exists yet.
        request.get(url, HttpStatus.NOT_FOUND, String.class);
        // Create it via PUT (a tutor may read a student repository, so a token is handed out).
        String token = request.putWithResponseBody(url, null, String.class, HttpStatus.OK);
        assertThat(token).startsWith("vcpat-");
        // GET now returns the same token.
        assertThat(request.get(url, HttpStatus.OK, String.class)).isEqualTo(token);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void studentRepositorySupportClosesAtManualDeadlineIncludingPreviouslyIssuedTokens() throws Exception {
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");
        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        exercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exercise.setDueDate(ZonedDateTime.now().plusDays(1));
        programmingExerciseRepository.save(exercise);
        String url = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=USER&participationId=" + participation.getId();
        String token = request.putWithResponseBody(url, null, String.class, HttpStatus.OK);
        var openProjection = programmingExerciseRepository.findAccessProjectionByProjectKey(exercise.getProjectKey()).getFirst();
        assertThat(openProjection.assessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
        assertThatCode(() -> repositoryAccessService.checkAccessRepositoryElseThrow(participation, tutor, openProjection, RepositoryActionType.READ)).doesNotThrowAnyException();
        assertThatThrownBy(() -> repositoryAccessService.checkAccessRepositoryElseThrow(participation, tutor, openProjection, RepositoryActionType.WRITE))
                .isInstanceOf(AccessForbiddenException.class);

        exercise.setDueDate(ZonedDateTime.now().minusDays(1));
        programmingExerciseRepository.save(exercise);
        request.get(url, HttpStatus.FORBIDDEN, String.class);
        request.put(url, null, HttpStatus.FORBIDDEN);
        var closedProjection = programmingExerciseRepository.findAccessProjectionByProjectKey(exercise.getProjectKey()).getFirst();
        assertThatThrownBy(() -> repositoryAccessService.checkAccessRepositoryElseThrow(participation, tutor, closedProjection, RepositoryActionType.READ))
                .isInstanceOf(AccessForbiddenException.class);
        // SSH builds the same access projection from the loaded entity.
        assertThatThrownBy(() -> repositoryAccessService.checkAccessRepositoryElseThrow(participation, tutor, GitRepositoryAccessDTO.of(exercise), RepositoryActionType.READ))
                .isInstanceOf(AccessForbiddenException.class);

        exercise.setAssessmentType(AssessmentType.AUTOMATIC);
        programmingExerciseRepository.save(exercise);
        assertThat(request.get(url, HttpStatus.OK, String.class)).isEqualTo(token);
        var automaticProjection = programmingExerciseRepository.findAccessProjectionByProjectKey(exercise.getProjectKey()).getFirst();
        assertThatCode(() -> repositoryAccessService.checkAccessRepositoryElseThrow(participation, tutor, automaticProjection, RepositoryActionType.READ))
                .doesNotThrowAnyException();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void staffGitTokenEndpoint_forbiddenForStudent() throws Exception {
        // A student must not be able to mint a staff repository token for a student repository (even their own): the endpoint requires at least tutor in the course.
        ProgrammingExerciseStudentParticipation studentParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");
        String url = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=USER&participationId=" + studentParticipation.getId();
        request.get(url, HttpStatus.FORBIDDEN, String.class);
        request.put(url, null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createStudentRepositoryToken_forParticipationOfAnotherExercise_isBadRequest() throws Exception {
        // A participation that belongs to a DIFFERENT exercise than the one the caller is authorized for must be rejected, so a valid participation id cannot be paired with an
        // unrelated exercise id to reach a repository the caller was not authorized against.
        Course otherCourse = programmingExerciseUtilService.addCourseWithOneProgrammingExercise();
        long otherExerciseId = programmingExerciseRepository.findIdsByCourseId(otherCourse.getId()).getFirst();
        ProgrammingExercise otherExercise = programmingExerciseRepository.findWithTemplateAndSolutionParticipationAndAuxiliaryRepositoriesById(otherExerciseId).orElseThrow();
        ProgrammingExerciseStudentParticipation otherParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(otherExercise,
                TEST_PREFIX + "student1");

        String url = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=USER&participationId=" + otherParticipation.getId();
        request.put(url, null, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingStudentParticipationCascadesStaffRepositoryToken() {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        ProgrammingExerciseStudentParticipation studentParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");
        StaffGitToken token = staffGitTokenService.getOrCreateForStudentRepository(tutor, exercise, studentParticipation);
        assertThat(staffGitTokenRepository.findById(token.getId())).isPresent();

        // Remove the student's own participation token first (its participation_id foreign key is RESTRICT), then delete the participation row itself. The staff repository token's
        // participation_id foreign key is ON DELETE CASCADE, so deleting the participation must remove the staff token automatically, without a foreign-key exception.
        studentGitTokenService.deleteByParticipationId(studentParticipation.getId());
        assertThatCode(() -> {
            programmingExerciseStudentParticipationRepository.delete(studentParticipation);
            programmingExerciseStudentParticipationRepository.flush();
        }).doesNotThrowAnyException();

        assertThat(staffGitTokenRepository.findById(token.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getGitTokenOverview_returnsOwnStaffGitTokensWithMetadataOnly() throws Exception {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        StaffGitToken templateToken = staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.TEMPLATE, null);
        ProgrammingExerciseStudentParticipation studentParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");
        StaffGitToken staffTokenForStudentRepository = staffGitTokenService.getOrCreateForStudentRepository(tutor, exercise, studentParticipation);

        List<GitTokenOverviewDTO> overview = request.getList("/api/programming/git-tokens", HttpStatus.OK, GitTokenOverviewDTO.class);

        // The tutor's own staff git tokens (for a base repository and a student repository) are listed; the student git token belongs to the student, not the tutor.
        assertThat(overview).isNotEmpty().allSatisfy(dto -> assertThat(dto.tokenType()).isEqualTo(GitTokenType.STAFF));
        assertThat(overview).anySatisfy(dto -> {
            assertThat(dto.repositoryType()).isEqualTo(RepositoryType.TEMPLATE);
            assertThat(dto.courseId()).isEqualTo(course.getId());
            assertThat(dto.courseTitle()).isEqualTo(course.getTitle());
            // A regular course exercise has no exam or exercise group.
            assertThat(dto.examId()).isNull();
            assertThat(dto.exerciseGroupId()).isNull();
            assertThat(dto.exerciseId()).isEqualTo(exercise.getId());
            assertThat(dto.exerciseTitle()).isEqualTo(exercise.getTitle());
            assertThat(dto.studentLogin()).isNull();
            assertThat(dto.repositoryUri()).isEqualTo(templateToken.getRepositoryUri());
        });
        assertThat(overview).anySatisfy(dto -> {
            assertThat(dto.repositoryType()).isEqualTo(RepositoryType.USER);
            assertThat(dto.courseId()).isEqualTo(course.getId());
            assertThat(dto.exerciseId()).isEqualTo(exercise.getId());
            assertThat(dto.studentLogin()).isEqualTo(TEST_PREFIX + "student1");
            assertThat(dto.repositoryUri()).isEqualTo(staffTokenForStudentRepository.getRepositoryUri());
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getGitTokenOverview_returnsOwnStudentGitToken() throws Exception {
        // Creating the participation also creates the student's own student git token.
        ProgrammingExerciseStudentParticipation participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");

        List<GitTokenOverviewDTO> overview = request.getList("/api/programming/git-tokens", HttpStatus.OK, GitTokenOverviewDTO.class);

        assertThat(overview).isNotEmpty().allSatisfy(dto -> assertThat(dto.tokenType()).isEqualTo(GitTokenType.STUDENT));
        assertThat(overview).anySatisfy(dto -> {
            assertThat(dto.courseId()).isEqualTo(course.getId());
            assertThat(dto.courseTitle()).isEqualTo(course.getTitle());
            assertThat(dto.exerciseId()).isEqualTo(exercise.getId());
            assertThat(dto.exerciseTitle()).isEqualTo(exercise.getTitle());
            assertThat(dto.repositoryUri()).isEqualTo(participation.getRepositoryUri());
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void revokeGitToken_removesOwnStaffGitTokenAndAllowsReminting() throws Exception {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        StaffGitToken token = staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.TEMPLATE, null);
        assertThat(staffGitTokenRepository.findById(token.getId())).isPresent();

        request.delete("/api/programming/git-tokens/" + token.getId() + "?tokenType=STAFF", HttpStatus.NO_CONTENT);
        assertThat(staffGitTokenRepository.findById(token.getId())).isEmpty();

        // The next clone-dialog visit transparently re-mints a fresh token (a new id and secret).
        StaffGitToken reminted = staffGitTokenService.getOrCreateToken(tutor, exercise, RepositoryType.TEMPLATE, null);
        assertThat(reminted.getId()).isNotEqualTo(token.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void revokeGitToken_forAnotherUsersToken_isNotFoundAndKeepsTheToken() throws Exception {
        // A staff git token owned by the instructor, not by the tutor making the request.
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        StaffGitToken instructorToken = staffGitTokenService.getOrCreateToken(instructor, exercise, RepositoryType.TEMPLATE, null);

        // The tutor must not be able to revoke another user's token; the delete is scoped to the caller's own tokens.
        request.delete("/api/programming/git-tokens/" + instructorToken.getId() + "?tokenType=STAFF", HttpStatus.NOT_FOUND);
        assertThat(staffGitTokenRepository.findById(instructorToken.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void revokeGitToken_removesOwnStudentGitToken() throws Exception {
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        ProgrammingExerciseStudentParticipation participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, student.getLogin());
        var token = studentGitTokenRepository.findByUserIdAndParticipationId(student.getId(), participation.getId()).orElseThrow();

        request.delete("/api/programming/git-tokens/" + token.getId() + "?tokenType=STUDENT", HttpStatus.NO_CONTENT);

        assertThat(studentGitTokenRepository.findById(token.getId())).isEmpty();
    }

    /**
     * Attaches an auxiliary repository with the given canonical URI to the exercise. Goes through the util helper and
     * keeps the in-memory exercise object consistent so the service can resolve the auxiliary repository by id.
     */
    private AuxiliaryRepository persistAuxiliaryRepository(String repositoryUri) {
        AuxiliaryRepository auxiliaryRepository = programmingExerciseUtilService.addAuxiliaryRepositoryToExercise(exercise);
        auxiliaryRepository.setRepositoryUri(repositoryUri);
        return auxiliaryRepositoryRepository.save(auxiliaryRepository);
    }
}
