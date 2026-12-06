package de.tum.cit.aet.artemis.hyperion.domain;

import java.io.Serializable;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * What the figures on the slide pages of a lecture unit show beyond the pages' text, as the pool's generator model described them from the
 * rendered pages, stored as JSON with the unit's record for a course with visual analysis on. The sentences of a page's description become
 * lines of that page in the material, such as {@code p11.i1}. The descriptions belong to one version of the material: a change of the
 * material clears them, and the next build describes the pages again.
 *
 * @param pages the pages described so far, in page order; a page whose description failed is absent, so the next build describes it again
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record QuizQuestionPoolFigureDescriptions(List<Page> pages) implements Serializable {

    public QuizQuestionPoolFigureDescriptions {
        pages = pages == null ? List.of() : pages;
    }

    /**
     * The description of the figure on one page.
     *
     * @param page      the page number, from 1
     * @param sentences what the figure shows beyond the page's text, one fact per sentence; empty when it shows nothing more
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Page(int page, List<String> sentences) implements Serializable {

        public Page {
            sentences = sentences == null ? List.of() : sentences;
        }
    }
}
