package de.tum.cit.aet.artemis.course.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyTaxonomy;

/**
 * A prerequisite together with the course it belongs to, as it is read for several courses at once. It is never serialized.
 */
public record CoursePrerequisiteRowDTO(long courseId, long id, String title, @Nullable String description, @Nullable CompetencyTaxonomy taxonomy,
        @Nullable ZonedDateTime softDueDate, int masteryThreshold, boolean optional) {
}
