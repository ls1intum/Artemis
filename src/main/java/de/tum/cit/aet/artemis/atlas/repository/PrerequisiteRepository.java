package de.tum.cit.aet.artemis.atlas.repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.Prerequisite;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.dto.CoursePrerequisiteDTO;

/**
 * Spring Data JPA repository for the {@link Prerequisite} entity.
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Repository
public interface PrerequisiteRepository extends ArtemisJpaRepository<Prerequisite, Long> {

    /**
     * Load the owning course in the same query when resolving exercise links.
     *
     * @param ids the requested IDs
     * @return matching prerequisites with their courses
     */
    @Query("""
            SELECT c
            FROM Prerequisite c
                JOIN FETCH c.course
            WHERE c.id IN :ids
            """)
    List<Prerequisite> findAllWithCourseByIdIn(Set<Long> ids);

    @Query("""
            SELECT p
            FROM Prerequisite p
                LEFT JOIN FETCH p.exerciseLinks el
                LEFT JOIN FETCH el.exercise
                LEFT JOIN FETCH p.lectureUnitLinks lul
                LEFT JOIN FETCH lul.lectureUnit lu
                LEFT JOIN FETCH lu.lecture l
            WHERE p.course.id = :courseId
            """)
    Set<Prerequisite> findAllForCourseWithExercisesAndLectureUnitsAndLecturesAndAttachments(@Param("courseId") long courseId);

    @Query("""
            SELECT p
            FROM Prerequisite p
                LEFT JOIN FETCH p.lectureUnitLinks lul
                LEFT JOIN FETCH lul.lectureUnit
            WHERE p.id = :competencyId
            """)
    Optional<Prerequisite> findByIdWithLectureUnits(@Param("competencyId") long competencyId);

    @Query("""
            SELECT p.id, p.title, p.description, p.taxonomy, p.softDueDate, p.masteryThreshold, p.optional, 'prerequisite'
            FROM Prerequisite p
            WHERE p.course.id = :courseId
            """)
    Set<CoursePrerequisiteDTO> findSummariesByCourseId(@Param("courseId") long courseId);

    default Prerequisite findByIdWithLectureUnitsElseThrow(long competencyId) {
        return getValueElseThrow(findByIdWithLectureUnits(competencyId), competencyId);
    }

    long countByCourseId(long courseId);

    /**
     * Deletes the rows of a course. The database also deletes their relations, their links to exercises and lecture units, and the progress of the students.
     *
     * @param courseId the id of the course
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM Prerequisite prerequisite
            WHERE prerequisite.course.id = :courseId
            """)
    void deleteAllByCourseId(@Param("courseId") long courseId);
}
