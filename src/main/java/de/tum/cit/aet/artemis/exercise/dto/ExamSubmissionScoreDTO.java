package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;

/**
 * Latest rated submission metadata for the instructor's real exam overview. The grade itself is selected separately by date.
 * The subtype fields allow the same blank text, file and model checks as on a single submission, without loading its entity graph.
 *
 * @param studentId       owner of the participation
 * @param exerciseId      assigned exercise
 * @param participationId identifies submitted quiz answers
 * @param submissionId    identifies the correction rounds
 * @param score           display score of the latest result, or null until it is complete and grade relevant
 * @param type            whether a programming submission was manual
 * @param hasText         non-blank text answer
 * @param hasFile         uploaded file
 * @param model           modeling answer when the explanation alone did not establish that it is non-empty
 * @param hasExplanation  non-blank explanation of the model
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamSubmissionScoreDTO(long studentId, long exerciseId, long participationId, long submissionId, @Nullable Double score, @Nullable SubmissionType type,
        boolean hasText, boolean hasFile, @Nullable String model, boolean hasExplanation) {
}
