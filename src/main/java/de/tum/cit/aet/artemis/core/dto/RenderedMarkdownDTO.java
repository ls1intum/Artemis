package de.tum.cit.aet.artemis.core.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.service.markdown.MarkdownRenderingService.RenderedText;

/**
 * A rendered Markdown text.
 *
 * @param html     the sanitized HTML, missing if it is empty
 * @param complete false if the formula service did not answer, so that the HTML shows the source of formulas
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record RenderedMarkdownDTO(String html, boolean complete) {

    public static RenderedMarkdownDTO of(RenderedText text) {
        return new RenderedMarkdownDTO(text.html(), text.complete());
    }
}
