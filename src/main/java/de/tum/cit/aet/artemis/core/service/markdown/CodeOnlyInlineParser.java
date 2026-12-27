package de.tum.cit.aet.artemis.core.service.markdown;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.commonmark.node.Code;
import org.commonmark.node.Node;
import org.commonmark.node.Text;
import org.commonmark.parser.InlineParser;
import org.commonmark.parser.SourceLines;

/** Reads code in backticks and keeps every other character as it was typed, see {@link MarkdownFormat#CODE_ONLY}. */
class CodeOnlyInlineParser implements InlineParser {

    /** The same number of backticks opens and closes the code. */
    private static final Pattern CODE = Pattern.compile("(?<!`)(`++)(?!`)(.+?)(?<!`)\\1(?!`)", Pattern.DOTALL);

    @Override
    public void parse(SourceLines lines, Node node) {
        String content = lines.getContent().strip();
        Matcher matcher = CODE.matcher(content);
        int end = 0;
        while (matcher.find()) {
            append(node, content.substring(end, matcher.start()));
            String code = matcher.group(2).replace('\n', ' ');
            boolean padded = code.length() > 2 && code.startsWith(" ") && code.endsWith(" ") && !code.isBlank();
            node.appendChild(new Code(padded ? code.substring(1, code.length() - 1) : code));
            end = matcher.end();
        }
        append(node, content.substring(end));
    }

    private static void append(Node node, String text) {
        if (!text.isEmpty()) {
            node.appendChild(new Text(text));
        }
    }
}
