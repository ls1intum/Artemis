package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.LineBreakDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.LinkDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.ListDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.ParagraphDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.SpotDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.StrongDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.TableDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.TaskDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.TextDTO;
import de.tum.cit.aet.artemis.exercise.dto.TestFeedbackInputDTO;
import de.tum.cit.aet.artemis.exercise.service.ProblemStatementTask;

/**
 * The markdown tree is the only way text reaches the renderer, so it has to keep every character of the content and never turn text into something else.
 */
class ExamSummaryMarkdownConverterTest {

    private static final ExamSummaryMarkdownContext PLAIN = new ExamSummaryMarkdownContext(ExamSummaryPictures.NONE);

    private static List<BlockDTO> convert(String markdown) {
        return ExamSummaryMarkdownConverter.convert(markdown, PLAIN).blocks();
    }

    private static List<BlockDTO> convert(String markdown, ExamSummaryMarkdownContext context) {
        return ExamSummaryMarkdownConverter.convert(markdown, context).blocks();
    }

    private static ExamSummaryPictures picturesOf(String addressOrDiagram, String key) {
        return new ExamSummaryPictures() {

            @Override
            public Map<String, String> images() {
                return Map.of();
            }

            @Override
            public String markdownImage(String address) {
                return address.equals(addressOrDiagram) ? key : null;
            }

            @Override
            public String plantUml(String source, Map<Long, TestFeedbackInputDTO> testResults) {
                return source.equals(addressOrDiagram) ? key : null;
            }
        };
    }

