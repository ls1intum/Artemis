package de.tum.cit.aet.artemis.modeling.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.modeling.config.ModelingEnabled;
import de.tum.cit.aet.artemis.modeling.domain.ApollonDiagram;
import de.tum.cit.aet.artemis.modeling.dto.ApollonDiagramDTO;

/**
 * Spring Data JPA repository for the ApollonDiagram entity.
 */
@Conditional(ModelingEnabled.class)
@Lazy
@Repository
public interface ApollonDiagramRepository extends ArtemisJpaRepository<ApollonDiagram, Long> {

    @Query("""
            SELECT new de.tum.cit.aet.artemis.modeling.dto.ApollonDiagramDTO(diagram.id, diagram.title, diagram.jsonRepresentation, diagram.diagramType, diagram.course.id)
            FROM ApollonDiagram diagram
            WHERE diagram.course.id = :courseId
            ORDER BY diagram.id
            """)
    List<ApollonDiagramDTO> findDiagramsByCourseId(@Param("courseId") Long courseId);

    Optional<ApollonDiagram> findByIdAndCourseId(long apollonDiagramId, long courseId);

    /**
     * Find an apollon diagram by id, scoped to a specific course. Use this in course-scoped endpoints to ensure
     * a caller authorized for one course cannot read or overwrite a diagram that belongs to a different
     * course, even if they pass that other course's diagram id under this course's path.
     *
     * @param apollonDiagramId the id of the apollon diagram
     * @param courseId         the id of the course the diagram must belong to
     * @return the apollon diagram
     * @throws de.tum.cit.aet.artemis.core.exception.EntityNotFoundException if no diagram with the given id exists in the course
     */
    default ApollonDiagram findByIdAndCourseIdElseThrow(long apollonDiagramId, long courseId) {
        return getValueElseThrow(findByIdAndCourseId(apollonDiagramId, courseId), apollonDiagramId);
    }

    /**
     * Deletes an apollon diagram, but only if it belongs to the given course.
     *
     * @param apollonDiagramId the id of the apollon diagram
     * @param courseId         the id of the course the diagram must belong to
     * @return the number of deleted rows (0 if the course has no such diagram)
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM ApollonDiagram diagram
            WHERE diagram.id = :apollonDiagramId
                AND diagram.course.id = :courseId
            """)
    int deleteByIdAndCourseId(@Param("apollonDiagramId") long apollonDiagramId, @Param("courseId") long courseId);
}
