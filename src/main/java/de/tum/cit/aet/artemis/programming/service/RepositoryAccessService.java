package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationAccessDTO;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationAuthorizationCheckService;
import de.tum.cit.aet.artemis.plagiarism.api.PlagiarismAccessApi;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO;
import de.tum.cit.aet.artemis.programming.web.repository.RepositoryActionType;

/**
 * Service for checking if a user has access to a repository.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class RepositoryAccessService {

    static final String COURSE_ENDED_MESSAGE = "The course has ended. Extend the course end date to change this repository.";

    private final Optional<PlagiarismAccessApi> plagiarismAccessApi;

    private final AuthorizationCheckService authorizationCheckService;

    private final ExerciseDateService exerciseDateService;

    private final ParticipationAuthorizationCheckService participationAuthorizationCheckService;

    public RepositoryAccessService(Optional<PlagiarismAccessApi> plagiarismAccessApi, AuthorizationCheckService authorizationCheckService, ExerciseDateService exerciseDateService,
            ParticipationAuthorizationCheckService participationAuthorizationCheckService) {
        this.plagiarismAccessApi = plagiarismAccessApi;
        this.authorizationCheckService = authorizationCheckService;
        this.exerciseDateService = exerciseDateService;
        this.participationAuthorizationCheckService = participationAuthorizationCheckService;
    }

    /**
     * Resolves the course of the exercise. The course cannot be resolved from a masked exam graph, in which case the
     * access check fails closed instead of dereferencing null.
     *
     * @param exercise the exercise whose course is needed
     * @return the course of the exercise
     * @throws AccessForbiddenException if the course cannot be resolved
     */
    private static Course getCourseOrThrow(ProgrammingExercise exercise) {
        Course course = exercise == null ? null : exercise.getCourseViaExerciseGroupOrCourseMember();
        if (course == null) {
            throw new AccessForbiddenException("The course of this programming exercise could not be resolved.");
        }
        return course;
    }

    /**
     * Rejects a change of a repository that closes at the end of its course. Reading is never affected, and nothing closes for a course without an end date.
     *
     * @param courseEndDate the end date of the course, may be null
     * @throws AccessForbiddenException if the course has ended
     */
    public void checkCourseOpenElseThrow(@Nullable ZonedDateTime courseEndDate) throws AccessForbiddenException {
        if (ExerciseDateService.isCourseEnded(courseEndDate)) {
            throw new AccessForbiddenException(COURSE_ENDED_MESSAGE);
        }
    }

    /**
     * Practice and instructor repositories close at the end of the course, graded student repositories close at their own deadline.
     *
     * @param participation the participation behind the repository
     * @return whether the repository is a template, solution or practice repository
     */
    private static boolean closesAtCourseEnd(ProgrammingExerciseParticipation participation) {
        return !(participation instanceof ProgrammingExerciseStudentParticipation studentParticipation) || studentParticipation.isPracticeMode();
    }

    /**
     * Checks if the user has access to the repository of the given participation.
     * Throws an {@link AccessForbiddenException} otherwise.
     *
     * @param programmingParticipation The participation for which the repository should be accessed.
     * @param user                     The user who wants to access the repository.
     * @param programmingExercise      The programming exercise of the participation.
     * @param repositoryActionType     The type of action that the user wants to perform on the repository (i.e. WRITE, READ or RESET).
     * @throws AccessForbiddenException If the user is not allowed to access the repository.
     */
    public void checkAccessRepositoryElseThrow(ProgrammingExerciseParticipation programmingParticipation, User user, ProgrammingExercise programmingExercise,
            RepositoryActionType repositoryActionType) throws AccessForbiddenException {
        Course course = getCourseOrThrow(programmingExercise);
        if (repositoryActionType != RepositoryActionType.READ && closesAtCourseEnd(programmingParticipation)) {
            checkCourseOpenElseThrow(course.getEndDate());
        }
        // Each of these resolves in memory when the user was loaded with its course roles, and costs a query otherwise, so
        // none of them is evaluated before its answer is actually needed. A student, the overwhelmingly common caller on
        // this path, reaches only isAtLeastStudentInCourse.
        if (authorizationCheckService.isAtLeastEditorInCourse(course, user)) {
            return;
        }
        boolean isTeachingAssistant = authorizationCheckService.isTeachingAssistantInCourse(course, user);
        // Tutors may read other student repositories during the support window; exercise repositories remain readable for assessment.
        if (isTeachingAssistant && repositoryActionType == RepositoryActionType.READ
                && (!(programmingParticipation instanceof ProgrammingExerciseStudentParticipation) || !exerciseDateService.isAssessmentAnonymizationActive(programmingExercise))) {
            return;
        }

        // The user has to be at least a student in the course to access the repository.
        // We also check if the user is the owner of the participation and if it's a student participation.
        if (programmingParticipation instanceof ProgrammingExerciseStudentParticipation programmingStudentParticipation
                && authorizationCheckService.isAtLeastStudentInCourse(course, user)) {
            boolean ownerOfParticipation = authorizationCheckService.isOwnerOfParticipation(programmingStudentParticipation, user);
            if (ownerOfParticipation) {
                if (hasAccessToOwnStudentParticipation(programmingExercise, repositoryActionType, programmingStudentParticipation, isTeachingAssistant)) {
                    return;
                }
            }
        }

        throw new AccessForbiddenException("You are not allowed to access the repository of this programming exercise.");
    }

    /**
     * Checks whether the user may access the repository of the given participation, for a caller holding a projection
     * of the exercise rather than the entity.
     * <p>
     * The git request path resolves its exercise on every clone, fetch and push, so it reads
     * {@link GitRepositoryAccessDTO} instead of the exercise and its course. The decision is the same one the entity
     * overload makes, expressed against those values.
     *
     * @param programmingParticipation the participation whose repository is being accessed
     * @param user                     the user who wants to access the repository
     * @param exercise                 the projected exercise behind the repository
     * @param repositoryActionType     what the user wants to do with the repository
     * @throws AccessForbiddenException if the user may not do it
     */
    public void checkAccessRepositoryElseThrow(ProgrammingExerciseParticipation programmingParticipation, User user, GitRepositoryAccessDTO exercise,
            RepositoryActionType repositoryActionType) throws AccessForbiddenException {
        checkAccessRepositoryElseThrow(ParticipationAccessDTO.of(programmingParticipation),
                () -> programmingParticipation instanceof ProgrammingExerciseStudentParticipation studentParticipation
                        && authorizationCheckService.isOwnerOfParticipation(studentParticipation, user),
                user, exercise, repositoryActionType);
    }

    /**
     * The same check for a caller that holds projections of both the participation and the exercise.
     *
     * @param participation        the projected participation whose repository is being accessed
     * @param user                 the user who wants to access the repository
     * @param exercise             the projected exercise behind the repository
     * @param repositoryActionType what the user wants to do with the repository
     * @throws AccessForbiddenException if the user may not do it
     */
    public void checkAccessRepositoryElseThrow(ParticipationAccessDTO participation, User user, GitRepositoryAccessDTO exercise, RepositoryActionType repositoryActionType)
            throws AccessForbiddenException {
        checkAccessRepositoryElseThrow(participation, () -> participationAuthorizationCheckService.isOwnerOfParticipation(participation, user.getLogin()), user, exercise,
                repositoryActionType);
    }

    private void checkAccessRepositoryElseThrow(ParticipationAccessDTO participation, BooleanSupplier isOwner, User user, GitRepositoryAccessDTO exercise,
            RepositoryActionType repositoryActionType) throws AccessForbiddenException {
        long courseId = exercise.courseId();
        if (repositoryActionType != RepositoryActionType.READ && (!participation.studentParticipation() || participation.practiceMode())) {
            checkCourseOpenElseThrow(exercise.courseEndDate());
        }
        // Each of these resolves in memory when the user was loaded with its course roles, and costs a query otherwise, so
        // none of them is evaluated before its answer is actually needed. A student, the overwhelmingly common caller on
        // this path, reaches only isAtLeastStudentInCourse.
        if (authorizationCheckService.isAtLeastEditorInCourse(courseId, user)) {
            return;
        }
        boolean isTeachingAssistant = authorizationCheckService.isTeachingAssistantInCourse(courseId, user);
        if (isTeachingAssistant && repositoryActionType == RepositoryActionType.READ
                && (!participation.studentParticipation() || !exerciseDateService.isAssessmentAnonymizationActive(exercise))) {
            return;
        }

        if (participation.studentParticipation() && authorizationCheckService.isAtLeastStudentInCourse(courseId, user) && isOwner.getAsBoolean()
                && hasAccessToOwnStudentParticipation(exercise, repositoryActionType, participation, isTeachingAssistant)) {
            return;
        }

        throw new AccessForbiddenException("You are not allowed to access the repository of this programming exercise.");
    }

    /**
     * Allows reading anonymous code snapshots during assessment even when direct repository access is closed.
     * This does not authorize live repository access, Git history, cloning, writing or resetting.
     *
     * @param participation the participation whose submitted code is read
     * @param user          the requesting user
     * @param exercise      the exercise being assessed
     */
    public void checkAccessRepositoryForAssessmentElseThrow(ProgrammingExerciseParticipation participation, User user, ProgrammingExercise exercise) {
        if (authorizationCheckService.isAtLeastTeachingAssistantInCourse(getCourseOrThrow(exercise), user)) {
            return;
        }
        checkAccessRepositoryElseThrow(participation, user, exercise, RepositoryActionType.READ);
    }

    /**
     * The projection counterpart of
     * {@link #hasAccessToOwnStudentParticipation(ProgrammingExercise, RepositoryActionType, ProgrammingExerciseStudentParticipation, boolean)}.
     *
     * @param exercise             the projected exercise
     * @param repositoryActionType what the user wants to do with the repository
     * @param studentParticipation the student's participation
     * @param isTeachingAssistant  whether the user is a teaching assistant in the course
     * @return true if the user may access their own participation's repository
     */
    private boolean hasAccessToOwnStudentParticipation(GitRepositoryAccessDTO exercise, RepositoryActionType repositoryActionType, ParticipationAccessDTO studentParticipation,
            boolean isTeachingAssistant) {
        ZonedDateTime participationStart = exercise.participationStartDate();
        boolean hasStarted = participationStart == null || participationStart.isBefore(ZonedDateTime.now());

        if (!hasStarted) {
            // Only teaching assistants have access to the repository before the exercise has started.
            return isTeachingAssistant;
        }

        // The user always has read permissions after the exercise has started.
        if (repositoryActionType == RepositoryActionType.READ) {
            return true;
        }

        // An unlocked participation may be written to, with no further date check: isLocked answers false either
        // because the participation is in practice mode, which is allowed regardless of the due date, or because the
        // due date it evaluated first has not passed. Asking again would only repeat that evaluation - and for an
        // exam exercise it is a repeated read of the exam and its eager course, which is what this path avoids.
        return !participationAuthorizationCheckService.isLocked(studentParticipation, exercise);
    }

    /**
     * Checks whether the user may use git outside the online editor, for a caller holding a projection.
     *
     * @param exercise the projected exercise
     * @param user     the user who wants to access the repository
     * @throws AccessForbiddenException if offline use is forbidden for this user
     */
    public void checkHasAccessToOfflineIDEElseThrow(GitRepositoryAccessDTO exercise, User user) throws AccessForbiddenException {
        if (exercise.offlineIdeForbidden() && authorizationCheckService.isOnlyStudentInCourse(exercise.courseId(), user)) {
            throw new AccessForbiddenException();
        }
    }

    /**
     * Helper method to check if the student or teaching assistant has access to their own student participation.
     *
     * @param programmingExercise  The programming exercise.
     * @param repositoryActionType The type of action that the user wants to perform on the repository (i.e. WRITE, READ or RESET).
     * @param studentParticipation The student participation.
     * @param isTeachingAssistant  True if the user is a teaching assistant, false otherwise.
     * @return True if the user has access to the repository, false otherwise.
     */
    private boolean hasAccessToOwnStudentParticipation(ProgrammingExercise programmingExercise, RepositoryActionType repositoryActionType,
            ProgrammingExerciseStudentParticipation studentParticipation, boolean isTeachingAssistant) {
        boolean hasStarted = exerciseDateService.hasExerciseStarted(programmingExercise);

        if (!hasStarted) {
            // Only teaching assistants have access to the repository before the exercise has started.
            return isTeachingAssistant;
        }

        // The user always has read permissions after the exercise has started.
        if (repositoryActionType == RepositoryActionType.READ) {
            return true;
        }

        if (participationAuthorizationCheckService.isLocked(studentParticipation, programmingExercise)) {
            // The user does not have write or reset permissions if the participation is locked.
            return false;
        }

        // Check if the user has write or reset permissions.
        return hasWriteOrResetPermissionsForUnlockedParticipation(studentParticipation);
    }

    /**
     * Helper method that checks if the student or teaching assistant has write or reset permissions
     * for the given programming participation.
     *
     * @param studentParticipation The student participation.
     * @return True if the user has write or reset permissions, false otherwise.
     */
    private boolean hasWriteOrResetPermissionsForUnlockedParticipation(StudentParticipation studentParticipation) {
        boolean beforeDueDate = exerciseDateService.isBeforeDueDate(studentParticipation);
        boolean isPracticeMode = studentParticipation.isPracticeMode();

        // The user has write or reset permissions if the due date has not passed yet.
        if (beforeDueDate) {
            return true;
        }

        // The user has write or reset permissions if due date has passed, but the participation is in practice mode.
        return isPracticeMode;
    }

    /**
     * Checks if the user has access to the test repository of the given programming exercise.
     * Throws an {@link AccessForbiddenException} otherwise.
     *
     * @param atLeastEditor  if true, the user needs at least editor permissions, otherwise only teaching assistant permissions are required.
     * @param exercise       the programming exercise the test repository belongs to.
     * @param user           the user that wants to access the test repository.
     * @param repositoryType the type of the repository.
     */
    public void checkAccessTestOrAuxRepositoryElseThrow(boolean atLeastEditor, ProgrammingExercise exercise, User user, String repositoryType) {
        Course course = getCourseOrThrow(exercise);
        if (atLeastEditor) {
            if (!authorizationCheckService.isAtLeastEditorInCourse(course, user)) {
                throw new AccessForbiddenException("You are not allowed to push to the " + repositoryType + " repository of this programming exercise.");
            }
            checkCourseOpenElseThrow(course.getEndDate());
        }
        else {
            if (!authorizationCheckService.isAtLeastTeachingAssistantInCourse(course, user)) {
                throw new AccessForbiddenException("You are not allowed to access the " + repositoryType + " repository of this programming exercise.");
            }
        }
    }

    /**
     * Checks access to the repository shown by the plagiarism view. Staff must also have live repository read access and are shown the live repository;
     * users who were notified about a case are shown the compared state. Anonymous assessment reads use the separately authorized submitted-commit endpoints.
     *
     * @param programmingParticipation The participation for which the plagiarism submission should be accessed.
     * @param user                     The user who wants to access the plagiarism submission.
     * @param repositoryActionType     The type of action that the user wants to perform on the plagiarism submission (i.e. READ, WRITE or RESET).
     * @return true if the user is staff who reads the live repository, false if the user is shown the compared state
     * @throws AccessForbiddenException If the user is not allowed to access the plagiarism submission.
     */
    public boolean checkHasAccessToPlagiarismSubmission(ProgrammingExerciseParticipation programmingParticipation, User user, RepositoryActionType repositoryActionType)
            throws AccessForbiddenException {
        if (repositoryActionType == RepositoryActionType.READ) {
            boolean isAtLeastTeachingAssistant = authorizationCheckService.isAtLeastTeachingAssistantInCourse(getCourseOrThrow(programmingParticipation.getProgrammingExercise()),
                    user);
            if (isAtLeastTeachingAssistant) {
                checkAccessRepositoryElseThrow(programmingParticipation, user, programmingParticipation.getProgrammingExercise(), RepositoryActionType.READ);
                return true;
            }
            boolean isAtLeastStudent = authorizationCheckService.isAtLeastStudentInCourse(getCourseOrThrow(programmingParticipation.getProgrammingExercise()), user);
            if (isAtLeastStudent && plagiarismAccessApi.isPresent() && plagiarismAccessApi.get().hasAccessToSubmission(programmingParticipation.getProgrammingExercise().getId(),
                    programmingParticipation.getId(), user.getLogin(), (Participation) programmingParticipation)) {
                return false;
            }
        }
        throw new AccessForbiddenException("You are not allowed to access the plagiarism result of this programming exercise.");
    }

    /**
     * Finds the commit that the plagiarism check stored for the participation.
     *
     * @param programmingParticipation the participation whose compared commit is requested
     * @param studentLogin             the login of the student who asks for the compared state, only the comparisons of their plagiarism case are considered
     * @param plagiarismSubmissionId   the id of the compared submission the student looks at, null considers all comparisons of the case
     * @return the hash of the compared commit, empty if none was stored (e.g. results created before hashes were stored)
     */
    public Optional<String> findStoredComparedCommitHash(ProgrammingExerciseParticipation programmingParticipation, String studentLogin, @Nullable Long plagiarismSubmissionId) {
        return plagiarismAccessApi.flatMap(api -> api.findComparedCommitHash(programmingParticipation.getProgrammingExercise().getId(), programmingParticipation.getId(),
                studentLogin, plagiarismSubmissionId));
    }

    /**
     * Finds when the most recent plagiarism check that compared the participation was created.
     *
     * @param programmingParticipation the participation that was compared
     * @param studentLogin             the login of the student who asks for the compared state, only the comparisons of their plagiarism case are considered
     * @param plagiarismSubmissionId   the id of the compared submission the student looks at, null considers all comparisons of the case
     * @return the creation date of the most recent result, empty if the participation was not compared
     */
    public Optional<Instant> findComparisonCreatedDate(ProgrammingExerciseParticipation programmingParticipation, String studentLogin, @Nullable Long plagiarismSubmissionId) {
        return plagiarismAccessApi.flatMap(api -> api.findComparisonCreatedDate(programmingParticipation.getProgrammingExercise().getId(), programmingParticipation.getId(),
                studentLogin, plagiarismSubmissionId));
    }

    public void checkHasAccessToOfflineIDEElseThrow(ProgrammingExercise exercise, User user) throws AccessForbiddenException {
        if (Boolean.FALSE.equals(exercise.isAllowOfflineIde()) && authorizationCheckService.isOnlyStudentInCourse(getCourseOrThrow(exercise), user)) {
            throw new AccessForbiddenException();
        }
    }

    public boolean checkHasAccessToForcePush(ProgrammingExercise exercise, User user, String repositoryTypeOrUserName) {
        boolean isAllowedRepository = repositoryTypeOrUserName.equals(RepositoryType.TEMPLATE.toString()) || repositoryTypeOrUserName.equals(RepositoryType.SOLUTION.toString())
                || repositoryTypeOrUserName.equals(RepositoryType.TESTS.toString());

        return isAllowedRepository && authorizationCheckService.isAtLeastEditorInCourse(getCourseOrThrow(exercise), user);
    }

}
