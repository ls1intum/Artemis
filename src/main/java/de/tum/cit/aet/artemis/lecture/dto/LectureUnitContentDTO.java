package de.tum.cit.aet.artemis.lecture.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.OnlineUnit;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;

/**
 * The fields of a lecture unit that the lecture page shows, independent of the user who opens it.
 *
 * @param type              the type in the form of {@link LectureUnit#getType()}
 * @param releaseDate       the release date to show, for an attachment video unit without an own date the one of its attachment
 * @param visibleToStudents whether the unit is released
 * @param source            the link of an online unit or the video of an attachment video unit
 * @param content           the text of a text unit
 * @param attachment        the attachment with the page numbers of all slides, including the hidden ones
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUnitContentDTO(long id, String type, @Nullable String name, @Nullable ZonedDateTime releaseDate, boolean visibleToStudents, @Nullable String description,
        @Nullable String source, @Nullable String content, LectureDetailsDTO.@Nullable AttachmentDTO attachment) {

    /**
     * @param lectureUnit the lecture unit with its attachment or exercise
     * @return the fields that the lecture page shows
     */
    public static LectureUnitContentDTO of(LectureUnit lectureUnit) {
        ZonedDateTime releaseDate = lectureUnit.getReleaseDate();
        String description = null;
        String source = null;
        String content = null;
        LectureDetailsDTO.AttachmentDTO attachment = null;
        switch (lectureUnit) {
            case AttachmentVideoUnit unit -> {
                releaseDate = unit.resolveReleaseDate();
                description = unit.getDescription();
                source = unit.getVideoSource();
                attachment = unit.getAttachment() == null ? null : LectureDetailsDTO.AttachmentDTO.of(unit.getAttachment());
            }
            case OnlineUnit unit -> {
                description = unit.getDescription();
                source = unit.getSource();
            }
            case TextUnit unit -> content = unit.getContent();
            default -> {
            }
        }
        return new LectureUnitContentDTO(lectureUnit.getId(), lectureUnit.getType(), lectureUnit.getName(), releaseDate, lectureUnit.isVisibleToStudents(), description, source,
                content, attachment);
    }
}
