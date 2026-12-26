package de.tum.cit.aet.artemis.globalsearch.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Indexable channel fields and the dates that determine when the channel is visible to students. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ChannelSearchMetadataDTO(Long id, Long courseId, String name, @Nullable String topic, @Nullable String description, boolean courseWide, boolean isPublic,
        boolean exerciseChannel, boolean examExercise, @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime examVisibleDate) {
}
