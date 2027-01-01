package de.tum.cit.aet.artemis.lecture.dto;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyTaxonomy;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseOverviewDTO;
import de.tum.cit.aet.artemis.lecture.domain.Attachment;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentType;
import de.tum.cit.aet.artemis.videosource.domain.VideoSourceType;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureDetailsDTO(Long id, String title, String description, ZonedDateTime startDate, ZonedDateTime endDate,
        @JsonProperty("isTutorialLecture") boolean isTutorialLecture, CourseDTO course, List<LectureUnitDetailsDTO> lectureUnits) implements LectureDTO {

    @Schema(name = "LectureDetailsCourseDTO")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CourseDTO(Long id, String title, String shortName, CourseInformationSharingConfiguration courseInformationSharingConfiguration,
            boolean athenaFormativeFeedbackEnabled) {
    }

    @Schema(name = "LectureDetailsAttachmentDTO")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record AttachmentDTO(Long id, String name, String link, ZonedDateTime releaseDate, ZonedDateTime uploadDate, Integer version, AttachmentType attachmentType,
            String studentVersion, @Nullable List<Integer> displayPageNumbers) {

        static AttachmentDTO of(Attachment attachment) {
            return new AttachmentDTO(attachment.getId(), attachment.getName(), attachment.getLink(), attachment.getReleaseDate(), attachment.getUploadDate(),
                    attachment.getVersion(), attachment.getAttachmentType(), attachment.getStudentVersion(), attachment.getDisplayPageNumbers());
        }

        public AttachmentDTO withDisplayPageNumbers(@Nullable List<Integer> numbers) {
            return new AttachmentDTO(id, name, link, releaseDate, uploadDate, version, attachmentType, studentVersion, numbers);
        }
    }

    @Schema(name = "LectureDetailsCompetencyDTO")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CompetencyDTO(Long id, String title, CompetencyTaxonomy taxonomy) {
    }

    @Schema(name = "LectureDetailsCompetencyLinkDTO")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CompetencyLinkDTO(CompetencyDTO competency, double weight, boolean generatedByAi) {
    }

    @Schema(name = "LectureDetailsLectureReferenceDTO")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record LectureReferenceDTO(Long id, @JsonProperty("isTutorialLecture") boolean isTutorialLecture, CourseDTO course) {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "type", visible = true)
    @JsonSubTypes({ @JsonSubTypes.Type(value = AttachmentUnitDTO.class, name = "attachment"), @JsonSubTypes.Type(value = ExerciseUnitDTO.class, name = "exercise"),
            @JsonSubTypes.Type(value = OnlineUnitDTO.class, name = "online"), @JsonSubTypes.Type(value = TextUnitDTO.class, name = "text") })
    public sealed interface LectureUnitDetailsDTO permits AttachmentUnitDTO, ExerciseUnitDTO, OnlineUnitDTO, TextUnitDTO {
    }

    @Schema(name = "LectureDetailsAttachmentUnitDTO")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record AttachmentUnitDTO(Long id, LectureReferenceDTO lecture, String name, ZonedDateTime releaseDate, boolean completed, boolean visibleToStudents,
            List<CompetencyLinkDTO> competencyLinks, AttachmentDTO attachment, String description, String videoSource, @Nullable VideoSourceType videoSourceType,
            @Nullable String youtubeVideoId, @JsonProperty("type") @Schema(allowableValues = "attachment") String type) implements LectureUnitDetailsDTO {

        public AttachmentUnitDTO {
            type = "attachment";
            if (videoSourceType == VideoSourceType.YOUTUBE && (youtubeVideoId == null || youtubeVideoId.isBlank())) {
                throw new IllegalArgumentException("YOUTUBE videoSourceType requires non-blank youtubeVideoId");
            }
            if (videoSourceType != VideoSourceType.YOUTUBE && youtubeVideoId != null) {
                throw new IllegalArgumentException("youtubeVideoId must be null when videoSourceType != YOUTUBE");
            }
        }
    }

    @Schema(name = "LectureDetailsExerciseUnitDTO")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExerciseUnitDTO(Long id, LectureReferenceDTO lecture, String name, ZonedDateTime releaseDate, boolean completed, boolean visibleToStudents,
            List<CompetencyLinkDTO> competencyLinks, ExerciseOverviewDTO exercise, @JsonProperty("type") @Schema(allowableValues = "exercise") String type)
            implements LectureUnitDetailsDTO {

        public ExerciseUnitDTO {
            type = "exercise";
        }
    }

    @Schema(name = "LectureDetailsOnlineUnitDTO")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record OnlineUnitDTO(Long id, LectureReferenceDTO lecture, String name, ZonedDateTime releaseDate, boolean completed, boolean visibleToStudents,
            List<CompetencyLinkDTO> competencyLinks, String description, String source, @JsonProperty("type") @Schema(allowableValues = "online") String type)
            implements LectureUnitDetailsDTO {

        public OnlineUnitDTO {
            type = "online";
        }
    }

    @Schema(name = "LectureDetailsTextUnitDTO")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TextUnitDTO(Long id, LectureReferenceDTO lecture, String name, ZonedDateTime releaseDate, boolean completed, boolean visibleToStudents,
            List<CompetencyLinkDTO> competencyLinks, String content, @JsonProperty("type") @Schema(allowableValues = "text") String type) implements LectureUnitDetailsDTO {

        public TextUnitDTO {
            type = "text";
        }
    }
}
