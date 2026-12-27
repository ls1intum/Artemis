package de.tum.cit.aet.artemis.programming.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Repository history and the visible result badges for its commits. Feedback is loaded when a badge is opened. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CommitHistoryDTO(List<CommitInfoDTO> commits, ProgrammingExerciseStudentParticipationDTO participation) {
}
