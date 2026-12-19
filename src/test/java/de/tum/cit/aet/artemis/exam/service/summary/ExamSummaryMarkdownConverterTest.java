package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.BlockDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.BlockQuoteDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.CodeBlockDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.CodeLineDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.CodeSpanDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.EmphasisDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.FormulaDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.HeadingDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.ImageDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.InlineDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.LinkDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.ListDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.ParagraphDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.StrongDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.TableDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.TextDTO;

/**
 * The markdown tree is the only way text reaches the renderer, so it has to keep every character of the content and never turn text into something else.
 */
class ExamSummaryMarkdownConverterTest {

    private static List<BlockDTO> convert(String markdown) {
        return ExamSummaryMarkdownConverter.convert(markdown).blocks();
    }

    private static List<InlineDTO> contentOfFirstParagraph(List<BlockDTO> blocks) {
        return ((ParagraphDTO) blocks.getFirst()).content();
    }

    private static String plain(List<InlineDTO> inlines) {
        return inlines.stream().map(inline -> switch (inline) {
            case TextDTO text -> text.text();
            case CodeSpanDTO code -> code.text();
            case EmphasisDTO emphasis -> plain(emphasis.content());
            case StrongDTO strong -> plain(strong.content());
            case LinkDTO link -> plain(link.content());
            case FormulaDTO formula -> "$" + formula.source() + "$";
            default -> "";
        }).collect(Collectors.joining());
    }

    @Test
    void convert_nullAndBlank_areEmpty() {
        assertThat(convert(null)).isEmpty();
        assertThat(convert("  \n ")).isEmpty();
    }

    @Test
    void convert_headingParagraphAndEmphasis_keepsTheStructure() {
        var blocks = convert("## Title\n\nSome *emphasis*, **strong** and `code`.");

        assertThat(blocks).hasSize(2);
        assertThat(blocks.getFirst()).isInstanceOf(HeadingDTO.class);
        assertThat(((HeadingDTO) blocks.getFirst()).level()).isEqualTo(2);
        var inlines = ((ParagraphDTO) blocks.get(1)).content();
        assertThat(inlines).hasAtLeastOneElementOfType(EmphasisDTO.class).hasAtLeastOneElementOfType(StrongDTO.class).hasAtLeastOneElementOfType(CodeSpanDTO.class);
        assertThat(plain(inlines)).isEqualTo("Some emphasis, strong and code.");
    }

    @Test
    void convert_nestedListsAndQuote_keepNestingAndNumbers() {
        var blocks = convert("3. three\n4. four\n   - nested\n\n> quoted");

        var list = (ListDTO) blocks.getFirst();
        assertThat(list.ordered()).isTrue();
        assertThat(list.start()).isEqualTo(3);
        assertThat(list.items()).hasSize(2);
        assertThat(list.items().get(1)).hasAtLeastOneElementOfType(ListDTO.class);
        assertThat(blocks.get(1)).isInstanceOf(BlockQuoteDTO.class);
    }

    @Test
    void convert_table_hasAHeaderRowAndAlignment() {
        var blocks = convert("| a | b |\n|:--|--:|\n| 1 | 2 |");

        var table = (TableDTO) blocks.getFirst();
        assertThat(table.rows()).hasSize(2);
        assertThat(table.rows().getFirst().cells()).allSatisfy(cell -> assertThat(cell.header()).isTrue());
        assertThat(table.rows().getFirst().cells().getFirst().alignment()).isEqualTo("left");
        assertThat(table.rows().get(1).cells().get(1).alignment()).isEqualTo("right");
        assertThat(table.rows().get(1).cells()).allSatisfy(cell -> assertThat(cell.header()).isFalse());
    }

    @Test
    void convert_longTokenInCode_isCutIntoLinesWithoutLosingACharacter() {
        String token = "x".repeat(10_000);

        var code = (CodeBlockDTO) convert("```java\n" + token + "\n```").getFirst();

        assertThat(code.language()).isEqualTo("java");
        assertThat(code.omittedLines()).isZero();
        assertThat(code.lines()).allSatisfy(line -> assertThat(line.text().length()).isLessThanOrEqualTo(ExamSummaryMarkdownConverter.CODE_COLUMNS));
        assertThat(code.lines().stream().map(CodeLineDTO::text).collect(Collectors.joining())).isEqualTo(token);
        assertThat(code.lines().getFirst().continuation()).isFalse();
        assertThat(code.lines().stream().skip(1)).allSatisfy(line -> assertThat(line.continuation()).isTrue());
    }

    @Test
    void convert_surrogatePairsAtTheCut_stayWhole() {
        String emoji = "\uD83D\uDE00";

        var code = (CodeBlockDTO) convert("```\n" + emoji.repeat(ExamSummaryMarkdownConverter.CODE_COLUMNS + 5) + "\n```").getFirst();

        assertThat(code.lines()).allSatisfy(line -> assertThat(line.text().codePoints().count()).isLessThanOrEqualTo(ExamSummaryMarkdownConverter.CODE_COLUMNS));
        assertThat(code.lines().stream().map(CodeLineDTO::text).collect(Collectors.joining())).isEqualTo(emoji.repeat(ExamSummaryMarkdownConverter.CODE_COLUMNS + 5));
    }

    @Test
    void convert_codeOverTheLimit_isCutAndCountsTheOmittedLines() {
        String code = "line\n".repeat(ExamSummaryMarkdownConverter.MAX_CODE_LINES + 250);

        var block = (CodeBlockDTO) convert("```\n" + code + "```").getFirst();

        assertThat(block.lines()).hasSize(ExamSummaryMarkdownConverter.MAX_CODE_LINES);
        assertThat(block.omittedLines()).isEqualTo(250);
    }

