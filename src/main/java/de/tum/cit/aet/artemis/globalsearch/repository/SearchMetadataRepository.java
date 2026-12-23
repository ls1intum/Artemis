package de.tum.cit.aet.artemis.globalsearch.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import de.tum.cit.aet.artemis.core.dto.ContentTitleDTO;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.globalsearch.config.WeaviateEnabled;
import de.tum.cit.aet.artemis.globalsearch.dto.ChannelSearchMetadataDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.CourseSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.FaqSearchableEntityDTO;

/**
 * Labels for the ingestion browser and the fields needed to rebuild search entries for core modules.
 * Lecture and exam projections live behind the respective optional module APIs.
 */
@Conditional(WeaviateEnabled.class)
@Lazy
@org.springframework.stereotype.Repository
public interface SearchMetadataRepository extends Repository<Course, Long> {

    /**
     * @param ids items to label
     * @return course labels for the requested ids
     */
    @Query("""
            SELECT item.id, item.title
            FROM Course item
            WHERE item.id IN :ids
            """)
    List<ContentTitleDTO> findCourseTitles(@Param("ids") Collection<Long> ids);

    /**
     * @param ids items to label
     * @return exercise labels for the requested ids
     */
    @Query("""
            SELECT item.id, item.title
            FROM Exercise item
            WHERE item.id IN :ids
            """)
    List<ContentTitleDTO> findExerciseTitles(@Param("ids") Collection<Long> ids);

    /**
     * @param ids items to label
     * @return faq labels for the requested ids
     */
    @Query("""
            SELECT item.id, item.questionTitle
            FROM Faq item
            WHERE item.id IN :ids
            """)
    List<ContentTitleDTO> findFaqTitles(@Param("ids") Collection<Long> ids);

    /**
     * @param ids items to label
     * @return channel labels for the requested ids
     */
    @Query("""
            SELECT item.id, item.name
            FROM Channel item
            WHERE item.id IN :ids
            """)
    List<ContentTitleDTO> findChannelTitles(@Param("ids") Collection<Long> ids);

    /**
     * @param courseId course to index
     * @return the current course metadata, if present
     */
    @Query("""
            SELECT c.id, c.title, c.shortName, c.description
            FROM Course c
            WHERE c.id = :courseId
            """)
    Optional<CourseSearchableEntityDTO> findCourseForIndex(@Param("courseId") long courseId);

    /**
     * @param faqId FAQ to index
     * @return the current FAQ metadata, if present
     */
    @Query("""
            SELECT f.id, f.course.id, f.questionTitle, f.questionAnswer, CAST(f.faqState AS String)
            FROM Faq f
            WHERE f.id = :faqId
            """)
    Optional<FaqSearchableEntityDTO> findFaqForIndex(@Param("faqId") long faqId);

    /**
     * @param channelId channel to index
     * @return the current metadata only for channels eligible for indexing
     */
    @Query("""
            SELECT c.id, c.course.id, c.name, c.topic, c.description, c.isCourseWide, c.isPublic,
                exercise.id IS NOT NULL, exercise.exerciseGroup.id IS NOT NULL, exercise.releaseDate, exam.visibleDate
            FROM Channel c
                LEFT JOIN c.exercise exercise
                LEFT JOIN c.exam exam
            WHERE c.id = :channelId
                AND c.isArchived = FALSE
                AND (c.isCourseWide = TRUE OR c.isPublic = TRUE)
            """)
    Optional<ChannelSearchMetadataDTO> findChannelForIndex(@Param("channelId") long channelId);
}
