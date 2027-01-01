package de.tum.cit.aet.artemis.communication.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.communication.domain.FaqState;

/** Database row of an FAQ, repeated for each of its categories. The category is missing if the FAQ has none. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FaqCategoryRowDTO(long id, String questionTitle, @Nullable String questionAnswer, FaqState faqState, @Nullable String category) {
}
