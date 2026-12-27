package de.tum.cit.aet.artemis.lecture.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.calendar.dto.LectureCalendarEventDTO;
import de.tum.cit.aet.artemis.core.dto.ContentTitleDTO;
import de.tum.cit.aet.artemis.core.dto.CourseEntityIdDTO;
import de.tum.cit.aet.artemis.core.exception.NoUniqueQueryException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.LectureSearchableEntityDTO;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.dto.LectureForOverviewDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureListEntryDTO;

/**
 * Spring Data repository for the Lecture entity.
 */
@Conditional(LectureEnabled.class)
@Lazy
@Repository
public interface LectureRepository extends ArtemisJpaRepository<Lecture, Long> {

    @Query("""
            SELECT l.course IS NOT NULL
            FROM Lecture l
            WHERE l.id = :lectureId
            """)
    Optional<Boolean> hasCourse(@Param("lectureId") long lectureId);

    /**
     * @param lectureId the lecture to check
     * @return whether the lecture belongs to a course
     * @throws de.tum.cit.aet.artemis.core.exception.EntityNotFoundException if the lecture does not exist
     */
    default boolean hasCourseElseThrow(long lectureId) {
        return getArbitraryValueElseThrow(hasCourse(lectureId), Long.toString(lectureId));
    }

    /**
     * @param entityIds the ids to check
     * @return the subset that exists
     */
    @Query("""
            SELECT lecture.id
            FROM Lecture lecture
            WHERE lecture.id IN :entityIds
            """)
    Set<Long> findExistingLectureIds(@Param("entityIds") Collection<Long> entityIds);

