package de.tum.cit.aet.artemis.exam.dto.supervision;

import java.util.List;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The toilet signs of all rooms of an exam. Every room of the exam is in exactly one group.
 *
 * @param examId   the id of the exam
 * @param revision the number of changes so far; a board with a lower revision than the one shown is outdated
 * @param groups   the groups, ordered by their smallest room id
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamToiletSignBoardDTO(@NotNull Long examId, long revision, @NotNull List<ExamToiletSignGroupDTO> groups) {
}
