package de.tum.cit.aet.artemis.course.dto;

import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.dto.LockedSubmissionRowDTO;

/** A privacy-minimized assessment lock entry. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LockedCourseSubmissionDTO(long id, @Nullable ZonedDateTime submissionDate, String submissionExerciseType, @Nullable CourseLockedParticipationDTO participation,
        @Nullable CourseLockedResultDTO latestResult) {

    /**
     * Groups the unfinished assessments by the submission they lock and reports the latest assessment of each submission.
     *
     * @param rows the unfinished assessments, ordered by submission and assessment
     * @return one entry per locked submission, in the same order
     */
    public static List<LockedCourseSubmissionDTO> of(List<LockedSubmissionRowDTO> rows) {
        // the assessments of a submission are ordered by id, so the last one is the latest
        return rows.stream().collect(Collectors.toMap(LockedSubmissionRowDTO::submissionId, Function.identity(), (earlier, later) -> later, LinkedHashMap::new)).values().stream()
                .map(LockedCourseSubmissionDTO::of).toList();
    }

    private static LockedCourseSubmissionDTO of(LockedSubmissionRowDTO row) {
        String type = row.exerciseType().getValue();
        var participation = new CourseLockedParticipationDTO(row.participationId(), new CourseLockedExerciseDTO(row.exerciseId(), type, row.exerciseTitle()),
                Math.toIntExact(row.submissionCount()));
        return new LockedCourseSubmissionDTO(row.submissionId(), row.submissionDate(), type, participation, new CourseLockedResultDTO(row.score(), row.completionDate()));
    }

    /** Participation identity and exercise reference used to build assessment links, and the number of submissions shown in the list. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CourseLockedParticipationDTO(long id, @Nullable CourseLockedExerciseDTO exercise, int submissionCount) {
    }

    /** Minimal exercise reference for an assessment lock. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CourseLockedExerciseDTO(long id, String type, String title) {
    }

    /** Minimal result state needed to show and cancel an assessment lock. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CourseLockedResultDTO(@Nullable Double score, @Nullable ZonedDateTime completionDate) {
    }
}
