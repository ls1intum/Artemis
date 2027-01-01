package de.tum.cit.aet.artemis.atlas.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.util.ServedFileUrl;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentType;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/**
 * Database projection of a lecture unit that is linked to a competency.
 *
 * @param type         the type in the form of {@link LectureUnit#getType()}
 * @param source       the link of an online unit or the video of an attachment video unit
 * @param examExercise whether the unit shows an exam exercise, which hides it from students
 * @param completed    whether the requesting user has completed the unit
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LinkedLectureUnitDTO(double weight, boolean generatedByAi, long id, long lectureId, long courseId, String type, @Nullable String name,
        @Nullable ZonedDateTime releaseDate, @Nullable String description, @Nullable String source, @Nullable String content, boolean examExercise, boolean completed,
        @Nullable Long attachmentId, @Nullable String attachmentName, @Nullable String attachmentLink, @Nullable ZonedDateTime attachmentReleaseDate,
        @Nullable ZonedDateTime attachmentUploadDate, @Nullable Integer attachmentVersion, @Nullable AttachmentType attachmentType, @Nullable String attachmentStudentVersion) {

    /** Follows {@link LectureUnit#isVisibleToStudents()}. */
    public boolean isVisibleToStudents() {
        return !examExercise && (releaseDate == null || releaseDate.isBefore(ZonedDateTime.now()));
    }

    /** @return the link in the form in which the client receives it */
    public CompetencyLectureUnitLinkResponseDTO toResponse() {
        var attachment = attachmentId == null ? null
                : new AttachmentForCompetencyDTO(attachmentId, attachmentName, ServedFileUrl.attachmentVideoUnitFile(id, attachmentLink), attachmentReleaseDate,
                        attachmentUploadDate, attachmentVersion, attachmentType, ServedFileUrl.studentVersionSlides(id, attachmentStudentVersion));
        boolean isOnlineUnit = "online".equals(type);
        return new CompetencyLectureUnitLinkResponseDTO(weight, generatedByAi, new LectureUnitForCompetencyDTO(id, new LectureReferenceDTO(lectureId), name, releaseDate, completed,
                isVisibleToStudents(), type, description, isOnlineUnit ? source : null, content, attachment, isOnlineUnit ? null : source));
    }
}
