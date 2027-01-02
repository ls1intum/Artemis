package de.tum.cit.aet.artemis.lecture.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/** Released units in instructor order. Only editors also receive the ids of units whose dates they chose to announce. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LecturePlaybackDTO(@Schema(requiredMode = REQUIRED) long courseId, @JsonInclude @Schema(requiredMode = REQUIRED) List<LecturePlaybackUnitDTO> units,
        @Nullable NextLectureDTO nextLecture, @Nullable List<Long> announcedUnitIds) {

    /** An announced gap after this unit prevents automatic continuation to a later released unit. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record LecturePlaybackUnitDTO(@Schema(requiredMode = REQUIRED) long unitId, @Nullable String mediaRevision, @Nullable LectureUnitProgressDTO progress,
            @Nullable ZonedDateTime nextReleaseDate) {
    }

    /** Only a released destination has identifiers. A future release is announced by date alone. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record NextLectureDTO(@Nullable Long lectureId, @Nullable String title, @Nullable Long unitId, @Nullable ZonedDateTime releaseDate) {
    }
}
