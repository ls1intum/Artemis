package de.tum.cit.aet.artemis.atlas.dto;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.CompetencyProgressConfidenceReason;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyTaxonomy;

/**
 * Database projection of a course competency with its course, its linked competencies and the progress of one user.
 *
 * @param progressUserId the user the progress belongs to, or null if there is no progress entry
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseCompetencyOverviewDTO(long id, String title, @Nullable String description, @Nullable CompetencyTaxonomy taxonomy, @Nullable ZonedDateTime softDueDate,
        int masteryThreshold, boolean optional, boolean generatedByAi, String type, @Nullable Long linkedCompetencyId, @Nullable Long linkedCourseId,
        @Nullable String linkedCourseTitle, @Nullable String linkedCourseSemester, @Nullable Long linkedStandardizedCompetencyId, long courseId, String courseTitle,
        @Nullable String courseSemester, @Nullable Long progressUserId, @Nullable Double progress, @Nullable Double confidence,
        @Nullable CompetencyProgressConfidenceReason confidenceReason) {

    /** For queries that do not read any progress. */
    public CourseCompetencyOverviewDTO(long id, String title, @Nullable String description, @Nullable CompetencyTaxonomy taxonomy, @Nullable ZonedDateTime softDueDate,
            int masteryThreshold, boolean optional, boolean generatedByAi, String type, @Nullable Long linkedCompetencyId, @Nullable Long linkedCourseId,
            @Nullable String linkedCourseTitle, @Nullable String linkedCourseSemester, @Nullable Long linkedStandardizedCompetencyId, long courseId, String courseTitle,
            @Nullable String courseSemester) {
        this(id, title, description, taxonomy, softDueDate, masteryThreshold, optional, generatedByAi, type, linkedCompetencyId, linkedCourseId, linkedCourseTitle,
                linkedCourseSemester, linkedStandardizedCompetencyId, courseId, courseTitle, courseSemester, null, null, null, null);
    }

    public CourseCompetencyResponseDTO toResponse() {
        return toResponse(null, List.of(), List.of());
    }

    public CourseCompetencyResponseDTO toResponseWithCourse() {
        return toResponseWithLearningObjects(List.of(), List.of());
    }

    public CourseCompetencyResponseDTO toResponseWithLearningObjects(List<CompetencyExerciseLinkResponseDTO> exerciseLinks,
            List<CompetencyLectureUnitLinkResponseDTO> lectureUnitLinks) {
        return toResponse(new CourseInfoDTO(courseId, courseTitle, courseSemester), exerciseLinks, lectureUnitLinks);
    }

    private CourseCompetencyResponseDTO toResponse(@Nullable CourseInfoDTO course, List<CompetencyExerciseLinkResponseDTO> exerciseLinks,
            List<CompetencyLectureUnitLinkResponseDTO> lectureUnitLinks) {
        var linkedCompetency = linkedCompetencyId == null || linkedCourseId == null ? null
                : new LinkedCourseCompetencyDTO(linkedCompetencyId, linkedCourseId, linkedCourseTitle, linkedCourseSemester);
        List<CompetencyProgressDTO> userProgress = progressUserId == null ? List.of() : List.of(new CompetencyProgressDTO(progress, confidence, confidenceReason));
        return new CourseCompetencyResponseDTO(id, title, description, taxonomy, softDueDate, masteryThreshold, optional, generatedByAi, type, linkedCompetency,
                linkedStandardizedCompetencyId, userProgress, course, exerciseLinks, lectureUnitLinks);
    }
}
