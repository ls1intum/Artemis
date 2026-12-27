package de.tum.cit.aet.artemis.core.service.markdown;

/** How to read a text that is written in Markdown. */
public enum MarkdownFormat {

    /** The full Markdown dialect of Artemis. */
    STANDARD,

    /** Like {@link #STANDARD}, but a single line break in the text is shown as one, as in messages. */
    LINE_BREAKS,

    /** Like {@link #STANDARD}, but HTML in the text is shown as it was typed. */
    NO_HTML,

    /** Only paragraphs, code in backticks and fenced code blocks. All other characters stay as they were typed, which suits short texts about code. */
    CODE_ONLY
}
