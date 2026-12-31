package de.tum.cit.aet.artemis.core.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.hibernate.Hibernate;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.lang.CheckReturnValue;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.account.domain.Authority;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.account.repository.UserRepository.CalendarSubscriber;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.dto.CourseViewerDTO;
import de.tum.cit.aet.artemis.core.dto.UserWithIdAndLoginDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.UserCourseRoleRepository;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.security.jwt.ElevationClaims;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationContextDTO;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/**
 * Service used to check whether user is authorized to perform actions on the entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class AuthorizationCheckService {

    private record CourseMembership(String login, long courseId) {
    }

    private static final ScopedValue<CourseMembership> VERIFIED_MEMBERSHIP = ScopedValue.newInstance();

    private final UserRepository userRepository;

    private final UserCourseRoleRepository userCourseRoleRepository;

    private final TeamRepository teamRepository;

    private final boolean isPasskeyRequiredForAdministratorFeatures;

    public AuthorizationCheckService(UserRepository userRepository, UserCourseRoleRepository userCourseRoleRepository, TeamRepository teamRepository,
            @Value("${" + Constants.PASSKEY_REQUIRE_FOR_ADMINISTRATOR_FEATURES_PROPERTY_NAME + ":false}") boolean isPasskeyRequiredForAdministratorFeatures) {
        this.userRepository = userRepository;
        this.userCourseRoleRepository = userCourseRoleRepository;
        this.teamRepository = teamRepository;
        this.isPasskeyRequiredForAdministratorFeatures = isPasskeyRequiredForAdministratorFeatures;
    }

    // Adaptive: if the caller pre-loaded course roles (e.g. dashboard endpoints that call
    // getUserWithCourseRolesAndAuthorities()), we read them from the user.
    // Otherwise we fall back to a single indexed EXISTS query
    // so that endpoints that only load authorities do not pay the cost of fetching all
    // course memberships (which would be a heavy JOIN for users in many courses).
    // Without a user, the login of the current caller answers the same question, so no check has to load the account.
    private boolean hasCourseRole(@Nullable User user, Course course, CourseRole role) {
        return hasCourseRole(user, course.getId(), role);
    }

    /**
     * The exact-role counterpart of {@link #hasCourseRoleAtLeast(User, long, CourseRole)}, likewise needing nothing
     * from the course but its id. It must keep the fallback: a user whose course roles were not loaded has to be
     * answered from the database, not treated as holding no role.
     *
     * @param user     the user whose role is being checked, or null for the current user
     * @param courseId the course to check the role in
     * @param role     the exact role to look for
     * @return true if the user holds that role in the course
     */
    private boolean hasCourseRole(@Nullable User user, long courseId, CourseRole role) {
        if (user == null) {
            return currentUserHasCourseRole(courseId, Set.of(role));
        }
        if (user.isCourseRolesLoaded()) {
            return user.getRolesInCourse(courseId).contains(role);
        }
        return userCourseRoleRepository.existsByUser_IdAndCourse_IdAndRole(user.getId(), courseId, role);
    }

    private boolean currentUserHasCourseRole(long courseId, Collection<CourseRole> roles) {
        return SecurityUtils.getCurrentUserLogin().filter(login -> userRepository.existsByLoginInCourseWithMinRole(login, courseId, roles)).isPresent();
    }

    private boolean hasCourseRoleAtLeast(@Nullable User user, Course course, CourseRole minimum) {
        return hasCourseRoleAtLeast(user, course.getId(), minimum);
    }

    /**
     * Whether the user is at least an editor in the course, identified by id.
     * <p>
     * The {@code Course} overloads read nothing but the id from the entity, so a caller holding a projection can use
     * these and leave the course unloaded. See {@link #hasCourseRoleAtLeast(User, long, CourseRole)}.
     *
     * @param courseId the course to check in
     * @param user     the user to check
     * @return true if the user is at least an editor in the course
     */
    @CheckReturnValue
    public boolean isAtLeastEditorInCourse(long courseId, @Nullable User user) {
        return hasCourseRoleAtLeast(user, courseId, CourseRole.EDITOR) || hasAdminAccess(user);
    }

    /**
     * Whether the user is at least a teaching assistant in the course, identified by id.
     *
     * @param courseId the course to check in
     * @param user     the user to check
     * @return true if the user is at least a teaching assistant in the course
     */
    @CheckReturnValue
    public boolean isAtLeastTeachingAssistantInCourse(long courseId, @Nullable User user) {
        return hasCourseRoleAtLeast(user, courseId, CourseRole.TEACHING_ASSISTANT) || hasAdminAccess(user);
    }

    /**
     * Whether the user is at least a student in the course, identified by id.
     *
     * @param courseId the course to check in
     * @param user     the user to check
     * @return true if the user is at least a student in the course
     */
    @CheckReturnValue
    public boolean isAtLeastStudentInCourse(long courseId, @Nullable User user) {
        return hasCourseRoleAtLeast(user, courseId, CourseRole.STUDENT) || hasAdminAccess(user);
    }

    /**
     * Whether the user holds exactly the teaching assistant role in the course, identified by id.
     * <p>
     * Unlike the {@code isAtLeast} checks this one is exact, because the caller uses it to distinguish a tutor from an
     * editor rather than to grant access.
     *
     * @param courseId the course to check in
     * @param user     the user to check
     * @return true if the user is a teaching assistant in the course
     */
    @CheckReturnValue
    public boolean isTeachingAssistantInCourse(long courseId, @Nullable User user) {
        return hasCourseRole(user, courseId, CourseRole.TEACHING_ASSISTANT);
    }

    /**
     * Authorize a course viewer and determine the visibility of student-only content in one role read.
     *
     * @param courseId the course to access
     * @param user     the viewer
     * @return true for a student without staff privileges
     * @throws AccessForbiddenException if the viewer has no access to the course
     */
    public boolean checkCourseAccessAndIsOnlyStudent(long courseId, User user) {
        return checkCourseAccessAndIsOnlyStudent(courseId, user.getId(), () -> hasAdminAccess(user));
    }

    /**
     * Same as {@link #checkCourseAccessAndIsOnlyStudent(long, User)} for the owner of a calendar subscription, who is normally not the current principal.
     *
     * @param courseId   the course to access
     * @param subscriber the owner of the subscription
     * @return true for a student without staff privileges
     * @throws AccessForbiddenException if the subscriber has no access to the course
     */
    public boolean checkCourseAccessAndIsOnlyStudent(long courseId, CalendarSubscriber subscriber) {
        return checkCourseAccessAndIsOnlyStudent(courseId, subscriber.id(), () -> {
            boolean isCurrentUser = SecurityUtils.getCurrentUserLogin().filter(subscriber.login()::equals).isPresent();
            return isCurrentUser ? isCurrentUserAdminAccessEnabled() : subscriber.administrator();
        });
    }

    private boolean checkCourseAccessAndIsOnlyStudent(long courseId, long userId, BooleanSupplier hasAdminAccess) {
        var roles = userCourseRoleRepository.findRolesInCourse(userId, courseId);
        if (roles.stream().anyMatch(role -> role.isAtLeast(CourseRole.TEACHING_ASSISTANT)) || hasAdminAccess.getAsBoolean()) {
            return false;
        }
        if (!roles.contains(CourseRole.STUDENT)) {
            throw new AccessForbiddenException("course", courseId);
        }
        return true;
    }

    /**
     * Whether the user is a student in the course and nothing more, identified by id.
     *
     * @param courseId the course to check in
     * @param user     the user to check
     * @return true if the user is only a student in the course
     */
    @CheckReturnValue
    public boolean isOnlyStudentInCourse(long courseId, @Nullable User user) {
        return hasCourseRole(user, courseId, CourseRole.STUDENT) && !isAtLeastTeachingAssistantInCourse(courseId, user);
    }

    /**
     * The course role check needs nothing from the course but its id: it answers from the user's course roles, and
     * falls back to a membership query keyed by the same id. Callers that already know the id can therefore skip
     * loading the course entity, which is what the git request path does - it used to fetch all of it, twice for an
     * exam exercise, to supply this one value.
     *
     * @param user     the user whose role is being checked, or null for the current user
     * @param courseId the course to check the role in
     * @param minimum  the lowest role that satisfies the check
     * @return true if the user holds at least that role in the course
     */
    private boolean hasCourseRoleAtLeast(@Nullable User user, long courseId, CourseRole minimum) {
        if (user == null) {
            return currentUserHasCourseRole(courseId, CourseRole.valuesAtLeast(minimum));
        }
        if (user.isCourseRolesLoaded()) {
            return user.getRolesInCourse(courseId).stream().anyMatch(role -> role.isAtLeast(minimum));
        }
        return userCourseRoleRepository.existsByUser_IdAndCourse_IdAndRoleIn(user.getId(), courseId, CourseRole.valuesAtLeast(minimum));
    }

    /**
     * Checks if the currently logged-in user is at least an editor in the course of the given exercise.
     * The course is identified from either {@link Exercise#course(Course)} or {@link Exam#getCourse()}
     *
     * @param exercise belongs to a course that will be checked for permission rights
     * @return true if the currently logged-in user is at least an editor (also if the user is instructor or admin), false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastEditorForExercise(@NonNull Exercise exercise) {
        return isAtLeastEditorInCourse(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow(), null);
    }

    /**
     * Checks if the currently logged-in user is at least an editor in the course of the given exercise.
     * The course is identified from either exercise. Course or exercise.exerciseGroup.exam.course
     *
     * @param exercise belongs to a course that will be checked for permission rights
     * @param user     the user whose permissions should be checked
     * @return true if the currently logged-in user is at least an editor, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastEditorForExercise(@NonNull Exercise exercise, @Nullable User user) {
        return isAtLeastEditorInCourse(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow(), user);
    }

    /**
     * Checks if the passed user is at least an editor in the given course.
     * Throws an AccessForbiddenException if the user has no access which returns a 403
     *
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     */
    private void checkIsAtLeastEditorInCourseElseThrow(@NonNull Course course, @Nullable User user) {
        if (!isAtLeastEditorInCourse(course, user)) {
            throw new AccessForbiddenException("Course", course.getId());
        }
    }

    /**
     * Checks if the passed user is at least an editor in the given course.
     *
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     * @return true if the passed user is at least an editor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastEditorInCourse(@NonNull Course course, @Nullable User user) {
        return hasCourseRoleAtLeast(user, course, CourseRole.EDITOR) || hasAdminAccess(user);
    }

    /**
     * Checks if the passed user is at least an editor in the given course.
     *
     * @param login    the login of the user that needs to be checked
     * @param courseId the id of the course that needs to be checked
     * @return true if the user is at least an editor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastEditorInCourse(String login, long courseId) {
        return userRepository.isAtLeastEditorInCourse(login, courseId) || hasCurrentUserAdminAccess(login);
    }

    /**
     * Checks if the current user is at least an editor in the given course.
     *
     * @param courseId the id of the course that needs to be checked
     * @return true if the user is at least an editor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastEditorInCourse(long courseId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastEditorInCourse(login, courseId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Given any type of exercise, the method returns if the current user is at least TA for the course the exercise belongs to. If exercise is not present, it will return false,
     * because the optional will be empty, and therefore `isPresent()` will return false This is due how `filter` works: If a value is present, apply the provided mapping function
     * to it, and if the result is non-null, return an Optional describing the result. Otherwise, return an empty Optional.
     * <a href="https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/Optional.html#filter(java.util.function.Predicate)">...</a>
     *
     * @param exercise the exercise that needs to be checked
     * @param <T>      The type of the concrete exercise, because Exercise is an abstract class
     * @return true if the user is at least a teaching assistant (also if the user is instructor or admin) in the course of the given exercise
     */
    @CheckReturnValue
    public <T extends Exercise> boolean isAtLeastTeachingAssistantForExercise(Optional<T> exercise) {
        return exercise.filter(this::isAtLeastTeachingAssistantForExercise).isPresent();
    }

    /**
     * Checks if the currently logged-in user is at least a teaching assistant in the course of the given exercise.
     * The course is identified from either {@link Exercise#course(Course)} or {@link Exam#getCourse()}
     *
     * @param exercise belongs to a course that will be checked for permission rights
     * @return true if the currently logged-in user is at least a teaching assistant (also if the user is instructor or admin), false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastTeachingAssistantForExercise(@NonNull Exercise exercise) {
        return isAtLeastTeachingAssistantInCourse(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow(), null);
    }

    /**
     * Checks if the passed user is at least a teaching assistant in the course of the given exercise.
     * The course is identified from {@link Exercise#getCourseViaExerciseGroupOrCourseMember()}
     *
     * @param exercise the exercise that needs to be checked
     * @param user     the user whose permissions should be checked
     * @return true if the passed user is at least a teaching assistant (also if the user is instructor or admin), false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastTeachingAssistantForExercise(@NonNull Exercise exercise, @Nullable User user) {
        return isAtLeastTeachingAssistantInCourse(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow(), user);
    }

    /**
     * checks if the currently logged-in user is at least a student in the course of the given exercise.
     *
     * @param exercise belongs to a course that will be checked for permission rights
     * @return true if the currently logged-in user is at least a student (also if the user is teaching assistant, instructor or admin), false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastStudentForExercise(@NonNull Exercise exercise) {
        return isAtLeastStudentForExercise(exercise, null);
    }

    /**
     * checks if the currently logged-in user is at least a student in the course of the given exercise.
     *
     * @param exercise belongs to a course that will be checked for permission rights
     * @param user     the user whose permissions should be checked
     * @return true if the currently logged-in user is at least a student (also if the user is teaching assistant, instructor or admin), false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastStudentForExercise(@NonNull Exercise exercise, @Nullable User user) {
        return isAtLeastStudentInCourse(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow(), user);
    }

    /**
     * Checks if the passed user is at least a teaching assistant in the given course.
     * Throws an AccessForbiddenException if the user has no access which returns a 403
     *
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     */
    private void checkIsAtLeastTeachingAssistantInCourseElseThrow(@NonNull Course course, @Nullable User user) {
        if (!isAtLeastTeachingAssistantInCourse(course, user)) {
            throw new AccessForbiddenException("Course", course.getId());
        }
    }

    /**
     * Checks if the passed user is at least a teaching assistant in the given course.
     *
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     * @return true if the passed user is at least a teaching assistant in the course (also if the user is editor, instructor or admin), false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastTeachingAssistantInCourse(@NonNull Course course, @Nullable User user) {
        return hasCourseRoleAtLeast(user, course, CourseRole.TEACHING_ASSISTANT) || hasAdminAccess(user);
    }

    /**
     * Checks if the passed user is at least a teaching assistant in the given course.
     *
     * @param login    the login of the user that needs to be checked
     * @param courseId the id of the course that needs to be checked
     * @return true if the user is at least a teaching assistant in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastTeachingAssistantInCourse(String login, long courseId) {
        return userRepository.isAtLeastTeachingAssistantInCourse(login, courseId) || hasCurrentUserAdminAccess(login);
    }

    /**
     * Checks if the current user is at least a teaching assistant in the given course.
     *
     * @param courseId the id of the course that needs to be checked
     * @return true if the user is at least a teaching assistant in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastTeachingAssistantInCourse(long courseId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastTeachingAssistantInCourse(login, courseId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks if the passed user is at least a student in the given course.
     * Throws an AccessForbiddenException if the user has no access which returns a 403
     *
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     */
    private void checkIsAtLeastStudentInCourseElseThrow(@NonNull Course course, @Nullable User user) {
        if (!isAtLeastStudentInCourse(course, user)) {
            throw new AccessForbiddenException("Course", course.getId());
        }
    }

    /**
     * checks if the passed user is at least a student in the given course
     *
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     * @return true if the passed user is at least a student in the course (also if the user is teaching assistant, instructor or admin), false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastStudentInCourse(@NonNull Course course, @Nullable User user) {
        return hasCourseRoleAtLeast(user, course, CourseRole.STUDENT) || hasAdminAccess(user);
    }

    /**
     * Checks if the current user is at least a student in the given course.
     *
     * @param courseId the id of the course that needs to be checked
     * @return true if the user is at least a student in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastStudentInCourse(long courseId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        if (VERIFIED_MEMBERSHIP.isBound()) {
            var membership = VERIFIED_MEMBERSHIP.get();
            if (membership.courseId() == courseId && userLogin.filter(membership.login()::equals).isPresent()) {
                return true;
            }
        }
        return userLogin.filter(login -> userRepository.isAtLeastStudentInCourse(login, courseId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks course access before assembling a read-only response. Nested sections can independently check the same
     * membership without another database round trip. The binding ends when the read returns or throws. Never use
     * this around membership changes. Administrator elevation and higher course roles are always checked separately.
     *
     * @param courseId course to read
     * @param read     synchronous read of the course
     * @param <T>      response type
     * @return the authorized response
     */
    public <T> T readWithCourseMembership(long courseId, Supplier<T> read) {
        var login = SecurityUtils.getCurrentUserLogin();
        if (login.isPresent() && userRepository.isAtLeastStudentInCourse(login.get(), courseId)) {
            return ScopedValue.where(VERIFIED_MEMBERSHIP, new CourseMembership(login.get(), courseId)).call(read::get);
        }
        if (!isCurrentUserAdminAccessEnabled()) {
            throw new AccessForbiddenException("Course", courseId);
        }
        return read.get();
    }

    /**
     * Checks if the currently logged-in user is at least an instructor in the course of the given exercise.
     * The course is identified from either exercise. Course or exercise.exerciseGroup.exam.course
     *
     * @param exercise belongs to a course that will be checked for permission rights
     * @param user     the user whose permissions should be checked
     * @return true if the currently logged-in user is at least an instructor (or admin), false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastInstructorForExercise(@NonNull Exercise exercise, @Nullable User user) {
        return isAtLeastInstructorInCourse(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow(), user);
    }

    /**
     * checks if the currently logged-in user is at least an instructor in the course of the given exercise.
     *
     * @param exercise belongs to a course that will be checked for permission rights
     * @return true if the currently logged-in user is at least an instructor (or admin), false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastInstructorForExercise(@NonNull Exercise exercise) {
        return isAtLeastInstructorForExercise(exercise, null);
    }

    /**
     * Convenience method: Checks if the passed user has at least the given role for the given lecture.
     * Throws an AccessForbiddenException if the user has no access which returns a 403
     *
     * @param role    the role that should be checked
     * @param lecture belongs to a course that will be checked for permission rights
     * @param user    the user whose permissions should be checked
     */
    public void checkHasAtLeastRoleForLectureElseThrow(@NonNull Role role, @NonNull Lecture lecture, @Nullable User user) {
        checkHasAtLeastRoleInCourseElseThrow(role, lecture.getCourse(), user);
    }

    /**
     * Convenience method: Checks if the passed user has at least the given role for the given exercise.
     * Throws an AccessForbiddenException if the user has no access which returns a 403
     *
     * @param role     the role that should be checked
     * @param exercise belongs to a course that will be checked for permission rights
     * @param user     the user whose permissions should be checked
     */
    public void checkHasAtLeastRoleForExerciseElseThrow(@NonNull Role role, @NonNull Exercise exercise, @Nullable User user) {
        checkHasAtLeastRoleInCourseElseThrow(role, exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow(), user);
    }

    /**
     * Checks if the passed user has at least the given role in the given course.
     * Throws an AccessForbiddenException if the user has no access which returns a 403
     *
     * @param role   the role that should be checked
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     */
    public void checkHasAtLeastRoleInCourseElseThrow(@NonNull Role role, @NonNull Course course, @Nullable User user) {
        // Note: the consumer is necessary to get an exhaustive check for the switch expression here, also see https://stackoverflow.com/questions/66204407
        Consumer<User> consumer = switch (role) {
            case SUPER_ADMIN -> userOrNull -> {
                if (!isSuperAdmin(userOrNull) || !hasAdminAccess(userOrNull)) {
                    throw new AccessForbiddenException();
                }
            };
            case ADMIN -> userOrNull -> {
                if (!hasAdminAccess(userOrNull)) {
                    throw new AccessForbiddenException();
                }
            };
            case INSTRUCTOR -> userOrNull -> checkIsAtLeastInstructorInCourseElseThrow(course, userOrNull);
            case EDITOR -> userOrNull -> checkIsAtLeastEditorInCourseElseThrow(course, userOrNull);
            case TEACHING_ASSISTANT -> userOrNull -> checkIsAtLeastTeachingAssistantInCourseElseThrow(course, userOrNull);
            case STUDENT -> userOrNull -> checkIsAtLeastStudentInCourseElseThrow(course, userOrNull);
            // anonymous users never have access to courses, so we have to throw an exception
            case ANONYMOUS -> throw new IllegalArgumentException("The role anonymous does not make sense in this context");
        };
        consumer.accept(user);
    }

    /**
     * Checks if the passed user is at least instructor in the given course.
     * Throws an AccessForbiddenException if the user has no access which returns a 403
     *
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     */
    private void checkIsAtLeastInstructorInCourseElseThrow(@NonNull Course course, @Nullable User user) {
        if (!isAtLeastInstructorInCourse(course, user)) {
            throw new AccessForbiddenException("Course", course.getId());
        }
    }

    /**
     * checks if the passed user is at least instructor in the given course
     *
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     * @return true if the passed user is at least instructor in the course (also if the user is admin), false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastInstructorInCourse(@NonNull Course course, @Nullable User user) {
        return isAtLeastInstructorInCourse(course.getId(), user);
    }

    /**
     * Checks the instructor role using the viewer's loaded course roles when available.
     *
     * @param courseId the course
     * @param user     the viewer, or null for the current user
     * @return whether the viewer has instructor access
     */
    @CheckReturnValue
    public boolean isAtLeastInstructorInCourse(long courseId, @Nullable User user) {
        return hasCourseRoleAtLeast(user, courseId, CourseRole.INSTRUCTOR) || hasAdminAccess(user);
    }

    /**
     * Checks if the passed user is at least an instructor in the given course.
     *
     * @param login    the login of the user that needs to be checked
     * @param courseId the id of the course that needs to be checked
     * @return true if the user is at least an instructor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastInstructorInCourse(String login, long courseId) {
        return userRepository.isAtLeastInstructorInCourse(login, courseId) || hasCurrentUserAdminAccess(login);
    }

    /**
     * Checks if the current user is at least an instructor in the given course.
     *
     * @param courseId the id of the course that needs to be checked
     * @return true if the user is at least an instructor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastInstructorInCourse(long courseId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastInstructorInCourse(login, courseId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * checks if the passed user is instructor in the given course
     *
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     * @return true, if user is instructor of this course, otherwise false
     */
    @CheckReturnValue
    public boolean isInstructorInCourse(@NonNull Course course, @Nullable User user) {
        return hasCourseRole(user, course, CourseRole.INSTRUCTOR);
    }

    /**
     * checks if the passed user is editor in the given course
     *
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     * @return true, if user is an editor of this course, otherwise false
     */
    @CheckReturnValue
    public boolean isEditorInCourse(@NonNull Course course, @Nullable User user) {
        return hasCourseRole(user, course, CourseRole.EDITOR);
    }

    /**
     * checks if the currently logged-in user is teaching assistant of this course
     *
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     * @return true, if user is teaching assistant of this course, otherwise false
     */
    @CheckReturnValue
    public boolean isTeachingAssistantInCourse(@NonNull Course course, @Nullable User user) {
        return hasCourseRole(user, course, CourseRole.TEACHING_ASSISTANT);
    }

    /**
     * checks if the currently logged-in user is only a student of this course. This means the user is NOT a tutor, NOT an editor, NOT an instructor and NOT an ADMIN
     *
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     * @return true, if user is only student of this course, otherwise false
     */
    @CheckReturnValue
    public boolean isOnlyStudentInCourse(@NonNull Course course, @Nullable User user) {
        return hasCourseRole(user, course, CourseRole.STUDENT) && !isAtLeastTeachingAssistantInCourse(course, user);
    }

    /**
     * checks if the currently logged-in user is student in the given course
     *
     * @param course the course that needs to be checked
     * @param user   the user whose permissions should be checked
     * @return true, if user is student of this course, otherwise false
     */
    @CheckReturnValue
    public boolean isStudentInCourse(@NonNull Course course, @Nullable User user) {
        return hasCourseRole(user, course, CourseRole.STUDENT);
    }

    /**
     * checks if the currently logged-in user is owner of the given participation
     *
     * @param participation the participation that needs to be checked
     * @return true, if user is student is owner of this participation, otherwise false
     */
    @CheckReturnValue
    public boolean isOwnerOfParticipation(@NonNull StudentParticipation participation) {
        if (participation.getParticipant() == null) {
            return false;
        }
        else {
            return participation.isOwnedBy(SecurityUtils.getCurrentUserLogin().orElseThrow());
        }
    }

    /**
     * checks if the currently logged-in user is owner of the given participation
     *
     * @param participation the participation that needs to be checked
     * @throws AccessForbiddenException if active user isn't owner of participation
     */
    public void isOwnerOfParticipationElseThrow(@NonNull StudentParticipation participation) throws AccessForbiddenException {
        if (!isOwnerOfParticipation(participation)) {
            throw new AccessForbiddenException("participation", participation.getId());
        }
    }

    /**
     * checks if the currently logged-in user is owner of the given participation
     *
     * @param participation the participation that needs to be checked
     * @param user          the user whose permissions should be checked
     * @return true, if user is student is owner of this participation, otherwise false
     */
    @CheckReturnValue
    public boolean isOwnerOfParticipation(@NonNull StudentParticipation participation, @Nullable User user) {
        if (participation.getParticipant() == null) {
            return false;
        }

        if (participation.getParticipant() instanceof Team team && !Hibernate.isInitialized(team.getStudents())) {
            participation.setParticipant(teamRepository.findWithStudentsByIdElseThrow(team.getId()));
        }

        return participation.isOwnedBy(user == null ? userRepository.getCurrentUserLogin() : user.getLogin());
    }

    /**
     * checks if the currently logged-in user is owner of the given team
     *
     * @param team the team that needs to be checked
     * @param user the user whose permissions should be checked
     * @return true if user is owner of this team, otherwise false
     */
    @CheckReturnValue
    public boolean isOwnerOfTeam(@NonNull Team team, @NonNull User user) {
        return user.equals(team.getOwner());
    }

    /**
     * checks if the currently logged-in user is student of the given team
     *
     * @param course        the course to which the team belongs to (acts as scope for team short name)
     * @param teamShortName the short name of the team that needs to be checked
     * @param user          the user whose permissions should be checked
     * @return true, if user is student is owner of this team, otherwise false
     */
    @CheckReturnValue
    public boolean isStudentInTeam(@NonNull Course course, String teamShortName, @NonNull User user) {
        return userRepository.findAllInTeam(course.getId(), teamShortName).contains(user);
    }

    /**
     * Checks if the passed user is allowed to see the given course exercise, i.e. if the passed user is at least a student in the course
     * NOTE: it MUST be a course exercise, otherwise an AccessForbiddenException will be thrown due to security reasons
     *
     * @param exercise the course exercise that needs to be checked
     * @param user     the user whose permissions should be checked
     * @return true, if user is allowed to see this exercise, otherwise false
     */
    @CheckReturnValue
    public boolean isAllowedToSeeCourseExercise(@NonNull Exercise exercise, @Nullable User user) {
        if (exercise.getExerciseGroup() != null) {
            throw new AccessForbiddenException();
        }
        if (hasAdminAccess(user)) {
            return true;
        }
        Course course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        return isAtLeastTeachingAssistantInCourse(course, user) || (isStudentInCourse(course, user) && exercise.isVisibleToStudents());
    }

    /**
     * Determines if a user is allowed to see a lecture unit
     *
     * @param lectureUnit the lectureUnit for which to check permission
     * @param user        the user for which to check permission
     * @return true if the user is allowed, false otherwise
     */
    @CheckReturnValue
    public boolean isAllowedToSeeLectureUnit(@NonNull LectureUnit lectureUnit, @Nullable User user) {
        if (hasAdminAccess(user)) {
            return true;
        }
        Course course = lectureUnit.getLecture().getCourse();
        return isAtLeastTeachingAssistantInCourse(course, user) || (isStudentInCourse(course, user) && lectureUnit.isVisibleToStudents());
    }

    /**
     * NOTE: this method should only be used in a REST Call context, when the SecurityContext is correctly setup.
     * Preferably use the method isAdmin(user) below
     * <p>
     * Checks if the currently logged-in user is an admin user
     *
     * @return true, if user is admin, otherwise false
     */
    @CheckReturnValue
    public boolean isAdmin() {
        return SecurityUtils.isCurrentUserInRole(Role.ADMIN.getAuthority()) || SecurityUtils.isCurrentUserInRole(Role.SUPER_ADMIN.getAuthority());
    }

    /**
     * Checks if the given authority names contain admin or super admin authority
     *
     * @param authorities set of authority names to check
     * @return true if authorities contain admin or super admin authority, otherwise false
     */
    public static boolean isAdminByAuthorityName(Set<String> authorities) {
        if (authorities == null) {
            return false;
        }

        return authorities.contains(Authority.ADMIN_AUTHORITY.getName()) || authorities.contains(Authority.SUPER_ADMIN_AUTHORITY.getName());
    }

    /**
     * Checks if the given authorities contain admin or super admin authority
     *
     * @param authorities set of authorities to check
     * @return true if authorities contain admin or super admin authority, otherwise false
     */
    public static boolean isAdmin(Set<Authority> authorities) {
        if (authorities == null) {
            return false;
        }

        return authorities.contains(Authority.ADMIN_AUTHORITY) || authorities.contains(Authority.SUPER_ADMIN_AUTHORITY);
    }

    /**
     * Checks if the passed user is an admin user
     *
     * @param user the user with authorities. If the user is null, the currently logged-in user will be used.
     * @return true, if user is admin, otherwise false
     */
    @CheckReturnValue
    public boolean isAdmin(@Nullable User user) {
        if (user == null) {
            return isAdmin();
        }
        return user.getAuthorities().contains(Authority.ADMIN_AUTHORITY) || user.getAuthorities().contains(Authority.SUPER_ADMIN_AUTHORITY);
    }

    /**
     * Checks if the passed user is an admin user
     *
     * @param login the login of the user that needs to be checked
     * @return true, if user is admin, otherwise false
     */
    @CheckReturnValue
    public boolean isAdmin(@NonNull String login) {
        return userRepository.isAdmin(login);
    }

    /**
     * Checks whether the current request may exercise the global administrator override. Use this method for data selection and current-caller authorization. Use
     * {@link #isAdmin(User)} only to classify an arbitrary account independently of the current request.
     *
     * @return true if administrator elevation is active for the current request
     */
    @CheckReturnValue
    public boolean isCurrentUserAdminAccessEnabled() {
        // The same decision as ElevatedAccessService.isAdminElevationActive, expressed through the same predicate so the
        // two cannot drift. Reading the session first preserves the zero-query fast path for ordinary users; the
        // repository predicate then rejects a token that outlived the administrator role it was issued for.
        if (!ElevationClaims.isRequestElevated(SecurityContextHolder.getContext().getAuthentication(), isPasskeyRequiredForAdministratorFeatures)) {
            return false;
        }
        return SecurityUtils.getCurrentUserLogin().filter(userRepository::isAdmin).isPresent();
    }

    private boolean hasCurrentUserAdminAccess(String login) {
        return SecurityUtils.getCurrentUserLogin().filter(login::equals).isPresent() && isCurrentUserAdminAccessEnabled();
    }

    /**
     * Preserves account classification for genuinely arbitrary users and internal processing, while requiring request elevation when the supplied user is the current caller.
     * <p>
     * The account half is read from the account the caller already loaded rather than asked for again. The per-course
     * overloads run once per course in a list - {@code CourseService#findAllForDashboardWithExercisesForUser}
     * loops over the dashboard's courses - so a query here would cost one round trip per course for an administrator.
     */
    private boolean hasAdminAccess(@Nullable User user) {
        if (user == null) {
            return isCurrentUserAdminAccessEnabled();
        }
        boolean isCurrentUser = SecurityUtils.getCurrentUserLogin().filter(login -> Objects.equals(login, user.getLogin())).isPresent();
        if (user.getAuthorities() == null || !Hibernate.isInitialized(user.getAuthorities())) {
            // The caller loaded the account without its authorities, so the database answers instead of a second load.
            return isCurrentUser ? isCurrentUserAdminAccessEnabled() : userRepository.isAdmin(user.getLogin());
        }
        if (!isCurrentUser) {
            return isAdmin(user);
        }
        return ElevationClaims.isRequestElevated(SecurityContextHolder.getContext().getAuthentication(), isPasskeyRequiredForAdministratorFeatures) && isActiveAdministrator(user);
    }

    /**
     * The account half of administrator elevation, answered from an account the caller already loaded. This is what
     * {@link de.tum.cit.aet.artemis.account.repository.UserRepository#isAdmin(String)} asks the database, including its
     * requirement that the account is activated and not deleted, so a token that outlived the role it was issued for is
     * rejected here as well.
     *
     * @param user the loaded account
     * @return whether it is an active administrator
     */
    private static boolean isActiveAdministrator(User user) {
        return user.getActivated() && !user.isDeleted() && isAdmin(user.getAuthorities());
    }

    /**
     * Checks if the passed user is an admin user. Throws an AccessForbiddenException in case the user is not an admin
     *
     * @param user the user with authorities. If the user is null, the current caller is checked, which then has to
     *                 hold administrator elevation rather than only the administrator role.
     **/
    public void checkIsAdminElseThrow(@Nullable User user) {
        if (!hasAdminAccess(user)) {
            throw new AccessForbiddenException();
        }
    }

    /**
     * NOTE: this method should only be used in a REST Call context, when the SecurityContext is correctly setup.
     * Preferably use the method isSuperAdmin(user) below
     * <p>
     * Checks if the currently logged-in user is a super admin user
     *
     * @return true, if user is super admin, otherwise false
     */
    @CheckReturnValue
    public boolean isSuperAdmin() {
        if (!SecurityUtils.isCurrentUserInRole(Role.SUPER_ADMIN.getAuthority())) {
            return false;
        }
        return SecurityUtils.getCurrentUserLogin().filter(userRepository::isSuperAdmin).isPresent();
    }

    /**
     * Checks if the passed user is a super admin user
     *
     * @param user the user with authorities. If the user is null, the currently logged-in user will be used.
     * @return true, if user is super admin, otherwise false
     */
    @CheckReturnValue
    public boolean isSuperAdmin(@Nullable User user) {
        if (user == null) {
            return isSuperAdmin();
        }
        return user.getAuthorities().contains(Authority.SUPER_ADMIN_AUTHORITY);
    }

    /**
     * Checks if the passed user is a super admin user
     *
     * @param login the login of the user that needs to be checked
     * @return true, if user is super admin, otherwise false
     */
    @CheckReturnValue
    public boolean isSuperAdmin(@NonNull String login) {
        return userRepository.isSuperAdmin(login);
    }

    /**
     * Checks if the passed user is a super admin user. Throws an AccessForbiddenException in case the user is not a super admin
     *
     * @param user the user with authorities. If the user is null, the current caller is checked, which then has to
     *                 hold administrator elevation rather than only the super-administrator role.
     **/
    public void checkIsSuperAdminElseThrow(@Nullable User user) {
        if (!isSuperAdmin(user) || !hasAdminAccess(user)) {
            throw new AccessForbiddenException();
        }
    }

    /**
     * Checks result eligibility for an explicitly selected owner or instructor view.
     * The user is allowed to retrieve the result if they are at least a student in the corresponding course, the submission is their submission (or, in the
     * instructor view, they are an instructor of the course), the assessment due date of the corresponding exercise is in the past (or not set) and the
     * result is finished. In the instructor view, instructors are also allowed to retrieve the results of test runs at any time.
     *
     * @param context        the owning participation with its exercise
     * @param assessed       whether an assessor has finished the requested result
     * @param instructorView whether the endpoint permits instructor access beyond ownership
     * @return whether the result is visible in this view
     */
    @CheckReturnValue
    public boolean isUserAllowedToGetResult(ParticipationContextDTO context, boolean assessed, boolean instructorView) {
        long exerciseId = context.exercise().id();
        boolean instructor = instructorView && isAtLeastInstructorInExercise(exerciseId);
        if (instructor && context.participation().testRun()) {
            return true;
        }

        return isAtLeastStudentInExercise(exerciseId) && (context.isOwnedBy(SecurityUtils.getCurrentUserLogin().orElseThrow()) || instructor)
                && ExerciseDateService.isAfterAssessmentDueDate(context.exercise()) && assessed;
    }

    /**
     * Tutors of an exercise are allowed to assess the submissions, but only instructors are allowed to assess with a specific result
     *
     * @param exercise Exercise of the submission
     * @param user     User the requests the assessment
     * @param resultId of the result the teaching assistant wants to assess
     * @return true if caller is allowed to assess submissions
     */
    @CheckReturnValue
    public boolean isAllowedToAssessExercise(Exercise exercise, User user, Long resultId) {
        return this.isAtLeastTeachingAssistantForExercise(exercise, user) && (resultId == null || isAtLeastInstructorForExercise(exercise, user));
    }

    public void checkGivenExerciseIdSameForExerciseInRequestBodyElseThrow(Long exerciseId, Exercise exerciseInRequestBody) {
        checkGivenExerciseIdSameForExerciseRequestBodyIdElseThrow(exerciseId, exerciseInRequestBody.getId());
    }

    public void checkIsAllowedToAssessExerciseElseThrow(Exercise exercise, User user, Long resultId) {
        if (!isAllowedToAssessExercise(exercise, user, resultId)) {
            throw new AccessForbiddenException("You are not allowed to assess this exercise!");
        }
    }

    /**
     * Checks if the current user has at least the given role in the given course.
     *
     * @param role     the role that should be checked
     * @param courseId the id of the course that needs to be checked
     * @return true if the user has at least the role in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastRoleInCourse(Role role, long courseId) {
        return switch (role) {
            case SUPER_ADMIN -> isSuperAdmin() && isCurrentUserAdminAccessEnabled();
            case ADMIN -> isCurrentUserAdminAccessEnabled();
            case INSTRUCTOR -> isAtLeastInstructorInCourse(courseId);
            case EDITOR -> isAtLeastEditorInCourse(courseId);
            case TEACHING_ASSISTANT -> isAtLeastTeachingAssistantInCourse(courseId);
            case STUDENT -> isAtLeastStudentInCourse(courseId);
            case ANONYMOUS -> false;
        };
    }

    public void checkIsAtLeastRoleInCourseElseThrow(Role role, long courseId) {
        if (!isAtLeastRoleInCourse(role, courseId)) {
            throw new AccessForbiddenException("Course", courseId);
        }
    }

    /**
     * Check membership and resolve the current viewer in a single read. Administrator access still requires elevation.
     *
     * @param courseId course the viewer wants to access
     * @param minimum  lowest role allowed to view the resource
     * @return the authorized viewer's id and login
     */
    public UserWithIdAndLoginDTO getCurrentUserWithCourseAccessElseThrow(long courseId, CourseRole minimum) {
        var viewer = userRepository.findCourseAccessByLogin(userRepository.getCurrentUserLogin(), courseId, CourseRole.valuesAtLeast(minimum))
                .orElseThrow(() -> new EntityNotFoundException("User"));
        if (!viewer.hasRequiredRole() && !isCurrentUserAdminAccessEnabled()) {
            // Only a denied staff-only read needs to distinguish an enrolled student from a course outsider.
            if (minimum != CourseRole.STUDENT && userRepository.isAtLeastStudentInCourse(viewer.login(), courseId)) {
                throw new AccessForbiddenException();
            }
            throw new AccessForbiddenException("Course", courseId);
        }
        return new UserWithIdAndLoginDTO(viewer.id(), viewer.login());
    }

    /**
     * Checks if the current user is at least an instructor in the given exercise.
     *
     * @param exerciseId the id of the exercise that needs to be checked
     * @return true if the user is at least an instructor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastStudentInExercise(long exerciseId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastStudentInExercise(login, exerciseId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks if the current user is at least an instructor in the given exercise.
     *
     * @param exerciseId the id of the exercise that needs to be checked
     * @return true if the user is at least an instructor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastTeachingAssistantInExercise(long exerciseId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastTeachingAssistantInExercise(login, exerciseId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks if the passed user is at least a teaching assistant in the given exercise.
     *
     * @param login      the login of the user that needs to be checked
     * @param exerciseId the id of the exercise that needs to be checked
     * @return true if the user is at least a teaching assistant in the exercise, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastTeachingAssistantInExercise(String login, long exerciseId) {
        return userRepository.isAtLeastTeachingAssistantInExercise(login, exerciseId) || hasCurrentUserAdminAccess(login);
    }

    /**
     * Checks if the passed user is at least an editor in the given exercise.
     *
     * @param login      the login of the user that needs to be checked
     * @param exerciseId the id of the exercise that needs to be checked
     * @return true if the user is at least an editor in the exercise, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastEditorInExercise(String login, long exerciseId) {
        return userRepository.isAtLeastEditorInExercise(login, exerciseId) || hasCurrentUserAdminAccess(login);
    }

    /**
     * Checks if the current user is at least an editor in the given exercise.
     *
     * @param exerciseId the id of the exercise that needs to be checked
     * @return true if the user is at least an editor in the exercise, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastEditorInExercise(long exerciseId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastEditorInExercise(login, exerciseId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks if the current user is at least an instructor in the given exercise.
     *
     * @param exerciseId the id of the exercise that needs to be checked
     * @return true if the user is at least an instructor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastInstructorInExercise(long exerciseId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastInstructorInExercise(login, exerciseId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks if the passed user is at least an instructor in the given exercise.
     *
     * @param login      the login of the user that needs to be checked
     * @param exerciseId the id of the exercise that needs to be checked
     * @return true if the user is at least an instructor in the exercise, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastInstructorInExercise(String login, long exerciseId) {
        return userRepository.isAtLeastInstructorInExercise(login, exerciseId) || hasCurrentUserAdminAccess(login);
    }

    /**
     * Checks if the current user has at least the given role in the given exercise.
     *
     * @param role       the role that should be checked
     * @param exerciseId the id of the exercise that needs to be checked
     * @return true if the user has at least the role in the exercise, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastRoleInExercise(Role role, long exerciseId) {
        return switch (role) {
            case SUPER_ADMIN -> isSuperAdmin() && isCurrentUserAdminAccessEnabled();
            case ADMIN -> isCurrentUserAdminAccessEnabled();
            case INSTRUCTOR -> isAtLeastInstructorInExercise(exerciseId);
            case EDITOR -> isAtLeastEditorInExercise(exerciseId);
            case TEACHING_ASSISTANT -> isAtLeastTeachingAssistantInExercise(exerciseId);
            case STUDENT -> isAtLeastStudentInExercise(exerciseId);
            case ANONYMOUS -> false;
        };
    }

    public void checkIsAtLeastRoleInExerciseElseThrow(Role role, long exerciseId) {
        if (!isAtLeastRoleInExercise(role, exerciseId)) {
            throw new AccessForbiddenException("Exercise", exerciseId);
        }
    }

    /**
     * Checks if the current user is at least an instructor in the given lecture unit.
     *
     * @param lectureUnitId the id of the lecture unit that needs to be checked
     * @return true if the user is at least an instructor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastStudentInLectureUnit(long lectureUnitId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastStudentInLectureUnit(login, lectureUnitId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks if the current user is at least an instructor in the given lecture unit.
     *
     * @param lectureUnitId the id of the lecture unit that needs to be checked
     * @return true if the user is at least an instructor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastTeachingAssistantInLectureUnit(long lectureUnitId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastTeachingAssistantInLectureUnit(login, lectureUnitId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks if the current user is at least an editor in the given lecture unit.
     *
     * @param lectureUnitId the id of the lecture unit that needs to be checked
     * @return true if the user is at least an instructor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastEditorInLectureUnit(long lectureUnitId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastEditorInLectureUnit(login, lectureUnitId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks if the current user is at least an instructor in the given lecture unit.
     *
     * @param lectureUnitId the id of the lecture unit that needs to be checked
     * @return true if the user is at least an instructor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastInstructorInLectureUnit(long lectureUnitId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastInstructorInLectureUnit(login, lectureUnitId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks if the current user is at least an instructor in the given lecture.
     *
     * @param lectureId the id of the lecture that needs to be checked
     * @return true if the user is at least an instructor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastStudentInLecture(long lectureId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastStudentInLecture(login, lectureId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks if the current user is at least an instructor in the given lecture.
     *
     * @param lectureId the id of the lecture that needs to be checked
     * @return true if the user is at least an instructor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastTeachingAssistantInLecture(long lectureId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastTeachingAssistantInLecture(login, lectureId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks if the current user is at least an editor in the given lecture.
     *
     * @param lectureId the id of the lecture that needs to be checked
     * @return true if the user is at least an instructor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastEditorInLecture(long lectureId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastEditorInLecture(login, lectureId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks if the current user is at least an instructor in the given lecture.
     *
     * @param lectureId the id of the lecture that needs to be checked
     * @return true if the user is at least an instructor in the course, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastInstructorInLecture(long lectureId) {
        final var userLogin = SecurityUtils.getCurrentUserLogin();
        return userLogin.filter(login -> userRepository.isAtLeastInstructorInLecture(login, lectureId)).isPresent() || isCurrentUserAdminAccessEnabled();
    }

    /**
     * Checks if the current user has at least the given role in the given lecture unit.
     *
     * @param role          the role that should be checked
     * @param lectureUnitId the id of the lecture unit that needs to be checked
     * @return true if the user has at least the role in the lecture unit, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastRoleInLectureUnit(Role role, long lectureUnitId) {
        return switch (role) {
            case SUPER_ADMIN -> isSuperAdmin() && isCurrentUserAdminAccessEnabled();
            case ADMIN -> isCurrentUserAdminAccessEnabled();
            case INSTRUCTOR -> isAtLeastInstructorInLectureUnit(lectureUnitId);
            case EDITOR -> isAtLeastEditorInLectureUnit(lectureUnitId);
            case TEACHING_ASSISTANT -> isAtLeastTeachingAssistantInLectureUnit(lectureUnitId);
            case STUDENT -> isAtLeastStudentInLectureUnit(lectureUnitId);
            case ANONYMOUS -> false;
        };
    }

    public void checkIsAtLeastRoleInLectureUnitElseThrow(Role role, long lectureUnitId) {
        if (!isAtLeastRoleInLectureUnit(role, lectureUnitId)) {
            throw new AccessForbiddenException("LectureUnit", lectureUnitId);
        }
    }

    /**
     * Checks if the current user has at least the given role in the given lecture.
     *
     * @param role      the role that should be checked
     * @param lectureId the id of the lecture that needs to be checked
     * @return true if the user has at least the role in the lecture, false otherwise
     */
    @CheckReturnValue
    public boolean isAtLeastRoleInLecture(Role role, long lectureId) {
        return switch (role) {
            case SUPER_ADMIN -> isSuperAdmin() && isCurrentUserAdminAccessEnabled();
            case ADMIN -> isCurrentUserAdminAccessEnabled();
            case INSTRUCTOR -> isAtLeastInstructorInLecture(lectureId);
            case EDITOR -> isAtLeastEditorInLecture(lectureId);
            case TEACHING_ASSISTANT -> isAtLeastTeachingAssistantInLecture(lectureId);
            case STUDENT -> isAtLeastStudentInLecture(lectureId);
            case ANONYMOUS -> false;
        };
    }

    public void checkIsAtLeastRoleInLectureElseThrow(Role role, long lectureId) {
        if (!isAtLeastRoleInLecture(role, lectureId)) {
            throw new AccessForbiddenException("Lecture", lectureId);
        }
    }

    public void checkGivenExerciseIdSameForExerciseRequestBodyIdElseThrow(@NonNull Long exerciseId, @NonNull Long exerciseInRequestBodyId) {
        if (!exerciseId.equals(exerciseInRequestBodyId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "error.exerciseIdMismatch");
        }
    }

    /**
     * Resolve membership and staff visibility together. Administrator access still requires active elevation.
     *
     * @param courseId course being viewed
     * @return the authorized viewer with effective staff access
     */
    @CheckReturnValue
    public CourseViewerDTO getCurrentCourseViewerElseThrow(long courseId) {
        var viewer = userRepository.findCourseViewer(userRepository.getCurrentUserLogin(), courseId, CourseRole.valuesAtLeast(CourseRole.TEACHING_ASSISTANT))
                .orElseThrow(() -> new EntityNotFoundException("User"));
        if (!viewer.instructor() && isCurrentUserAdminAccessEnabled()) {
            return new CourseViewerDTO(viewer.userId(), viewer.member(), true, true);
        }
        if (!viewer.member()) {
            throw new AccessForbiddenException("Course", courseId);
        }
        return viewer;
    }
}
