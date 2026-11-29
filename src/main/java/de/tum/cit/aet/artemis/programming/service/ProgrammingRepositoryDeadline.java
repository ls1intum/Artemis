package de.tum.cit.aet.artemis.programming.service;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;

/** The academic deadline for changing repository content, independent of its storage representation. */
public final class ProgrammingRepositoryDeadline {

    private ProgrammingRepositoryDeadline() {
    }

    /**
     * Practice and staff authoring end with the course. An explicit graded deadline can extend beyond it.
     *
     * @param practiceOrStaff   whether this is a practice or staff repository
     * @param individualDueDate the student or team deadline
     * @param exerciseDueDate   the shared exercise deadline
     * @param courseEndDate     the course end
     * @return the applicable date, or null when every relevant date is unknown
     */
    public static @Nullable ZonedDateTime courseDeadline(boolean practiceOrStaff, @Nullable ZonedDateTime individualDueDate, @Nullable ZonedDateTime exerciseDueDate,
            @Nullable ZonedDateTime courseEndDate) {
        if (practiceOrStaff) {
            return courseEndDate;
        }
        if (individualDueDate != null) {
            return individualDueDate;
        }
        return exerciseDueDate != null ? exerciseDueDate : courseEndDate;
    }

    /**
     * Compare the current instant to the inclusive deadline.
     *
     * @param deadline the applicable deadline, if known
     * @param now      the instant being evaluated
     * @return whether the deadline is in the past
     */
    public static boolean hasPassed(@Nullable ZonedDateTime deadline, ZonedDateTime now) {
        return deadline != null && now.isAfter(deadline);
    }

    /**
     * Reject changes to course practice or staff repositories after the course ends.
     *
     * @param exercise the owning programming exercise
     */
    public static void checkCourseOpen(ProgrammingExercise exercise) {
        var course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        checkCourseOpen(course.getEndDate());
    }

    /**
     * Check the persisted course date from the authorization query.
     *
     * @param courseEndDate the course deadline, if known
     */
    public static void checkCourseOpen(@Nullable ZonedDateTime courseEndDate) {
        if (hasPassed(courseEndDate, ZonedDateTime.now())) {
            throw new AccessForbiddenException("The course has ended. Its authoring and practice repositories are read-only.");
        }
    }
}
