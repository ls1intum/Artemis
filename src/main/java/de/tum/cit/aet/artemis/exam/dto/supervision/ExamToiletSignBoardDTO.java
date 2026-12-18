package de.tum.cit.aet.artemis.exam.dto.supervision;

import java.util.List;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The toilet signs of all rooms of an exam. Every room of the exam is in exactly one group.
 *
 * @param examId     the id of the exam
 * @param generation when the board was created, in milliseconds since the epoch; a board of a newer generation replaces the one shown whatever its revision
 * @param revision   the number of changes within the generation; a board of the same generation with a lower revision than the one shown is outdated
 * @param groups     the groups, ordered by their smallest room id; always present, empty for an exam without rooms
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamToiletSignBoardDTO(@NotNull Long examId, long generation, long revision, @JsonInclude(JsonInclude.Include.ALWAYS) @NotNull List<ExamToiletSignGroupDTO> groups) {
}
