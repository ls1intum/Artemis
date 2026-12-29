package de.tum.cit.aet.artemis.iris.service.pyris.dto.search;

import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PyrisLectureSearchResultDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) CourseDTO course,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LectureDTO lecture, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LectureUnitDTO lectureUnit, String snippet) {

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "LectureSearchCourseDTO")
    public record CourseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name) {
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "LectureSearchLectureDTO")
    public record LectureDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name) {
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "LectureSearchLectureUnitDTO")
    public record LectureUnitDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String link, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int pageNumber,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String sourceType, Map<String, Object> queryParams, @Nullable String displayMeta) {
    }
}
