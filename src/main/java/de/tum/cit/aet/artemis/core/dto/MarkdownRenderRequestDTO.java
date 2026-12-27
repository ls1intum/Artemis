package de.tum.cit.aet.artemis.core.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.service.markdown.MarkdownFormat;

/**
 * The Markdown texts of a page that the server should render.
 *
 * @param texts    the texts
 * @param darkMode whether the page uses the dark theme
 * @param locale   the language of the page, English if missing
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MarkdownRenderRequestDTO(@NotEmpty @Size(max = 100) List<@NotNull @Valid MarkdownTextDTO> texts, boolean darkMode, @Nullable @Size(max = 10) String locale) {

    /**
     * @param markdown the Markdown as the author wrote it
     * @param format   how to read it
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record MarkdownTextDTO(@NotNull @Size(max = 100_000) String markdown, @NotNull MarkdownFormat format) {
    }
}
