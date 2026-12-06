package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.ExamMode;

/**
 * The dates of a programming exercise that decide when its repositories are archived, see the {@code RepositoryArchivePolicy}.
 *
 * @param id            the exercise
 * @param projectKey    the project key, which names the folder of its repositories
 * @param dueDate       when submissions close, for a course exercise
 * @param courseEndDate when the course of the exercise ends, directly or through its exam
 * @param examEndDate   when the exam ends, or {@code null} for a course exercise
 * @param examMode      the mode of the exam, or {@code null} for a course exercise
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ArchiveExerciseDTO(long id, String projectKey, @Nullable ZonedDateTime dueDate, @Nullable ZonedDateTime courseEndDate, @Nullable ZonedDateTime examEndDate,
        @Nullable ExamMode examMode) {
}
