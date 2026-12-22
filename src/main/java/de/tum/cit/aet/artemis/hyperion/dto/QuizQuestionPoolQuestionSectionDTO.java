package de.tum.cit.aet.artemis.hyperion.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Where one question of a course's quiz question pool lies in its lecture unit, as the repository reads it.
 *
 * @param testedLines      the IDs of the lines the question tests, such as {@code p4.2}; {@code null} for a question generated before the pool recorded them
 * @param sectionFirstPage the first page (or paragraph) of the section the question was generated on; {@code null} for a question generated before the
 *                             pool recorded sections
 * @param sectionLastPage  the last page (or paragraph) of that section
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolQuestionSectionDTO(@Nullable List<String> testedLines, @Nullable Integer sectionFirstPage, @Nullable Integer sectionLastPage) {
}
