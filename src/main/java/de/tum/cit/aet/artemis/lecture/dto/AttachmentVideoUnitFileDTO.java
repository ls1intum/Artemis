package de.tum.cit.aet.artemis.lecture.dto;

import java.time.ZonedDateTime;
import java.util.Optional;

import org.apache.commons.io.FilenameUtils;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.core.util.ServedFileUrl;

/**
 * The attachment of an attachment video unit with everything that decides who may read its file and where the file is stored.
 *
 * @param link           the stored filename of the attachment file, or an external link
 * @param studentVersion the stored filename of the version without hidden slides
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AttachmentVideoUnitFileDTO(long attachmentVideoUnitId, long lectureId, long courseId, @Nullable ZonedDateTime unitReleaseDate, long attachmentId, String name,
        @Nullable String link, @Nullable String studentVersion, @Nullable ZonedDateTime attachmentReleaseDate) {

    public boolean isUnitVisibleToStudents() {
        return unitReleaseDate == null || unitReleaseDate.isBefore(ZonedDateTime.now());
    }

    public boolean isAttachmentVisibleToStudents() {
        return attachmentReleaseDate == null || attachmentReleaseDate.isBefore(ZonedDateTime.now());
    }

    /** @return the name of the attachment with the extension of its file */
    public Optional<String> downloadFilename() {
        return Optional.of(name + "." + FilenameUtils.getExtension(ServedFileUrl.attachmentVideoUnitFile(attachmentVideoUnitId, link)));
    }

    /** @return the location of the attachment file, or empty when the link names something this application does not store */
    public Optional<FileSystemLocation> fileLocation() {
        return FileSystemLocation.refersToStoredFile(link) ? Optional.of(FileSystemLocation.ofAttachment(attachmentVideoUnitId, lectureId, link)) : Optional.empty();
    }

    /** @return the location of the version without hidden slides, or empty when the attachment has none */
    public Optional<FileSystemLocation> studentVersionLocation() {
        return Optional.ofNullable(ServedFileUrl.studentVersionSlides(attachmentVideoUnitId, studentVersion))
                .map(storedVersion -> new FileSystemLocation.StudentVersionSlides(attachmentVideoUnitId, storedVersion));
    }
}
