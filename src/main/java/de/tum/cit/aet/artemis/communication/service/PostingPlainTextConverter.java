package de.tum.cit.aet.artemis.communication.service;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.commonmark.Extension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.Code;
import org.commonmark.node.CustomNode;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.ListItem;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.Text;
import org.commonmark.parser.Parser;
import org.jsoup.Jsoup;

/**
 * Turns the markdown content of a posting into one line of plain text, e.g. for the title of a list item that must not show markup or act as a link. The formatting
 * is dropped and its text is kept, a mention is reduced to its name ("@name" for a user, "#name" for a channel) and a reference to another resource to its label.
 * <p>
 * The content is user controlled, so there are no backtracking regular expressions. A reference does not span lines, and the scan for its closing tag is limited to its line,
 * so the time is at most quadratic in the length of a line, which is harmless for the excerpt of a posting.
 */
public final class PostingPlainTextConverter {

    /** The types of the references that the client writes into the content of a posting, e.g. "[user]Name(login)[/user]". */
    private static final String REFERENCE_TYPES = "user|channel|programming|modeling|quiz|text|file-upload|lecture|lecture-unit|attachment|slide|faq";

    /**
     * A complete reference: the type, the label up to its first opening parenthesis, and the payload up to the closing tag of the same type. A reference does not span
     * lines, so every scan stays within one line.
     */
    private static final Pattern COMPLETE_REFERENCE_PATTERN = Pattern.compile("\\[(" + REFERENCE_TYPES + ")\\]([^(\\r\\n]*+)\\([^\\r\\n]*?\\)\\[/\\1\\]");

    /** A reference that the end of the content cuts off, e.g. when only the first characters of a long posting are available. Only its label is kept. */
    private static final Pattern CUT_OFF_REFERENCE_PATTERN = Pattern.compile("\\[(" + REFERENCE_TYPES + ")\\]([^(\\r\\n]*+)(?:\\([^\\r\\n]*+)?\\z");

    /** The markdown that the client displays as formatting beyond CommonMark: struck-through text and tables. */
    private static final List<Extension> MARKDOWN_EXTENSIONS = List.of(StrikethroughExtension.create(), TablesExtension.create());

    /** Parses the markdown of postings. The parser is immutable and thread safe. */
    private static final Parser MARKDOWN_PARSER = Parser.builder().extensions(MARKDOWN_EXTENSIONS).build();

    private static final Pattern WHITESPACE_PATTERN = Pattern.compile("[\\s\\p{Z}]+");

    /**
     * Marks the position of a reference while the markdown is parsed, so that the parser neither interprets the label nor the payload. The characters are private use characters.
     */
    private static final char PLACEHOLDER_START = '\uE000';

    private static final char PLACEHOLDER_END = '\uE001';

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile(PLACEHOLDER_START + "(\\d{1,9})" + PLACEHOLDER_END);

    /** An HTML tag that ends the line, so the text before and after it is not displayed as one word. */
    private static final Pattern LINE_BREAK_TAG_PATTERN = Pattern.compile("<br(?:\\s[^>]*+)?/?>", Pattern.CASE_INSENSITIVE);

    /**
     * A reference of the content.
     *
     * @param displayed the text that the client displays for the reference
     * @param source    the text of the reference in the content, which stays literal where the client shows the content as code
     */
    private record Reference(String displayed, String source) {
    }

    private PostingPlainTextConverter() {
        // utility class
    }

    /**
     * Converts the markdown content of a posting into plain text on one line.
     *
     * @param markdown the content of the posting, may be null
     * @return the displayed text without markup, with all whitespace collapsed to single spaces, or an empty string if there is no content
     */
    public static String toPlainText(String markdown) {
        return toPlainText(markdown, false);
    }

    /**
     * Converts the markdown content of a posting into plain text on one line.
     *
     * @param markdown the content of the posting, may be null
     * @param cutOff   whether the content is only the beginning of the posting, so that a reference at its end can be incomplete. Only then an unfinished reference at the end
     *                     is reduced to its label, otherwise it is ordinary text such as "[text] button"
     * @return the displayed text without markup, with all whitespace collapsed to single spaces, or an empty string if there is no content
     */
    public static String toPlainText(String markdown, boolean cutOff) {
        if (markdown == null || markdown.isBlank()) {
            return "";
        }
        var references = new ArrayList<Reference>();
        // the placeholder characters of the content itself must not be taken for a reference
        String content = markdown.replace(PLACEHOLDER_START, ' ').replace(PLACEHOLDER_END, ' ');
        content = replaceReferences(COMPLETE_REFERENCE_PATTERN, content, references);
        if (cutOff) {
            content = replaceReferences(CUT_OFF_REFERENCE_PATTERN, content, references);
        }
        var collector = new PlainTextCollector(references);
        MARKDOWN_PARSER.parse(content).accept(collector);
        String displayed = PLACEHOLDER_PATTERN.matcher(collector.text).replaceAll(match -> Matcher.quoteReplacement(referenceText(references, match, Reference::displayed)));
        return WHITESPACE_PATTERN.matcher(displayed).replaceAll(" ").strip();
    }

