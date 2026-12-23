package de.tum.cit.aet.artemis.exercise.service;

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.IntFunction;

import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Code;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Node;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;

/** Protects code from Artemis extensions before the final CommonMark pass in both HTML and PDF. */
public final class MarkdownCodeMask {

    private static final Parser PARSER = Parser.builder().extensions(List.of(TablesExtension.create())).includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES).build();

    private MarkdownCodeMask() {
    }

    /**
     * Replace each code span or block with the caller's indexed marker. Keeping the original source, including the
     * delimiters, lets the final parser handle indentation, nested containers, long fences and unclosed blocks.
     *
     * @param markdown the original Markdown
     * @param code     the list to append the original code fragments to
     * @param marker   creates a placeholder for an index in the list
     * @return the text with code masked
     */
    public static String mask(String markdown, List<String> code, IntFunction<String> marker) {
        var pending = new ArrayDeque<Node>();
        pending.push(PARSER.parse(markdown));
        var masked = new StringBuilder(markdown.length());
        int cursor = 0;
        // Walk in source order without recursing on user-controlled nesting.
        while (!pending.isEmpty()) {
            Node node = pending.pop();
            if (node instanceof Code || node instanceof FencedCodeBlock || node instanceof IndentedCodeBlock) {
                var spans = node.getSourceSpans();
                if (!spans.isEmpty()) {
                    int start = spans.getFirst().getInputIndex();
                    int end = spans.getLast().getInputIndex() + spans.getLast().getLength();
                    masked.append(markdown, cursor, start).append(marker.apply(code.size()));
                    code.add(markdown.substring(start, end));
                    cursor = end;
                }
            }
            else {
                for (Node child = node.getLastChild(); child != null; child = child.getPrevious()) {
                    pending.push(child);
                }
            }
        }
        return masked.append(markdown, cursor, markdown.length()).toString();
    }
}
