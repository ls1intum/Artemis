package de.tum.cit.aet.artemis.atlas.test_repository;

import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.atlas.repository.LearningPathRepository;

@Lazy
@Repository
@Primary
public interface LearningPathTestRepository extends LearningPathRepository {

    @Query("""
            SELECT lp.id
            FROM LearningPath lp
            WHERE lp.course.id = :courseId
                AND lp.user.deleted = FALSE
                AND EXISTS (SELECT r FROM UserCourseRole r WHERE r.user = lp.user AND r.course.id = :courseId AND r.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT)
            """)
    Set<Long> findIdsForEnrolledStudents(@Param("courseId") long courseId);
}