    /**
     * Replaces the references of the content by placeholders. A reference whose opening bracket is escaped with a backslash is no reference for the client either and stays
     * as it is.
     */
    private static String replaceReferences(Pattern pattern, String content, List<Reference> references) {
        return pattern.matcher(content).replaceAll(match -> {
            int backslashes = 0;
            while (match.start() - backslashes > 0 && content.charAt(match.start() - backslashes - 1) == '\\') {
                backslashes++;
            }
            if (backslashes % 2 == 1) {
                return Matcher.quoteReplacement(match.group());
            }
            references.add(new Reference(displayedReference(match.group(1), match.group(2)), match.group()));
            return PLACEHOLDER_START + Integer.toString(references.size() - 1) + PLACEHOLDER_END;
        });
    }

    /**
     * The text of the reference that a placeholder stands for. The parser decodes character references such as "&#57344;" into the placeholder characters of the content, so
     * the index can be one that no reference has: such a token is user text and stays as it is.
     */
    private static String referenceText(List<Reference> references, MatchResult placeholder, Function<Reference, String> text) {
        int index = Integer.parseInt(placeholder.group(1));
        return index < references.size() ? text.apply(references.get(index)) : placeholder.group();
    }

    /** The text that the client displays for a reference: the user and the channel with the character that the client puts in front of the name, all others as their label. */
    private static String displayedReference(String type, String label) {
        return switch (type) {
            case "user" -> "@" + label;
            case "channel" -> "#" + label;
            default -> label;
        };
    }

    /** Collects the text that is displayed as normal text, and separates blocks and line breaks by a space. */
    private static final class PlainTextCollector extends AbstractVisitor {

        private final StringBuilder text = new StringBuilder();

        private final List<Reference> references;

        private PlainTextCollector(List<Reference> references) {
            this.references = references;
        }

        /** The text of code is shown as it is written, so a reference in it is not resolved. */
        private String sourceOf(String literal) {
            return PLACEHOLDER_PATTERN.matcher(literal).replaceAll(match -> Matcher.quoteReplacement(referenceText(references, match, Reference::source)));
        }

        @Override
        public void visit(Text textNode) {
            text.append(textNode.getLiteral());
        }

        @Override
        public void visit(Code code) {
            text.append(sourceOf(code.getLiteral()));
        }

        @Override
        public void visit(SoftLineBreak softLineBreak) {
            text.append(' ');
        }

        @Override
        public void visit(HardLineBreak hardLineBreak) {
            text.append(' ');
        }

        @Override
        public void visit(HtmlInline htmlInline) {
            // a tag such as "<ins>" has no text, the text that it surrounds is a separate node
            if (LINE_BREAK_TAG_PATTERN.matcher(htmlInline.getLiteral()).matches()) {
                text.append(' ');
            }
        }

        @Override
        public void visit(HtmlBlock htmlBlock) {
            text.append(Jsoup.parse(htmlBlock.getLiteral()).text()).append(' ');
        }

        @Override
        public void visit(FencedCodeBlock codeBlock) {
            text.append(sourceOf(codeBlock.getLiteral())).append(' ');
        }

        @Override
        public void visit(IndentedCodeBlock codeBlock) {
            text.append(sourceOf(codeBlock.getLiteral())).append(' ');
        }

        @Override
        public void visit(Paragraph paragraph) {
            visitChildren(paragraph);
            text.append(' ');
        }

        @Override
        public void visit(Heading heading) {
            visitChildren(heading);
            text.append(' ');
        }

        @Override
        public void visit(BlockQuote blockQuote) {
            visitChildren(blockQuote);
            text.append(' ');
        }

        @Override
        public void visit(CustomNode customNode) {
            visitChildren(customNode);
            if (customNode instanceof TableCell) {
                text.append(' ');
            }
        }

        @Override
        public void visit(ListItem listItem) {
            visitChildren(listItem);
            text.append(' ');
        }
    }
}
