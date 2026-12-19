package de.tum.cit.aet.artemis.exam.service.summary;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.commonmark.Extension;
import org.commonmark.ext.gfm.strikethrough.Strikethrough;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableBody;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TableHead;
import org.commonmark.ext.gfm.tables.TableRow;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.BulletList;
import org.commonmark.node.Code;
import org.commonmark.node.Emphasis;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.ListItem;
import org.commonmark.node.Node;
import org.commonmark.node.OrderedList;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.StrongEmphasis;
import org.commonmark.node.Text;
import org.commonmark.node.ThematicBreak;
import org.commonmark.parser.Parser;
import org.jspecify.annotations.Nullable;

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
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.StrikethroughDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.StrongDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.TableCellDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.TableDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.TableRowDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.TextDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryMarkdownDTO.ThematicBreakDTO;
import de.tum.cit.aet.artemis.exercise.service.MathFormulaExtractor;
import de.tum.cit.aet.artemis.exercise.service.MathFormulaExtractor.Formula;
import de.tum.cit.aet.artemis.exercise.service.MathFormulaExtractor.Segment;

/**
 * Converts a markdown text of the exam summary into the tree the renderer service reads.
 * <p>
 * The conversion never produces markup and never keeps the original text's own structure characters: raw HTML becomes literal text or a code block, a link keeps its address
 * only for http and https, and an image keeps its source as an unresolved reference. It follows the markdown dialect of the client (CommonMark with tables and strikethrough, and
 * {@code $...$} and {@code $$...$$} formulas, extracted with the same {@link MathFormulaExtractor}).
 * <p>
 * The tree is bounded where the input is not: nesting deeper than {@link #MAX_DEPTH} is flattened to text, and a code listing is cut at {@link #MAX_CODE_LINES} display lines with
 * the number of omitted lines. Long lines are cut into display lines of {@link #CODE_COLUMNS} characters, because the renderer cannot break a word without spaces and would
 * clip it.
 * Not a Spring bean; it is a part of the document assembly.
 */
final class ExamSummaryMarkdownConverter {

    /** The width of a code listing in characters. */
    static final int CODE_COLUMNS = 90;

    /** The longest code listing in display lines. */
    static final int MAX_CODE_LINES = 1000;

    /** The deepest nesting of quotes, lists and emphasis that keeps its structure. */
    static final int MAX_DEPTH = 16;

    private static final int TAB_WIDTH = 4;

    private static final Pattern LINE_BREAK = Pattern.compile("\\R");

    private static final Pattern TRAILING_LINE_BREAK = Pattern.compile("\\R$");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** Fenced code and code spans, found the way the client finds them before it looks for formulas, so that a dollar sign in code is no formula. */
    private static final Pattern CODE_PATTERN = Pattern.compile("```[\\s\\S]*?```|`[^`\n]+`");

    /** The extractor delimits its placeholders with NUL, which the parser replaces; the parser gets this noncharacter instead. */
    private static final char PARSER_SAFE_NUL = '\uFDD0';

    /** Delimits the placeholders of the masked code. */
    private static final char CODE_MASK = '\uFDD1';

    private static final List<Extension> EXTENSIONS = List.of(TablesExtension.create(), StrikethroughExtension.create());

    private static final Parser PARSER = Parser.builder().extensions(EXTENSIONS).build();

    private final List<Formula> formulas = new ArrayList<>();

    private final List<String> maskedCode = new ArrayList<>();

    private ExamSummaryMarkdownConverter() {
    }

    /**
     * @param markdown the markdown text, may be null
     * @return the tree of the text, without blocks for a null or blank text
     */
    static ExamSummaryMarkdownDTO convert(@Nullable String markdown) {
        if (markdown == null || markdown.isBlank()) {
            return new ExamSummaryMarkdownDTO(List.of());
        }
        return new ExamSummaryMarkdownDTO(new ExamSummaryMarkdownConverter().convertText(markdown));
    }

    private List<BlockDTO> convertText(String markdown) {
        // NUL and the two noncharacters delimit placeholders, so a text cannot bring its own
        String source = markdown.replace('\u0000', '\uFFFD').replace(PARSER_SAFE_NUL, '\uFFFD').replace(CODE_MASK, '\uFFFD');
        source = maskCode(source);
        source = MathFormulaExtractor.extract(MathFormulaExtractor.applyCompatibility(source), formulas);
        restoreCodeInFormulas();
        source = restoreCode(source).replace('\u0000', PARSER_SAFE_NUL);
        Node document = PARSER.parse(source);
        return blocksOf(document, 0);
    }

    private String maskCode(String markdown) {
        Matcher matcher = CODE_PATTERN.matcher(markdown);
        StringBuilder masked = new StringBuilder(markdown.length());
        while (matcher.find()) {
            matcher.appendReplacement(masked, Matcher.quoteReplacement(CODE_MASK + String.valueOf(maskedCode.size()) + CODE_MASK));
            maskedCode.add(matcher.group());
        }
        matcher.appendTail(masked);
        return masked.toString();
    }

