package de.tum.cit.aet.artemis.modeling.dto;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.modeling.domain.ApollonDiagram;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;

/**
 * Request DTO for creating and updating ApollonDiagrams.
 * Uses DTOs instead of entity classes to avoid Hibernate detached entity issues.
 * Responses use {@link ApollonDiagramDTO}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ApollonDiagramUpdateDTO(@Nullable Long id, @Nullable String title, @Nullable String jsonRepresentation, @Nullable DiagramType diagramType, @NotNull Long courseId) {

    /**
     * Creates a new ApollonDiagram entity from this DTO.
     * Used for create operations.
     *
     * @param course the course the new diagram belongs to
     * @return a new ApollonDiagram entity
     */
    public ApollonDiagram toEntity(Course course) {
        ApollonDiagram diagram = new ApollonDiagram();
        diagram.setTitle(title);
        diagram.setJsonRepresentation(jsonRepresentation);
        diagram.setDiagramType(diagramType);
        diagram.setCourse(course);
        return diagram;
    }

    /**
     * Applies the DTO values to an existing ApollonDiagram entity.
     * This updates the managed entity with values from the DTO. A diagram stays in its course, so the course is not changed.
     *
     * @param diagram the existing diagram to update
     */
    public void applyTo(ApollonDiagram diagram) {
        diagram.setTitle(title);
        diagram.setJsonRepresentation(jsonRepresentation);
        diagram.setDiagramType(diagramType);
    }
}
