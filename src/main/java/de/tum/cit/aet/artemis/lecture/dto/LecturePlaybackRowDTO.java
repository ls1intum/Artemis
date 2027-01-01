package de.tum.cit.aet.artemis.lecture.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Only the columns needed for ordering, release and exercise launch checks and for identifying the recording. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LecturePlaybackRowDTO(long lectureId, long unitId, @Nullable ZonedDateTime releaseDate, boolean announced, @Nullable Long exerciseId, @Nullable String videoSource) {

    /** @return whether the content is released, after the query excluded exam and foreign exercises */
    public boolean released() {
        return LectureUnitAccessDTO.isVisibleToStudents(releaseDate, false);
    }
}