    private String restoreCode(String text) {
        if (maskedCode.isEmpty()) {
            return text;
        }
        StringBuilder restored = new StringBuilder(text.length());
        int copiedUpTo = 0;
        int start = text.indexOf(CODE_MASK);
        while (start >= 0) {
            int end = text.indexOf(CODE_MASK, start + 1);
            if (end < 0) {
                break;
            }
            String number = text.substring(start + 1, end);
            int index = number.length() <= 9 && number.chars().allMatch(Character::isDigit) ? Integer.parseInt(number) : -1;
            if (index < 0 || index >= maskedCode.size()) {
                start = text.indexOf(CODE_MASK, start + 1);
                continue;
            }
            restored.append(text, copiedUpTo, start).append(maskedCode.get(index));
            copiedUpTo = end + 1;
            start = text.indexOf(CODE_MASK, copiedUpTo);
        }
        return restored.append(text, copiedUpTo, text.length()).toString();
    }

    /** A formula can enclose a masked code span; its source is printed as the author wrote it. */
    private void restoreCodeInFormulas() {
        formulas.replaceAll(formula -> new Formula(restoreCode(formula.latex()), formula.displayMode()));
    }

    /** Puts back the NUL that the placeholders of the extractor hold. */
    private static String withNul(String text) {
        return text.replace(PARSER_SAFE_NUL, '\u0000');
    }

