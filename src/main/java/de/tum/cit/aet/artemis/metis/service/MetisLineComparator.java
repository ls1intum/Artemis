package de.tum.cit.aet.artemis.metis.service;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.diff.RawTextComparator;

/**
 * Compares the lines of a student's file with those of the template, so that reformatting does not count as own code but whitespace that changes what the code
 * does counts: whitespace inside string and character literals is compared; outside them, a run of whitespace that keeps two tokens apart counts as one space
 * (between two parts of words, two operator characters, or a word or literal and a literal, so {@code a + ++b} differs from {@code a++ + b} and {@code int x}
 * from {@code intx}) and any other whitespace is ignored; and in a language whose indentation is part of its syntax (Python, Haskell) the indentation of a
 * line is compared as it is written. Blank lines are equal whatever whitespace they hold.
 * <p>
 * Literals are found line by line, from a quote ({@code "}, {@code '} or {@code `}) to the next unescaped quote of the same kind. A literal that spans lines,
 * such as a text block or a docstring, is compared like code after its first line. An apostrophe in a comment starts a literal as well, so a change of
 * whitespace after it in that line counts, which errs on the side of asking about the line.
 */
final class MetisLineComparator extends RawTextComparator {

    /** The file extensions of the languages whose indentation is part of their syntax. */
    private static final Set<String> INDENTATION_SENSITIVE_EXTENSIONS = Set.of("py", "pyw", "pyi", "hs", "lhs");

    /**
     * The characters of operators: two of them with whitespace between are two tokens, without it they can be one, such as {@code ++} or {@code //}. The dollar
     * sign is also a part of words, as it is part of names in Java and an operator in Haskell.
     */
    private static final String OPERATOR_CHARACTERS = "+-*/%=<>!&|^~?:.@#$\\";

    private static final MetisLineComparator FREE_FORM = new MetisLineComparator(false);

    private static final MetisLineComparator INDENTATION_SENSITIVE = new MetisLineComparator(true);

    private final boolean indentationCounts;

    private MetisLineComparator(boolean indentationCounts) {
        this.indentationCounts = indentationCounts;
    }

    /**
     * The comparator for the lines of a file, chosen by the extension of its path: one that compares the indentation for a language whose syntax uses it.
     *
     * @param path the path of the file in the repository
     * @return the comparator for its lines
     */
    static MetisLineComparator forPath(String path) {
        int dot = path.lastIndexOf('.');
        String extension = dot < 0 || dot < path.lastIndexOf('/') ? "" : path.substring(dot + 1).toLowerCase(Locale.ROOT);
        return INDENTATION_SENSITIVE_EXTENSIONS.contains(extension) ? INDENTATION_SENSITIVE : FREE_FORM;
    }

    @Override
    public boolean equals(RawText a, int ai, RawText b, int bi) {
        return Arrays.equals(significantBytes(a.getRawString(ai)), significantBytes(b.getRawString(bi)));
    }

    @Override
    protected int hashRegion(byte[] raw, int ptr, int end) {
        return Arrays.hashCode(significantBytes(raw, ptr, end));
    }

    private byte[] significantBytes(ByteBuffer line) {
        int start = line.arrayOffset() + line.position();
        return significantBytes(line.array(), start, start + line.remaining());
    }

    /**
     * The bytes of a line that the comparison looks at: the line without its terminator, with one space for a run of whitespace outside literals that keeps
     * two tokens apart and without any other whitespace outside literals, and with its indentation in front when the indentation counts. A blank line has
     * none.
     */
    private byte[] significantBytes(byte[] raw, int start, int end) {
        int last = end;
        while (last > start && (raw[last - 1] == '\n' || raw[last - 1] == '\r')) {
            last--;
        }
        // a run of whitespace adds at most one byte, so the line's length is enough
        byte[] kept = new byte[last - start];
        int length = 0;
        int index = start;
        if (indentationCounts) {
            while (index < last && (raw[index] == ' ' || raw[index] == '\t')) {
                kept[length++] = raw[index++];
            }
        }
        int indentation = length;
        byte quote = 0;
        boolean spaced = false;
        for (; index < last; index++) {
            byte character = raw[index];
            if (quote != 0) {
                kept[length++] = character;
                if (character == '\\' && index + 1 < last) {
                    kept[length++] = raw[++index];
                }
                else if (character == quote) {
                    quote = 0;
                }
            }
            else if (isWhitespace(character)) {
                spaced = true;
            }
            else {
                if (spaced && length > indentation && keepsApart(kept[length - 1], character)) {
                    kept[length++] = ' ';
                }
                spaced = false;
                kept[length++] = character;
                if (isQuote(character)) {
                    quote = character;
                }
            }
        }
        return length == indentation ? new byte[0] : Arrays.copyOf(kept, length);
    }

    /**
     * Whether whitespace between two characters outside literals keeps apart two tokens that would be one token, or other tokens, without it. A quote in front
     * of the whitespace closed a literal, since whitespace inside a literal is kept as it is.
     */
    private static boolean keepsApart(byte previous, byte next) {
        return (isWordPartOrQuote(previous) && isWordPartOrQuote(next)) || (isOperatorCharacter(previous) && isOperatorCharacter(next));
    }

    /** A letter, digit, underscore or dollar sign, or a byte of a character beyond ASCII, which can be part of a name in many languages; or a quote. */
    private static boolean isWordPartOrQuote(byte character) {
        return character < 0 || (character >= 'a' && character <= 'z') || (character >= 'A' && character <= 'Z') || (character >= '0' && character <= '9') || character == '_'
                || character == '$' || isQuote(character);
    }

    private static boolean isOperatorCharacter(byte character) {
        return OPERATOR_CHARACTERS.indexOf(character) >= 0;
    }

    private static boolean isQuote(byte character) {
        return character == '"' || character == '\'' || character == '`';
    }

    private static boolean isWhitespace(byte character) {
        return character == ' ' || character == '\t' || character == '\n' || character == '\r' || character == '\f' || character == 0x0B;
    }
}
