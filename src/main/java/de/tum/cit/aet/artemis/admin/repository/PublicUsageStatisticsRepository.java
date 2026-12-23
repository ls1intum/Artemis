package de.tum.cit.aet.artemis.admin.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.admin.dto.BuildUsageDTO;
import de.tum.cit.aet.artemis.admin.dto.CommunicationUsageDTO;
import de.tum.cit.aet.artemis.admin.dto.LectureUsageDTO;
import de.tum.cit.aet.artemis.admin.dto.StaffUsageDTO;
import de.tum.cit.aet.artemis.admin.dto.StudentSubmissionCountDTO;
import de.tum.cit.aet.artemis.admin.dto.UsageCourseDTO;
import de.tum.cit.aet.artemis.admin.dto.UsageExerciseDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.Course;

/**
 * Aggregating queries for the public usage dashboard. The dashboard uses ids for grouping and filtering and only publishes totals.
 * All queries except {@link #findRealCourses} are restricted to the ids of "real" courses or of their exercises. The exercises of a course are
 * the exercises of the course itself and the exercises of its exams, which only reach the course through their exercise group.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface PublicUsageStatisticsRepository extends ArtemisJpaRepository<Course, Long> {

    /**
     * A real course has at least {@code minStudents} students after excluding deleted and test users. Test courses never qualify.
     * The student role is unique per course and user, so the count used for the threshold also gives the enrollment total.
     *
     * @param start       inclusive start of the reporting window
     * @param end         exclusive end of the reporting window
     * @param minStudents minimum number of students
     * @return courses that qualify within the reporting window
     */
    @Query("""
            SELECT c.id, c.startDate, COUNT(ucr.user.id)
            FROM Course c
                JOIN c.courseRoles ucr ON ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
                AND ucr.user.deleted = FALSE
                AND ucr.user.isTestUser = FALSE
            WHERE c.startDate >= :start
                AND c.startDate < :end
                AND c.testCourse = FALSE
            GROUP BY c.id, c.startDate
            HAVING COUNT(ucr.user.id) >= :minStudents
            """)
    List<UsageCourseDTO> findRealCourses(@Param("start") ZonedDateTime start, @Param("end") ZonedDateTime end, @Param("minStudents") long minStudents);

    /**
     * @param courseIds the real courses
     * @return the ids of the users who are students in at least one of the courses, without deleted users and test users
     */
    @Query("""
            SELECT DISTINCT ucr.user.id
            FROM UserCourseRole ucr
            WHERE ucr.course.id IN :courseIds
                AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
                AND ucr.user.deleted = FALSE
                AND ucr.user.isTestUser = FALSE
            """)
    Set<Long> findStudentIds(@Param("courseIds") Set<Long> courseIds);

    /**
     * @param courseIds the real courses
     * @return the ids and types of all exercises of the courses, including the exercises of their exams
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.admin.dto.UsageExerciseDTO(e.id, TYPE(e))
            FROM Exercise e
                LEFT JOIN e.exerciseGroup eg
                LEFT JOIN eg.exam ex
            WHERE e.course.id IN :courseIds
                OR ex.course.id IN :courseIds
            """)
    List<UsageExerciseDTO> findExercisesOfCourses(@Param("courseIds") Set<Long> courseIds);

    /**
     * The submissions per student in the given exercises, over the whole life of the exercises. Submissions that instructors or the system create on
     * behalf of a student do not count. Users are not joined here on purpose: joining the user table over the submissions made the database examine
     * whole submission histories, so the caller filters the students in memory.
     *
     * @param exerciseIds the exercises of the real courses
     * @return one entry per student with at least one submission, plus one entry without student id for team submissions
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.admin.dto.StudentSubmissionCountDTO(p.student.id, COUNT(s.id))
            FROM Submission s
                JOIN StudentParticipation p ON p.id = s.participation.id
            WHERE p.exercise.id IN :exerciseIds
                AND (s.type IS NULL OR s.type NOT IN (
                    de.tum.cit.aet.artemis.exercise.domain.SubmissionType.INSTRUCTOR,
                    de.tum.cit.aet.artemis.exercise.domain.SubmissionType.TEST))
            GROUP BY p.student.id
            """)
    List<StudentSubmissionCountDTO> countSubmissionsByStudent(@Param("exerciseIds") List<Long> exerciseIds);

    /**
     * The left join retains lectures without units. Each lecture counts once regardless of its number of units.
     *
     * @param courseIds the real courses
     * @return counts of lectures and units excluding tutorial lectures
     */
    @Query("""
            SELECT COUNT(DISTINCT l.id), COUNT(lu.id)
            FROM Lecture l
                LEFT JOIN l.lectureUnits lu
            WHERE l.course.id IN :courseIds
                AND l.isTutorialLecture = FALSE
            """)
    LectureUsageDTO summarizeLectures(@Param("courseIds") Set<Long> courseIds);

    /**
     * Count both groups over the same staff rows. Editors are tutors, and a tutor who also teaches as an instructor contributes to both groups.
     *
     * @param courseIds the real courses
     * @return distinct people in each staff group, excluding deleted and test users
     */
    @Query("""
            SELECT COUNT(DISTINCT ucr.user.id) FILTER (WHERE ucr.role = INSTRUCTOR),
                COUNT(DISTINCT ucr.user.id) FILTER (WHERE ucr.role IN (TEACHING_ASSISTANT, EDITOR))
            FROM UserCourseRole ucr
            WHERE ucr.course.id IN :courseIds
                AND ucr.role IN (INSTRUCTOR, TEACHING_ASSISTANT, EDITOR)
                AND ucr.user.deleted = FALSE
                AND ucr.user.isTestUser = FALSE
            """)
    StaffUsageDTO summarizeStaff(@Param("courseIds") Set<Long> courseIds);

    /**
     * Summarizes the finished build jobs of the courses in one pass over the build jobs. Jobs that are still queued or building, were cancelled or are
     * recorded as missing are not builds that ran. A missing job that is retried is recorded as a new job, so counting it as well would count the build twice.
     * The average duration only uses the successful jobs.
     *
     * @param courseIds the real courses
     * @return the number of finished build jobs and the average duration in seconds of the successful ones, which is null without such jobs
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.admin.dto.BuildUsageDTO(
                COUNT(b.id),
                AVG(CASE WHEN b.buildStatus = de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.SUCCESSFUL
                        AND b.buildStartDate IS NOT NULL
                        AND b.buildCompletionDate IS NOT NULL
                    THEN (b.buildCompletionDate - b.buildStartDate) BY SECOND
                    END)
            )
            FROM BuildJob b
            WHERE b.courseId IN :courseIds
                AND b.buildStatus IN (
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.SUCCESSFUL,
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.FAILED,
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.ERROR,
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.TIMEOUT)
            """)
    BuildUsageDTO summarizeFinishedBuildJobs(@Param("courseIds") Set<Long> courseIds);

    /**
     * Independent counts avoid multiplying posts by their replies and reactions. Only conversation posts, verified replies and reactions to
     * either are visible. Unverified Iris drafts and their reactions are excluded.
     *
     * @param courseIds the real courses
     * @return communication totals including published FAQs
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.admin.dto.CommunicationUsageDTO(
                (SELECT COUNT(p.id) FROM Post p WHERE p.conversation.course.id IN :courseIds),
                (SELECT COUNT(a.id) FROM AnswerPost a WHERE a.post.conversation.course.id IN :courseIds AND a.verified = TRUE),
                (SELECT COUNT(r.id) FROM Reaction r WHERE r.post.conversation.course.id IN :courseIds)
                    + (SELECT COUNT(r.id) FROM Reaction r WHERE r.answerPost.post.conversation.course.id IN :courseIds AND r.answerPost.verified = TRUE),
                (SELECT COUNT(f.id) FROM Faq f WHERE f.course.id IN :courseIds AND f.faqState = de.tum.cit.aet.artemis.communication.domain.FaqState.ACCEPTED)
            )
            """)
    CommunicationUsageDTO summarizeCommunication(@Param("courseIds") Set<Long> courseIds);
}
