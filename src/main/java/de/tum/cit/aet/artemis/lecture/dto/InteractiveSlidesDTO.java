package de.tum.cit.aet.artemis.lecture.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.lecture.domain.InteractiveSlides;

/**
 * The interactive slides of an attachment video unit as the client sees them.
 *
 * @param entryPath    the page that is opened first, relative to the bundle root, or null for the start page of the bundle
 * @param sizeBytes    the total size of the files of the bundle
 * @param fileCount    the number of files in the bundle
 * @param uploadedDate when the bundle was uploaded
 * @param url          the address the slides run at, relative to the server and valid for a few hours. It is only present when the response is meant for showing the slides.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record InteractiveSlidesDTO(@Nullable String entryPath, long sizeBytes, int fileCount, ZonedDateTime uploadedDate, @Nullable String url) {

    /**
     * Maps the entity without an address, for a user who manages the slides.
     *
     * @param slides the interactive slides
     * @return the DTO
     */
    public static InteractiveSlidesDTO of(InteractiveSlides slides) {
        return of(slides, null);
    }

    /**
     * Maps the entity with the address the slides run at.
     *
     * @param slides the interactive slides
     * @param url    the address the slides run at, or null
     * @return the DTO
     */
    public static InteractiveSlidesDTO of(InteractiveSlides slides, @Nullable String url) {
        return new InteractiveSlidesDTO(slides.getEntryPath(), slides.getSizeBytes(), slides.getFileCount(), slides.getUploadedDate(), url);
    }
}