    @Test
    void convert_formulas_becomeFormulaNodes() {
        var blocks = convert("Let $a_i + b_i$ hold.\n\n$$\\sum_{i} x_i$$");

        var inline = contentOfFirstParagraph(blocks);
        assertThat(inline).hasAtLeastOneElementOfType(FormulaDTO.class);
        assertThat(inline.stream().filter(FormulaDTO.class::isInstance).map(FormulaDTO.class::cast).findFirst().orElseThrow().source()).isEqualTo("a_i + b_i");
        var display = (FormulaDTO) ((ParagraphDTO) blocks.get(1)).content().getFirst();
        assertThat(display.display()).isTrue();
        assertThat(display.source()).isEqualTo("\\sum_{i} x_i");
    }

    @Test
    void convert_dollarsInCode_stayCode() {
        var blocks = convert("Use `echo $HOME and $PATH` here.\n\n```\nprice = $5 + $6\n```");

        assertThat(plain(contentOfFirstParagraph(blocks))).isEqualTo("Use echo $HOME and $PATH here.");
        var code = (CodeBlockDTO) blocks.get(1);
        assertThat(code.lines().getFirst().text()).isEqualTo("price = $5 + $6");
    }

    @Test
    void convert_rawHtmlAndScripts_areTextNotMarkup() {
        var blocks = convert("<script>alert(1)</script>\n\ntext <b>bold</b> end\n\n<div onclick=\"x()\">block</div>");

        assertThat(blocks.stream().filter(CodeBlockDTO.class::isInstance)).isNotEmpty();
        var code = (CodeBlockDTO) blocks.getFirst();
        assertThat(code.language()).isEqualTo("html");
        assertThat(code.lines().getFirst().text()).isEqualTo("<script>alert(1)</script>");
        assertThat(plain(((ParagraphDTO) blocks.get(1)).content())).isEqualTo("text <b>bold</b> end");
    }

    @Test
    void convert_typstAndEscapePayloads_arePlainText() {
        String payload = "#read(\"/etc/passwd\") #eval(\"1\") $x$ \\ ` * _ [x](y) @ref <label>";

        var text = plain(contentOfFirstParagraph(convert(payload.replace("`", "\\`"))));

        assertThat(text).contains("#read(\"/etc/passwd\")").contains("#eval(\"1\")");
    }

    @Test
    void convert_links_keepOnlyHttpAddresses() {
        var inlines = contentOfFirstParagraph(convert("[a](https://example.org/x) [b](javascript:alert(1)) [c](file:///etc/passwd) [d](relative/path) [e](HTTP://EXAMPLE.ORG)"));

        var destinations = inlines.stream().filter(LinkDTO.class::isInstance).map(LinkDTO.class::cast).map(LinkDTO::destination).toList();
        assertThat(destinations).containsExactly("https://example.org/x", null, null, null, "HTTP://EXAMPLE.ORG");
    }

    @Test
    void convert_image_keepsAnUnresolvedSourceAndAlt() {
        var inlines = contentOfFirstParagraph(convert("![a **big** cat](/api/core/files/markdown/cat.png)"));

        var image = (ImageDTO) inlines.getFirst();
        assertThat(image.source()).isEqualTo("/api/core/files/markdown/cat.png");
        assertThat(image.alt()).isEqualTo("a big cat");
    }

    @Test
    void convert_nulCharacters_cannotForgeAFormulaPlaceholder() {
        var blocks = convert("$x$ and \u0000MATH_0\u0000");

        var formulas = contentOfFirstParagraph(blocks).stream().filter(FormulaDTO.class::isInstance).toList();
        assertThat(formulas).hasSize(1);
        assertThat(plain(contentOfFirstParagraph(blocks))).doesNotContain("\u0000");
    }

    private static int depthOf(List<BlockDTO> blocks) {
        int depth = 0;
        for (BlockDTO block : blocks) {
            int inner = switch (block) {
                case BlockQuoteDTO quote -> 1 + depthOf(quote.content());
                case ListDTO list -> 1 + list.items().stream().mapToInt(ExamSummaryMarkdownConverterTest::depthOf).max().orElse(0);
                default -> 0;
            };
            depth = Math.max(depth, inner);
        }
        return depth;
    }

    @Test
    void convert_extremeNesting_doesNotOverflowTheStackAndKeepsTheText() {
        String quotes = ">".repeat(5_000) + " deep";
        String emphasis = "*a ".repeat(3_000) + "x" + "*".repeat(3_000);
        String lists = "- ".repeat(500) + "innermost";

        var quoted = convert(quotes);
        var listed = convert(lists);

        assertThat(depthOf(quoted)).isLessThanOrEqualTo(ExamSummaryMarkdownConverter.MAX_DEPTH + 2);
        assertThat(depthOf(listed)).isLessThanOrEqualTo(ExamSummaryMarkdownConverter.MAX_DEPTH + 2);
        assertThat(convert(emphasis)).isNotEmpty();
        assertThat(JsonMapper.builder().build().writeValueAsString(new ExamSummaryMarkdownDTO(quoted))).contains("deep");
    }

    @Test
    void convert_tree_serialisesWithATypeOnEveryNode() throws Exception {
        var blocks = convert("# h\n\ntext **b**\\\nbreak\n\n---\n\n`c`");

        String json = JsonMapper.builder().build().writeValueAsString(new ExamSummaryMarkdownDTO(blocks));

        assertThat(json).contains("\"type\":\"heading\"").contains("\"type\":\"paragraph\"").contains("\"type\":\"strong\"").contains("\"type\":\"break\"")
                .contains("\"type\":\"rule\"").contains("\"type\":\"code\"");
    }
}