    @Query("""
            SELECT lecture.id
            FROM Lecture lecture
            WHERE lecture.id > :afterId
            ORDER BY lecture.id ASC
            """)
    List<Long> findLectureIdsAfter(@Param("afterId") long afterId, Pageable pageable);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.core.dto.CourseEntityIdDTO(l.course.id, l.id)
            FROM Lecture l
            WHERE l.course.id IN :courseIds
            """)
    List<CourseEntityIdDTO> findLectureIdCourseIdPairsForCourses(@Param("courseIds") Collection<Long> courseIds);

    @Query("""
            SELECT lecture
            FROM Lecture lecture
            WHERE lecture.course.id = :courseId
            """)
    Set<Lecture> findAllByCourseId(@Param("courseId") Long courseId);

    @Query("""
            SELECT lecture.id
            FROM Lecture lecture
            WHERE lecture.course.id = :courseId
            """)
    Set<Long> findLectureIdsByCourseId(@Param("courseId") long courseId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.calendar.dto.LectureCalendarEventDTO(
                lecture.id,
                lecture.title,
                lecture.startDate,
                lecture.endDate
            )
            FROM Lecture lecture
            WHERE lecture.course.id = :courseId AND (lecture.startDate IS NOT NULL OR lecture.endDate IS NOT NULL) AND NOT lecture.isTutorialLecture
            """)
    Set<LectureCalendarEventDTO> getLectureCalendarEventDTOsForCourseId(@Param("courseId") long courseId);

    @Query("""
            SELECT lecture
            FROM Lecture lecture
                LEFT JOIN FETCH lecture.lectureUnits
            WHERE lecture.course.id = :courseId
            """)
    Set<Lecture> findAllByCourseIdWithEagerLectureUnits(@Param("courseId") long courseId);

    /**
     * Start from the one course so PostgreSQL can read its labels once even when a generic plan underestimates the lecture count.
     *
     * @param courseId      the course to list
     * @param tutorialsOnly whether to restrict the result to tutorial lectures
     * @return the lectures with their course labels
     */
    @Query("""
            SELECT l.id, l.title, l.description, l.startDate, l.endDate, l.isTutorialLecture, c.id, c.title, c.shortName, c.semester
            FROM Course c
                JOIN c.lectures l
            WHERE c.id = :courseId
                AND (:tutorialsOnly = FALSE OR l.isTutorialLecture)
            """)
    List<LectureListEntryDTO> findListEntriesByCourseId(@Param("courseId") long courseId, @Param("tutorialsOnly") boolean tutorialsOnly);

    /**
     * Loads the lectures of a course as the course overview sidebar needs them: title, dates and the tutorial flag.
     * <p>
     * Deliberately a projection rather than the entity. Loading whole lectures pulled in far more than the sidebar
     * shows on every course visit.
     *
     * @param courseId the course whose lectures should be loaded
     * @return the lectures of the course, projected for the sidebar
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.lecture.dto.LectureForOverviewDTO(
                lecture.id,
                lecture.title,
                lecture.startDate,
                lecture.endDate,
                lecture.isTutorialLecture
            )
            FROM Lecture lecture
            WHERE lecture.course.id = :courseId
            """)
    Set<LectureForOverviewDTO> findAllForOverviewByCourseId(@Param("courseId") long courseId);

    @Query("""
            SELECT lecture
            FROM Lecture lecture
                LEFT JOIN FETCH lecture.lectureUnits lu
                LEFT JOIN FETCH lu.attachment
            WHERE lecture.course.id = :courseId
            """)
    Set<Lecture> findAllByCourseIdWithAttachmentsAndLectureUnits(@Param("courseId") Long courseId);

    // TODO: this query loads too much data, we should reduce the number of left join fetches
    @Query("""
            SELECT lecture
            FROM Lecture lecture
                LEFT JOIN FETCH lecture.lectureUnits lu
                LEFT JOIN FETCH lu.competencyLinks cl
                LEFT JOIN FETCH cl.competency
                LEFT JOIN FETCH lu.exercise e
                LEFT JOIN FETCH e.competencyLinks ecl
                LEFT JOIN FETCH ecl.competency
            WHERE lecture.id = :lectureId
            """)
    Optional<Lecture> findByIdWithLectureUnitsAndCompetencies(@Param("lectureId") Long lectureId);

    @Query("""
            SELECT lecture
            FROM Lecture lecture
                LEFT JOIN FETCH lecture.lectureUnits
            WHERE lecture.id = :lectureId
            """)
    Optional<Lecture> findByIdWithLectureUnits(@Param("lectureId") Long lectureId);

    @Query("""
            SELECT lecture
            FROM Lecture lecture
                LEFT JOIN FETCH lecture.lectureUnits
            WHERE lecture.title = :title AND lecture.course.id = :courseId
            """)
    Set<Lecture> findAllByTitleAndCourseIdWithLectureUnits(@Param("title") String title, @Param("courseId") long courseId);

    /**
     * Finds a lecture by its title and course id and throws a NoUniqueQueryException if multiple lectures are found.
     *
     * @param title    the title of the lecture
     * @param courseId the id of the course
     * @return the lecture with the given title and course id
     * @throws NoUniqueQueryException if multiple lectures are found with the same title
     */
    default Optional<Lecture> findUniqueByTitleAndCourseIdWithLectureUnitsElseThrow(String title, long courseId) throws NoUniqueQueryException {
        Set<Lecture> allLectures = findAllByTitleAndCourseIdWithLectureUnits(title, courseId);
        if (allLectures.size() > 1) {
            throw new NoUniqueQueryException("Found multiple lectures with title " + title + " in course with id " + courseId);
        }
        return allLectures.stream().findFirst();
    }

    @SuppressWarnings("PMD.MethodNamingConventions")
    Page<LectureListEntryDTO> findByTitleIgnoreCaseContainingOrCourse_TitleIgnoreCaseContaining(String partialTitle, String partialCourseTitle, Pageable pageable);

    @Query("""
            SELECT l.id, l.title, l.description, l.startDate, l.endDate, l.isTutorialLecture, c.id, c.title, c.shortName, c.semester
            FROM Lecture l
                JOIN l.course c
            WHERE EXISTS (
                SELECT 1
                FROM UserCourseRole r
                WHERE r.user.id = :userId AND r.course = c
                    AND r.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR, de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR)
            )
                AND (LOWER(l.title) LIKE CONCAT('%', LOWER(CAST(:searchTerm AS string)), '%')
                    OR LOWER(c.title) LIKE CONCAT('%', LOWER(CAST(:searchTerm AS string)), '%'))
            """)
    Page<LectureListEntryDTO> findForImportByEditorOrInstructor(@Param("searchTerm") String searchTerm, @Param("userId") long userId, Pageable pageable);

    /**
     * Returns the title of the lecture with the given id.
     *
     * @param lectureId the id of the lecture
     * @return the name/title of the lecture or null if the lecture does not exist
     */
    @Query("""
            SELECT lecture.title
            FROM Lecture lecture
            WHERE lecture.id = :lectureId
            """)
    String getLectureTitle(@Param("lectureId") Long lectureId);

    @NonNull
    default Lecture findByIdWithLectureUnitsElseThrow(Long lectureId) {
        return getValueElseThrow(findByIdWithLectureUnits(lectureId), lectureId);
    }

    @NonNull
    default Lecture findByIdWithLectureUnitsAndCompetenciesElseThrow(Long lectureId) {
        return getValueElseThrow(findByIdWithLectureUnitsAndCompetencies(lectureId), lectureId);
    }

    @NonNull
    default Lecture findByIdWithLectureUnitsWithCompetencyLinksElseThrow(Long lectureId) {
        return getValueElseThrow(findByIdWithLectureUnitsWithCompetencyLinks(lectureId), lectureId);
    }

    @Query("""
            SELECT DISTINCT lecture
            FROM Lecture lecture
                LEFT JOIN FETCH lecture.course
                LEFT JOIN FETCH lecture.lectureUnits lu
                LEFT JOIN FETCH lu.exercise
                LEFT JOIN FETCH lu.attachment
                LEFT JOIN FETCH lu.competencyLinks cl
                LEFT JOIN FETCH cl.competency
            WHERE lecture.id = :lectureId
            """)
    Optional<Lecture> findByIdWithLectureUnitsWithCompetencyLinks(@Param("lectureId") Long lectureId);

    long countByCourse_Id(long courseId);

    /**
     * @param ids items to label
     * @return lecture labels for the requested ids
     */
    @Query("""
            SELECT item.id, item.title
            FROM Lecture item
            WHERE item.id IN :ids
            """)
    List<ContentTitleDTO> findLectureTitles(@Param("ids") Collection<Long> ids);

    /**
     * @param lectureId item to index
     * @return current metadata if the item exists
     */
    @Query("""
            SELECT l.id, l.course.id, l.title, l.description, l.startDate, l.endDate
            FROM Lecture l
            WHERE l.id = :lectureId
            """)
    Optional<LectureSearchableEntityDTO> findLectureForIndex(@Param("lectureId") long lectureId);
}
