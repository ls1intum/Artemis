package de.tum.cit.aet.artemis.exam.dto.summary.pdf;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.TruncationDTO;
import de.tum.cit.aet.artemis.exercise.service.ProblemStatementTask;

/**
 * The tree a markdown text is converted to for the renderer service.
 * <p>
 * It carries structure and text only. The renderer reads it as data and lays it out with its own template, so no markup and no source code of the renderer is ever built from
 * student or instructor text. Every node has a {@code type} that selects the template branch.
 *
 * @param blocks     the blocks of the text, empty for a missing or blank text
 * @param truncation what is left out of the text because it is too long, null if it is complete
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamSummaryMarkdownDTO(List<BlockDTO> blocks, @Nullable TruncationDTO truncation) {

    /** A block of a markdown text. */
    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes({ @JsonSubTypes.Type(value = ParagraphDTO.class, name = "paragraph"), @JsonSubTypes.Type(value = HeadingDTO.class, name = "heading"),
            @JsonSubTypes.Type(value = CodeBlockDTO.class, name = "code"), @JsonSubTypes.Type(value = BlockQuoteDTO.class, name = "quote"),
            @JsonSubTypes.Type(value = ListDTO.class, name = "list"), @JsonSubTypes.Type(value = TableDTO.class, name = "table"),
            @JsonSubTypes.Type(value = ThematicBreakDTO.class, name = "rule") })
    public sealed interface BlockDTO permits ParagraphDTO, HeadingDTO, CodeBlockDTO, BlockQuoteDTO, ListDTO, TableDTO, ThematicBreakDTO {
    }

    /** An inline element of a markdown text. */
    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes({ @JsonSubTypes.Type(value = TextDTO.class, name = "text"), @JsonSubTypes.Type(value = CodeSpanDTO.class, name = "code"),
            @JsonSubTypes.Type(value = EmphasisDTO.class, name = "emphasis"), @JsonSubTypes.Type(value = StrongDTO.class, name = "strong"),
            @JsonSubTypes.Type(value = StrikethroughDTO.class, name = "strikethrough"), @JsonSubTypes.Type(value = LinkDTO.class, name = "link"),
            @JsonSubTypes.Type(value = ImageDTO.class, name = "image"), @JsonSubTypes.Type(value = FormulaDTO.class, name = "formula"),
            @JsonSubTypes.Type(value = TaskDTO.class, name = "task"), @JsonSubTypes.Type(value = SpotDTO.class, name = "spot"),
            @JsonSubTypes.Type(value = LineBreakDTO.class, name = "break") })
    public sealed interface InlineDTO permits TextDTO, CodeSpanDTO, EmphasisDTO, StrongDTO, StrikethroughDTO, LinkDTO, ImageDTO, FormulaDTO, TaskDTO, SpotDTO, LineBreakDTO {
    }

    /** @param content the inline content */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ParagraphDTO(List<InlineDTO> content) implements BlockDTO {
    }

    /**
     * @param level   the level from 1 to 6
     * @param content the inline content
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record HeadingDTO(int level, List<InlineDTO> content) implements BlockDTO {
    }

    /**
     * A code listing, already cut into display lines: a line longer than the width of the listing continues in the next entry, which is marked.
     *
     * @param language     the info string of the fence, if any
     * @param lines        the display lines
     * @param omittedLines how many display lines were left out at the end because the listing is too long, 0 if none
     * @param sha256       the SHA-256 of the full listing in hex if lines were left out, otherwise null
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CodeBlockDTO(@Nullable String language, List<CodeLineDTO> lines, int omittedLines, @Nullable String sha256) implements BlockDTO {
    }

    /**
     * @param text         the text of the display line
     * @param continuation whether the line continues the line before it, because that was too long
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CodeLineDTO(String text, boolean continuation) {
    }

    /** @param content the blocks of the quote */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record BlockQuoteDTO(List<BlockDTO> content) implements BlockDTO {
    }

    /**
     * @param ordered whether the list is numbered
     * @param start   the number of the first item of a numbered list
     * @param items   the items, each a list of blocks
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ListDTO(boolean ordered, int start, List<List<BlockDTO>> items) implements BlockDTO {
    }

    /** @param rows the rows, the header row first */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TableDTO(List<TableRowDTO> rows) implements BlockDTO {
    }

    /** @param cells the cells of the row */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TableRowDTO(List<TableCellDTO> cells) {
    }

    /**
     * @param header    whether the cell belongs to the header row
     * @param alignment {@code left}, {@code center} or {@code right}, null for the default
     * @param content   the inline content
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TableCellDTO(boolean header, @Nullable String alignment, List<InlineDTO> content) {
    }

    /** A thematic break. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ThematicBreakDTO() implements BlockDTO {
    }

    /** @param text the text, without line breaks */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TextDTO(String text) implements InlineDTO {
    }

    /** @param text the code */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CodeSpanDTO(String text) implements InlineDTO {
    }

    /** @param content the emphasised content */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record EmphasisDTO(List<InlineDTO> content) implements InlineDTO {
    }

    /** @param content the strong content */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record StrongDTO(List<InlineDTO> content) implements InlineDTO {
    }

    /** @param content the struck through content */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record StrikethroughDTO(List<InlineDTO> content) implements InlineDTO {
    }

    /**
     * @param destination the address, only for http and https, null for any other scheme or a relative address; the renderer prints it as text and makes no request
     * @param content     the link text
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record LinkDTO(@Nullable String destination, List<InlineDTO> content) implements InlineDTO {
    }

    /**
     * A picture. The renderer never reads an address: it prints the picture under the key of the request, or the alternative text if there is none.
     *
     * @param key the key of the picture in the images of the render request, null if this server does not have it, for example for an image of another server
     * @param alt the alternative text
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ImageDTO(@Nullable String key, @Nullable String alt) implements InlineDTO {
    }

    /**
     * A task of a problem statement with the status that the visible feedback gives it.
     *
     * @param name        the name of the task
     * @param status      the status
     * @param passedTests how many tests of the task passed
     * @param totalTests  how many tests the task refers to
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TaskDTO(String name, ProblemStatementTask.Status status, int passedTests, int totalTests) implements InlineDTO {
    }

    /**
     * A spot of a short answer question with what the student wrote into it.
     *
     * @param number the number of the spot
     * @param text   the submitted text, null if the spot is empty
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record SpotDTO(int number, @Nullable String text) implements InlineDTO {
    }

    /**
     * The source also serves as the alternative text for accessible PDF output.
     *
     * @param key     optional reference to a document-local formula image
     *
     * @param source  the LaTeX source
     * @param display whether the formula stands on a line of its own
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record FormulaDTO(String source, boolean display, @Nullable String key) implements InlineDTO {
    }

    /** A line break inside a paragraph. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record LineBreakDTO() implements InlineDTO {
    }
}
