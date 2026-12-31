package de.tum.cit.aet.artemis.lecture.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Where the image of a slide is stored and until when the slide is hidden from students. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SlideFileDTO(long attachmentVideoUnitId, int slideNumber, @Nullable ZonedDateTime hidden, @Nullable String slideImagePath) {
}
