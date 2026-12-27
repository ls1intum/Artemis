package de.tum.cit.aet.artemis.core.service.markdown;

import java.util.Set;
import java.util.regex.Pattern;

import org.commonmark.node.BlockQuote;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.ListBlock;
import org.commonmark.node.Text;
import org.commonmark.node.ThematicBreak;
import org.commonmark.parser.Parser;
import org.commonmark.parser.beta.InlineContentParser;
import org.commonmark.parser.beta.InlineContentParserFactory;
import org.commonmark.parser.beta.InlineParserState;
import org.commonmark.parser.beta.ParsedInline;
import org.commonmark.parser.beta.Position;
import org.commonmark.parser.beta.Scanner;

/** Reads HTML in a text as ordinary characters, see {@link MarkdownFormat#NO_HTML}. */
class HtmlAsTextParser implements InlineContentParser {

    static final String FORMULA_START = "<span data-formula=\"";

    private static final String FORMULA_END = "\"></span>";

    /** An address or an e-mail address in angle brackets is a link, not HTML. */
    private static final Pattern ADDRESS = Pattern.compile("[a-zA-Z][a-zA-Z0-9+.-]{1,31}:.*|[^:@\\\\]+@[^@\\\\]+");

    /** Turns off HTML in a parser. */
    static Parser.Builder configure(Parser.Builder builder) {
        return builder.enabledBlockTypes(Set.of(BlockQuote.class, FencedCodeBlock.class, Heading.class, IndentedCodeBlock.class, ListBlock.class, ThematicBreak.class))
                .customInlineContentParserFactory(new InlineContentParserFactory() {

                    @Override
                    public Set<Character> getTriggerCharacters() {
                        return Set.of('<');
                    }

                    @Override
                    public InlineContentParser create() {
                        return new HtmlAsTextParser();
                    }
                });
    }

    @Override
    public ParsedInline tryParse(InlineParserState state) {
        Scanner scanner = state.scanner();
        Position start = scanner.position();
        if (scanner.next(FORMULA_START)) {
            // Formulas are already replaced by elements of the server.
            while (isPartOfMarker(scanner.peek())) {
                scanner.next();
            }
            if (scanner.next(FORMULA_END)) {
                var formula = new HtmlInline();
                formula.setLiteral(scanner.getSource(start, scanner.position()).getContent());
                return ParsedInline.of(formula, scanner.position());
            }
            scanner.setPosition(start);
        }
        scanner.next();
        Position afterBracket = scanner.position();
        while (scanner.hasNext() && scanner.peek() != '>' && scanner.peek() != '<' && !Character.isWhitespace(scanner.peek())) {
            scanner.next();
        }
        if (scanner.peek() == '>' && ADDRESS.matcher(scanner.getSource(afterBracket, scanner.position()).getContent()).matches()) {
            return ParsedInline.none();
        }
        return ParsedInline.of(new Text("<"), afterBracket);
    }

    private static boolean isPartOfMarker(char character) {
        return character == '-' || character >= '0' && character <= '9' || character >= 'a' && character <= 'f';
    }
}
