package de.tum.cit.aet.artemis.lecture.dto;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.util.ServedFileUrl;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentType;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/**
 * Database projection of a lecture unit with its lecture and course.
 *
 * @param type         the type in the form of {@link LectureUnit#getType()}
 * @param name         the name of the unit, or the title of its exercise
 * @param releaseDate  the release date of the unit, or of its exercise
 * @param source       the link of an online unit or the video of an attachment video unit
 * @param examExercise whether the unit shows an exam exercise, which hides it from students
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUnitRowDTO(long id, String type, @Nullable String name, @Nullable ZonedDateTime releaseDate, @Nullable String description, @Nullable String source,
        @Nullable String content, @Nullable Long exerciseId, boolean examExercise, long lectureId, boolean isTutorialLecture, long courseId, String courseTitle,
        String courseShortName, CourseInformationSharingConfiguration courseInformationSharingConfiguration, @Nullable Long attachmentId, @Nullable String attachmentName,
        @Nullable String attachmentLink, @Nullable ZonedDateTime attachmentReleaseDate, @Nullable ZonedDateTime attachmentUploadDate, @Nullable Integer attachmentVersion,
        @Nullable AttachmentType attachmentType, @Nullable String attachmentStudentVersion, @Nullable List<Integer> displayPageNumbers) {

    public boolean isVisibleToStudents() {
        return LectureUnitAccessDTO.isVisibleToStudents(releaseDate, examExercise);
    }

    /** @return the fields that the lecture page shows */
    public LectureUnitContentDTO toContent() {
        var attachment = attachmentId == null ? null
                : new LectureDetailsDTO.AttachmentDTO(attachmentId, attachmentName, ServedFileUrl.attachmentVideoUnitFile(id, attachmentLink), attachmentReleaseDate,
                        attachmentUploadDate, attachmentVersion, attachmentType, ServedFileUrl.studentVersionSlides(id, attachmentStudentVersion), displayPageNumbers);
        ZonedDateTime shownReleaseDate = releaseDate == null ? attachmentReleaseDate : releaseDate;
        return new LectureUnitContentDTO(id, type, name, shownReleaseDate, isVisibleToStudents(), description, source, content, attachment);
    }
}
