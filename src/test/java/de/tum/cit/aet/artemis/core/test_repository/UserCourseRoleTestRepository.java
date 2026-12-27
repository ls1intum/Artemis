package de.tum.cit.aet.artemis.core.test_repository;

import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.UserCourseRole;
import de.tum.cit.aet.artemis.core.repository.UserCourseRoleRepository;

@Lazy
@Repository
@Primary
public interface UserCourseRoleTestRepository extends UserCourseRoleRepository {

    String ROLE_BY_LOGIN = """
            CASE
                WHEN user.login LIKE CONCAT(:userPrefix, 'student%') THEN de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
                WHEN user.login LIKE CONCAT(:userPrefix, 'tutor%') THEN de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT
                WHEN user.login LIKE CONCAT(:userPrefix, 'editor%') THEN de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR
                ELSE de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR
            END
            """;

    @Query("SELECT ucr FROM UserCourseRole ucr JOIN FETCH ucr.user WHERE ucr.course.id = :courseId AND ucr.role = :role")
    List<UserCourseRole> findByCourse_IdAndRole(@Param("courseId") Long courseId, @Param("role") CourseRole role);

    @Transactional
    @Modifying
    @Query("DELETE FROM UserCourseRole ucr WHERE ucr.user.id = :userId AND ucr.course.id = :courseId")
    void deleteByUser_IdAndCourse_Id(@Param("userId") Long userId, @Param("courseId") Long courseId);

    @Transactional
    @Modifying
    @Query("DELETE FROM UserCourseRole ucr WHERE ucr.course.id = :courseId")
    void deleteByCourse_Id(@Param("courseId") Long courseId);

    @Transactional
    @Modifying
    @Query("DELETE FROM UserCourseRole ucr")
    void deleteAllInBulk();

    /**
     * Enrols all users whose login starts with the prefix followed by "student", "tutor", "editor" or "instructor" in the course, each with the matching role.
     * Users who already have that role stay as they are.
     *
     * @param courseId   the course
     * @param userPrefix the prefix of the logins
     */
    @Transactional
    @Modifying
    @Query("""
            INSERT INTO UserCourseRole (user, course, role)
            SELECT user, course,
                """ + ROLE_BY_LOGIN + """
            FROM User user, Course course
            WHERE course.id = :courseId
                AND (user.login LIKE CONCAT(:userPrefix, 'student%')
                    OR user.login LIKE CONCAT(:userPrefix, 'tutor%')
                    OR user.login LIKE CONCAT(:userPrefix, 'editor%')
                    OR user.login LIKE CONCAT(:userPrefix, 'instructor%'))
                AND NOT EXISTS (
                    SELECT 1
                    FROM UserCourseRole enrolled
                    WHERE enrolled.user = user
                        AND enrolled.course = course
                        AND enrolled.role = """ + ROLE_BY_LOGIN + """
                )
            """)
    void enrollUsersByLoginPrefix(@Param("courseId") long courseId, @Param("userPrefix") String userPrefix);

}