    private List<BlockDTO> blocksOf(Node parent, int depth) {
        List<BlockDTO> blocks = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNext()) {
            BlockDTO block = blockOf(node, depth);
            if (block != null) {
                blocks.add(block);
            }
        }
        return blocks;
    }

    @Nullable
    private BlockDTO blockOf(Node node, int depth) {
        if (depth > MAX_DEPTH && (node instanceof BlockQuote || node instanceof BulletList || node instanceof OrderedList)) {
            return flattened(node);
        }
        return switch (node) {
            case Paragraph paragraph -> new ParagraphDTO(inlinesOf(paragraph, depth));
            case Heading heading -> new HeadingDTO(heading.getLevel(), inlinesOf(heading, depth));
            case FencedCodeBlock code -> codeBlock(code.getLiteral(), code.getInfo());
            case IndentedCodeBlock code -> codeBlock(code.getLiteral(), null);
            case HtmlBlock html -> codeBlock(html.getLiteral(), "html");
            case BlockQuote quote -> new BlockQuoteDTO(blocksOf(quote, depth + 1));
            case BulletList list -> listOf(list, false, 1, depth);
            case OrderedList list -> listOf(list, true, list.getMarkerStartNumber() == null ? 1 : list.getMarkerStartNumber(), depth);
            case TableBlock table -> tableOf(table, depth);
            case ThematicBreak ignored -> new ThematicBreakDTO();
            default -> null;
        };
    }

    private ListDTO listOf(Node list, boolean ordered, int start, int depth) {
        List<List<BlockDTO>> items = new ArrayList<>();
        for (Node item = list.getFirstChild(); item != null; item = item.getNext()) {
            if (item instanceof ListItem) {
                items.add(blocksOf(item, depth + 1));
            }
        }
        return new ListDTO(ordered, start, items);
    }

    private TableDTO tableOf(TableBlock table, int depth) {
        List<TableRowDTO> rows = new ArrayList<>();
        for (Node section = table.getFirstChild(); section != null; section = section.getNext()) {
            boolean header = section instanceof TableHead;
            if (!header && !(section instanceof TableBody)) {
                continue;
            }
            for (Node row = section.getFirstChild(); row != null; row = row.getNext()) {
                if (row instanceof TableRow) {
                    List<TableCellDTO> cells = new ArrayList<>();
                    for (Node cell = row.getFirstChild(); cell != null; cell = cell.getNext()) {
                        if (cell instanceof TableCell tableCell) {
                            cells.add(new TableCellDTO(header, alignmentOf(tableCell), inlinesOf(tableCell, depth + 1)));
                        }
                    }
                    rows.add(new TableRowDTO(cells));
                }
            }
        }
        return new TableDTO(rows);
    }

    @Nullable
    private static String alignmentOf(TableCell cell) {
        TableCell.Alignment alignment = cell.getAlignment();
        return alignment == null ? null : alignment.name().toLowerCase(Locale.ROOT);
    }

    /** The text of a subtree that is nested too deeply to keep its structure. */
    private ParagraphDTO flattened(Node node) {
        StringBuilder text = new StringBuilder();
        ArrayDeque<Node> stack = new ArrayDeque<>();
        stack.push(node);
        while (!stack.isEmpty()) {
            Node current = stack.pop();
            switch (current) {
                case Text t -> text.append(t.getLiteral());
                case Code c -> text.append(c.getLiteral());
                case FencedCodeBlock c -> text.append(c.getLiteral());
                case IndentedCodeBlock c -> text.append(c.getLiteral());
                case HtmlBlock h -> text.append(h.getLiteral());
                case HtmlInline h -> text.append(h.getLiteral());
                case SoftLineBreak ignored -> text.append(' ');
                case HardLineBreak ignored -> text.append(' ');
                default -> {
                    // containers contribute their children only
                }
            }
            // the children are pushed in reverse so that they are read in order
            List<Node> children = new ArrayList<>();
            for (Node child = current.getFirstChild(); child != null; child = child.getNext()) {
                children.add(child);
            }
            for (int i = children.size() - 1; i >= 0; i--) {
                stack.push(children.get(i));
            }
        }
        return new ParagraphDTO(textWithFormulas(MathFormulaExtractor.restoreAsSource(withNul(text.toString()), formulas).trim()));
    }

    private List<InlineDTO> inlinesOf(Node parent, int depth) {
        List<InlineDTO> inlines = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNext()) {
            if (depth > MAX_DEPTH && (node instanceof Emphasis || node instanceof StrongEmphasis || node instanceof Strikethrough || node instanceof Link)) {
                inlines.addAll(flattened(node).content());
                continue;
            }
            switch (node) {
                case Text text -> inlines.addAll(textWithFormulas(text.getLiteral()));
                case Code code -> inlines.add(new CodeSpanDTO(MathFormulaExtractor.restoreAsSource(withNul(code.getLiteral()), formulas)));
                case Emphasis emphasis -> inlines.add(new EmphasisDTO(inlinesOf(emphasis, depth + 1)));
                case StrongEmphasis strong -> inlines.add(new StrongDTO(inlinesOf(strong, depth + 1)));
                case Strikethrough strikethrough -> inlines.add(new StrikethroughDTO(inlinesOf(strikethrough, depth + 1)));
                case Link link -> inlines.add(new LinkDTO(printableDestination(link.getDestination()), inlinesOf(link, depth + 1)));
                case Image image -> inlines.add(new ImageDTO(image.getDestination(), altTextOf(image)));
                case HtmlInline html -> inlines.addAll(textWithFormulas(html.getLiteral()));
                case SoftLineBreak ignored -> inlines.add(new TextDTO(" "));
                case HardLineBreak ignored -> inlines.add(new LineBreakDTO());
                default -> {
                    // an unknown inline node has nothing printable
                }
            }
        }
        return inlines;
    }

    private List<InlineDTO> textWithFormulas(String text) {
        if (text.isEmpty()) {
            return List.of();
        }
        List<InlineDTO> inlines = new ArrayList<>();
        for (Segment segment : MathFormulaExtractor.splitAtFormulas(withNul(text), formulas)) {
            switch (segment) {
                case Segment.Text part -> inlines.add(new TextDTO(part.text()));
                case Segment.FormulaAt part -> inlines.add(new FormulaDTO(part.formula().latex(), part.formula().displayMode()));
            }
        }
        return inlines;
    }

    @Nullable
    private static String printableDestination(@Nullable String destination) {
        if (destination == null) {
            return null;
        }
        String lower = destination.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://") ? destination.trim() : null;
    }

    @Nullable
    private String altTextOf(Image image) {
        String alt = flattened(image).content().stream().map(inline -> inline instanceof TextDTO text ? text.text() : "").reduce("", String::concat).trim();
        return alt.isEmpty() ? null : alt;
    }

    private CodeBlockDTO codeBlock(@Nullable String literal, @Nullable String info) {
        String code = MathFormulaExtractor.restoreAsSource(withNul(literal == null ? "" : literal), formulas);
        String language = info == null || info.isBlank() ? null : WHITESPACE.split(info.trim(), 2)[0];
        List<CodeLineDTO> lines = new ArrayList<>();
        int omitted = 0;
        // a trailing line break ends the last line, it does not start an empty one
        String[] sourceLines = LINE_BREAK.split(TRAILING_LINE_BREAK.matcher(code).replaceFirst(""), -1);
        for (int i = 0; i < sourceLines.length; i++) {
            List<CodeLineDTO> displayLines = displayLinesOf(sourceLines[i]);
            int room = MAX_CODE_LINES - lines.size();
            if (displayLines.size() <= room) {
                lines.addAll(displayLines);
                continue;
            }
            lines.addAll(displayLines.subList(0, room));
            omitted += displayLines.size() - room;
            // everything after the first cut line is omitted as well
            for (int rest = i + 1; rest < sourceLines.length; rest++) {
                omitted += displayLinesOf(sourceLines[rest]).size();
            }
            break;
        }
        return new CodeBlockDTO(language, lines, omitted);
    }

    /** Cuts one source line into lines of at most {@link #CODE_COLUMNS} characters; tabs become spaces so that the width holds. */
    private static List<CodeLineDTO> displayLinesOf(String sourceLine) {
        String line = sourceLine.replace("\t", " ".repeat(TAB_WIDTH));
        int[] codePoints = line.codePoints().toArray();
        if (codePoints.length <= CODE_COLUMNS) {
            return List.of(new CodeLineDTO(line, false));
        }
        List<CodeLineDTO> lines = new ArrayList<>();
        for (int from = 0; from < codePoints.length; from += CODE_COLUMNS) {
            int to = Math.min(from + CODE_COLUMNS, codePoints.length);
            lines.add(new CodeLineDTO(new String(codePoints, from, to - from), from > 0));
        }
        return lines;
    }
}