    private static TestFeedbackInputDTO test(long id, boolean passed) {
        return new TestFeedbackInputDTO(id, "test" + id, passed, null, null);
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
        assertThat(block.sha256()).isEqualTo(ExamSummaryTextLimiter.sha256(code));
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
    void convert_image_hasTheKeyOfThePictureAndNeverTheAddress() {
        String own = "/api/core/files/markdown/cat.png";
        var context = new ExamSummaryMarkdownContext(picturesOf(own, "t0"));

        var inlines = contentOfFirstParagraph(convert("![a **big** cat](" + own + ")![other](https://example.org/a.png)![file](file:///etc/passwd)", context));

        assertThat(inlines).containsExactly(new ImageDTO("t0", "a big cat"), new ImageDTO(null, "other"), new ImageDTO(null, "file"));
    }

    @Test
    void convert_tasks_haveTheStatusOfTheVisibleTests() {
        String markdown = "1. [task][Sort `all` values](<testid>1</testid>,<testid>2</testid>)\n2. [task][Search](<testid>1</testid>)\n3. [task][Read](testRead)";
        var context = new ExamSummaryMarkdownContext(ExamSummaryPictures.NONE, Map.of(1L, test(1, true), 2L, test(2, false)), null);

        var tasks = ((ListDTO) convert(markdown, context).getFirst()).items().stream().map(item -> contentOfFirstParagraph(item).getFirst()).toList();

        assertThat(tasks).containsExactly(new TaskDTO("Sort `all` values", ProblemStatementTask.Status.FAIL, 1, 2),
                new TaskDTO("Search", ProblemStatementTask.Status.SUCCESS, 1, 1), new TaskDTO("Read", ProblemStatementTask.Status.NOT_EXECUTED, 0, 0));
        assertThat(contentOfFirstParagraph(convert("[task][Search](<testid>1</testid>)"))).containsExactly(new TaskDTO("Search", ProblemStatementTask.Status.NO_RESULT, 0, 1));
    }

    @Test
    void convert_aTaskInCode_staysCode() {
        var blocks = convert("Write `[task][Name](test)` like this:\n\n```\n[task][Name](test)\n```");

        assertThat(plain(contentOfFirstParagraph(blocks))).isEqualTo("Write [task][Name](test) like this:");
        assertThat(((CodeBlockDTO) blocks.get(1)).lines().getFirst().text()).isEqualTo("[task][Name](test)");
    }

    @Test
    void convert_linesOfAShortAnswerQuestion_stayLines() {
        var shortAnswer = new ExamSummaryMarkdownContext(ExamSummaryPictures.NONE, null, new HashMap<>());

        assertThat(contentOfFirstParagraph(convert("first\nsecond", shortAnswer))).containsExactly(new TextDTO("first"), new LineBreakDTO(), new TextDTO("second"));
        assertThat(contentOfFirstParagraph(convert("first\nsecond"))).doesNotContain(new LineBreakDTO());
    }

    @Test
    void convert_spots_haveTheTextOfTheStudentOnlyInAShortAnswerQuestion() {
        var spots = new HashMap<Integer, String>();
        spots.put(1, "module");
        spots.put(2, null);
        String markdown = "A [-spot 1] and [-spot 2].";

        var inlines = contentOfFirstParagraph(convert(markdown, new ExamSummaryMarkdownContext(ExamSummaryPictures.NONE, null, spots)));

        assertThat(inlines).contains(new SpotDTO(1, "module"), new SpotDTO(2, null));
        assertThat(plain(contentOfFirstParagraph(convert(markdown)))).isEqualTo(markdown);
    }

    @Test
    void convert_aPlantUmlDiagram_isAPictureOrItsSource() {
        String diagram = "@startuml\nclass A\n\nA : <color:testsColor(<testid>1</testid>)>+m()</color>\n@enduml";
        String markdown = "before\n" + diagram + "\nafter `code`";

        var drawn = convert(markdown, new ExamSummaryMarkdownContext(picturesOf(diagram, "t0")));
        var source = convert(markdown);

        assertThat(drawn).hasSize(3);
        assertThat(contentOfFirstParagraph(drawn.subList(1, 2))).containsExactly(new ImageDTO("t0", diagram.replace("<testid>1</testid>", "1")));
        var code = (CodeBlockDTO) source.get(1);
        assertThat(code.language()).isEqualTo("plantuml");
        assertThat(code.lines()).extracting(CodeLineDTO::text).startsWith("@startuml", "class A", "").endsWith("@enduml");
        assertThat(plain(contentOfFirstParagraph(source.subList(2, 3)))).isEqualTo("after code");
    }

    @Test
    void convert_testReferencesInText_areReadable() {
        assertThat(plain(contentOfFirstParagraph(convert("see <testid>12</testid>")))).isEqualTo("see 12");
    }

    @Test
    void convert_aTextOverTheLimit_saysWhatIsMissing() {
        String text = "word ".repeat(ExamSummaryTextLimiter.MAX_MARKDOWN_LENGTH / 5) + "rest";

        var tree = ExamSummaryMarkdownConverter.convert(text, PLAIN);

        assertThat(tree.truncation().omitted()).isEqualTo("rest".length());
        assertThat(tree.truncation().sha256()).isEqualTo(ExamSummaryTextLimiter.sha256(text));
    }

    @Test
    void convert_placeholderCharacters_cannotForgeAnInsertion() {
        var inlines = contentOfFirstParagraph(convert("[task][Name](test) and \uFDD20\uFDD2"));

        assertThat(inlines).filteredOn(TaskDTO.class::isInstance).hasSize(1);
        assertThat(plain(inlines)).doesNotContain("\uFDD2");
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
        assertThat(JsonMapper.builder().build().writeValueAsString(new ExamSummaryMarkdownDTO(quoted, null))).contains("deep");
    }

    @Test
    void convert_tree_serialisesWithATypeOnEveryNode() throws Exception {
        var blocks = convert("# h\n\ntext **b**\\\nbreak\n\n---\n\n`c`");

        String json = JsonMapper.builder().build().writeValueAsString(new ExamSummaryMarkdownDTO(blocks, null));

        assertThat(json).contains("\"type\":\"heading\"").contains("\"type\":\"paragraph\"").contains("\"type\":\"strong\"").contains("\"type\":\"break\"")
                .contains("\"type\":\"rule\"").contains("\"type\":\"code\"");
    }

    @Test
    void convert_multilineAligned_preservesSource() {
        String body = "\\begin{aligned}\na &= b+c \\\\\nd &= e\n\\end{aligned}";
        assertThat(contentOfFirstParagraph(convert("$$\n" + body + "\n$$"))).containsExactly(new FormulaDTO(body, true, null));
    }
}
