package de.tum.cit.aet.artemis.communication.service;

import java.util.List;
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
 * Everything in here runs in linear time: the content is user controlled, so there are no backtracking regular expressions.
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
        if (markdown == null || markdown.isBlank()) {
            return "";
        }
        var collector = new PlainTextCollector();
        MARKDOWN_PARSER.parse(replaceReferences(markdown)).accept(collector);
        return WHITESPACE_PATTERN.matcher(collector.text).replaceAll(" ").strip();
    }

    private static String replaceReferences(String markdown) {
        String withoutComplete = COMPLETE_REFERENCE_PATTERN.matcher(markdown).replaceAll(match -> Matcher.quoteReplacement(displayedReference(match.group(1), match.group(2))));
        return CUT_OFF_REFERENCE_PATTERN.matcher(withoutComplete).replaceAll(match -> Matcher.quoteReplacement(displayedReference(match.group(1), match.group(2))));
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

        @Override
        public void visit(Text textNode) {
            text.append(textNode.getLiteral());
        }

        @Override
        public void visit(Code code) {
            text.append(code.getLiteral());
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
        }

        @Override
        public void visit(HtmlBlock htmlBlock) {
            text.append(Jsoup.parse(htmlBlock.getLiteral()).text()).append(' ');
        }

        @Override
        public void visit(FencedCodeBlock codeBlock) {
            text.append(codeBlock.getLiteral()).append(' ');
        }

        @Override
        public void visit(IndentedCodeBlock codeBlock) {
            text.append(codeBlock.getLiteral()).append(' ');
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
