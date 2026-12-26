package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * Reads where the comments and the strings of a Gradle build file are, so that {@link BuildFileSyntax} judges only its code: a library in a comment, a
 * coordinate in the text of a string and an {@code aresVersion} that a string quotes are no declarations of the build. Groovy has five kinds of string that
 * interpolate, each with escapes of its own, and a {@code /} opens a slashy string only where an expression may follow, so the kinds are read with one
 * tokenizer rather than with a pattern each.
 */
final class GradleStringSyntax {

    /**
     * The Groovy keywords after which an expression, and therefore a slashy string, may follow; any other word is an operand, such as a variable,
     * {@code this} or {@code null}.
     */
    private static final Set<String> GROOVY_KEYWORDS_BEFORE_EXPRESSIONS = Set.of("return", "throw", "assert", "case", "in", "yield", "else", "do");

    static final String TRIPLE_DOUBLE_QUOTE = "\"\"\"";

    static final String TRIPLE_SINGLE_QUOTE = "'''";

    /** A string in double quotes, which interpolates and ends at the end of its line. */
    private static final int DOUBLE_QUOTED = 0;

    /** A string in tripled double quotes, which interpolates and may span lines. */
    private static final int TRIPLE_DOUBLE_QUOTED = 1;

    /** A slashy string {@code /.../}, which interpolates and whose only escape is {@code \/}. */
    private static final int SLASHY = 2;

    /** A dollar slashy string {@code $/.../$}, which interpolates and escapes with dollar signs only. */
    private static final int DOLLAR_SLASHY = 3;

    /** The code of an interpolation {@code ${...}} within a string. */
    private static final int INTERPOLATION = 4;

    /** The delimiter that opens a string that interpolates, by its kind. */
    private static final List<String> OPENING_DELIMITERS = List.of("\"", TRIPLE_DOUBLE_QUOTE, "/", "$/");

    /** The delimiter that closes a string that interpolates, by its kind. */
    private static final List<String> CLOSING_DELIMITERS = List.of("\"", TRIPLE_DOUBLE_QUOTE, "/", "/$");

    /**
     * Where the strings of a Gradle build file are. The marks are filled in while the file is read, so this is no record: two files with equal marks are not
     * the same reading of a file, and a record would compare and print the arrays by their identity anyway.
     */
    static final class StringMarks {

        /** For each character whether it is code in an interpolation of a string, e.g. {@code libs} in {@code "$libs.ares1"}. */
        final boolean[] interpolated;

        /** For each character whether a string literal starts there, at its opening delimiter, e.g. at the {@code $} of {@code $/.../$}. */
        final boolean[] starts;

        StringMarks(int length) {
            interpolated = new boolean[length];
            starts = new boolean[length];
        }
    }

    /**
     * @return for each character of a Gradle build file whether it belongs to a {@code //} or {@code /* *}{@code /} comment, to a quoted string or to a
     *         slashy string ({@code /.../} or {@code $/.../$}); a URL such as {@code 'https://example.org'} therefore starts no comment
     */
    static boolean[] commentsAndStrings(String content) {
        return nonCode(content, true, null);
    }

    /**
     * @return for each character of a Gradle build file whether it belongs to a {@code //} or {@code /* *}{@code /} comment; strings are code here, but
     *         not the comments in their interpolations, e.g. in {@code "${ /* note *}{@code / ares1 }"}
     */
    static boolean[] comments(String content) {
        return nonCode(content, false, null);
    }

    /**
     * @param strings whether the strings are marked as well as the comments
     * @param marks   if not null, filled in for the strings of the build file, see {@link StringMarks}
     * @return for each character of a Gradle build file whether it belongs to a comment or, with {@code strings}, to a string
     */
    static boolean[] nonCode(String content, boolean strings, StringMarks marks) {
        boolean[] comment = new boolean[content.length()];
        int index = 0;
        CodeTokens code = new CodeTokens();
        // Once a slashy string of a kind is not closed, later ones of that kind are read as code, see endOfInterpolatingString.
        boolean[] unclosedSlashy = new boolean[2];
        while (index < content.length()) {
            int end = endOfComment(content, index);
            boolean marked = end >= 0;
            if (end < 0) {
                // Where strings are code, the comments in their interpolations are marked as they are read.
                end = endOfStringLiteral(content, index, code.previous, unclosedSlashy, marks, strings ? null : comment);
                marked = strings;
                if (end >= 0) {
                    code.previous = "\"";
                    mark(marks, index);
                }
            }
            if (end < 0) {
                end = endOfCodeToken(content, index);
                code.read(content, index, end);
            }
            else if (marked) {
                Arrays.fill(comment, index, end, true);
            }
            index = end;
        }
        return comment;
    }

    /** The tokens of code read so far, as far as they decide whether a {@code /} opens a slashy string. */
    private static final class CodeTokens {

        /** The last token of code, without whitespace and comments: a word, ++, -- or a single character; a string counts as an operand. */
        private String previous = ";";

        /** The parentheses and brackets of code that are open, within which a line break does not end the statement. */
        private int hiddenNewlines;

        /** Reads the token of code between the offsets. */
        private void read(String content, int index, int end) {
            char first = content.charAt(index);
            if (first == '(' || first == '[') {
                hiddenNewlines++;
            }
            else if ((first == ')' || first == ']') && hiddenNewlines > 0) {
                hiddenNewlines--;
            }
            // A line break outside parentheses and brackets ends the statement, so a / at the start of the next line opens a slashy string, as after a
            // semicolon; within them, the expression goes on, so a / there may still divide.
            previous = (first == '\n' || first == '\r') && hiddenNewlines == 0 ? ";" : tokenAfter(previous, content.substring(index, end));
        }
    }

    /**
     * @return the offset after a {@code //} or {@code /* *}{@code /} comment that starts at {@code index}, or -1 if none starts there
     */
    private static int endOfComment(String content, int index) {
        if (content.startsWith("//", index)) {
            return endOfLine(content, index);
        }
        if (content.startsWith("/*", index)) {
            int close = content.indexOf("*/", index + 2);
            return close < 0 ? content.length() : close + 2;
        }
        return -1;
    }

    /**
     * @param previous       the last token of code before {@code index}, which decides whether a {@code /} opens a slashy string
     * @param unclosedSlashy whether a slashy string ({@code /.../}) or a dollar slashy string ({@code $/.../$}) before {@code index} was not closed; set here
     * @param marks          if not null, filled in for this string and the ones in its interpolations, see {@link StringMarks}
     * @param comments       if not null, marked for each character of a comment in an interpolation of the string
     * @return the offset after a quoted or slashy string that starts at {@code index}, or -1 if none starts there
     */
    private static int endOfStringLiteral(String content, int index, String previous, boolean[] unclosedSlashy, StringMarks marks, boolean[] comments) {
        if (content.charAt(index) == '\'') {
            String delimiter = content.startsWith("'''", index) ? "'''" : "'";
            return endOfString(content, index + delimiter.length(), delimiter);
        }
        int kind = interpolatingStringAt(content, index, previous);
        if (kind == DOUBLE_QUOTED || kind == TRIPLE_DOUBLE_QUOTED) {
            return endOfInterpolatingString(content, index, kind, marks, comments);
        }
        if (kind >= 0) {
            int slashy = kind - SLASHY;
            int end = unclosedSlashy[slashy] ? -1 : endOfInterpolatingString(content, index, kind, marks, comments);
            unclosedSlashy[slashy] = end < 0;
            return end;
        }
        return -1;
    }

    /**
     * @param previous the last token of code before {@code index}, which decides whether a {@code /} opens a slashy string
     * @return the kind of the string that interpolates and starts at {@code index}, e.g. {@link #DOUBLE_QUOTED}, or -1 if none starts there
     */
    private static int interpolatingStringAt(String content, int index, String previous) {
        if (content.startsWith(TRIPLE_DOUBLE_QUOTE, index)) {
            return TRIPLE_DOUBLE_QUOTED;
        }
        if (content.charAt(index) == '"') {
            return DOUBLE_QUOTED;
        }
        // A $/ opens a dollar slashy string wherever it stands, because no operator ends in a dollar sign, and a dollar sign after a name belongs to it.
        if (content.startsWith("$/", index)) {
            return DOLLAR_SLASHY;
        }
        return content.charAt(index) == '/' && slashyStringMayStartAfter(previous) ? SLASHY : -1;
    }

    /**
     * @return the offset after the word that starts at {@code index}, or after its single character if no word starts there
     */
    private static int endOfCodeToken(String content, int index) {
        int end = index + 1;
        if (Character.isJavaIdentifierStart(content.charAt(index))) {
            while (end < content.length() && Character.isJavaIdentifierPart(content.charAt(end))) {
                end++;
            }
        }
        return end;
    }

    /**
     * @param previous the last token of code so far
     * @param token    the next token of code: a word or a single character
     * @return the last token of code after it; whitespace keeps the previous one, and a second {@code +} or {@code -} joins the first
     */
    private static String tokenAfter(String previous, String token) {
        char first = token.charAt(0);
        if (Character.isJavaIdentifierStart(first)) {
            return token;
        }
        if ((first == '+' || first == '-') && previous.equals(token)) {
            return token.repeat(2);
        }
        return Character.isWhitespace(first) ? previous : token;
    }

    /**
     * A {@code /} after an operand divides, as in {@code a / b}, {@code (a) / b} or {@code a++ / b}; elsewhere, as after {@code =}, {@code (}, {@code ,} or
     * a keyword such as {@code return}, it opens a slashy string.
     */
    private static boolean slashyStringMayStartAfter(String previous) {
        if (Character.isJavaIdentifierStart(previous.charAt(0))) {
            return GROOVY_KEYWORDS_BEFORE_EXPRESSIONS.contains(previous);
        }
        char last = previous.charAt(previous.length() - 1);
        return previous.length() == 1 && !Character.isJavaIdentifierPart(last) && last != ')' && last != ']' && last != '}' && last != '"';
    }

    /**
     * Finds the end of a string that interpolates and reads its interpolations as code, so that a string, a comment or a brace within an interpolation
     * does not end it, e.g. in {@code "${"note" ? ares1 : ''}"} or {@code "${({ -> '' })() + ares1}"}. Strings within interpolations are kept on a stack
     * instead of being read recursively, so deep nesting neither overflows nor reads a character twice. Each kind escapes as Groovy does, see
     * {@link #endOfEscape} and {@link #endOfDollarSlashyEscape}. A slashy string that is not closed, which Groovy rejects,
     * leaves later ones of its kind to be read as code, see {@link #gradleNonCode}, so the rest of the file is read at most once for each kind.
     *
     * @param from     the offset of the opening delimiter
     * @param kind     the kind of the string, e.g. {@link #DOUBLE_QUOTED}
     * @param marks    if not null, marked for each character of code in an interpolation, e.g. {@code ares1} in {@code "${ares1}"} or
     *                     {@code "$ares1"}, but not in a string or comment within it; an interpolation that is not closed marks nothing
     * @param comments if not null, marked for each character of a comment in an interpolation; an interpolation that is not closed marks nothing
     * @return the offset after the closing delimiter; the end of the content for a quoted string that is not closed, and -1 for a slashy string that is
     *         not closed, whose {@code /} is then read as code
     */
    private static int endOfInterpolatingString(String content, int from, int kind, StringMarks marks, boolean[] comments) {
        Deque<Frame> frames = new ArrayDeque<>();
        frames.push(new Frame(kind));
        int index = from + OPENING_DELIMITERS.get(kind).length();
        // The offset of the outermost interpolation that is open, whose marks are cleared if the string is not closed.
        int openInterpolation = -1;
        while (index < content.length()) {
            int next = frames.element().kind == INTERPOLATION ? stepInInterpolation(content, index, frames, marks, comments) : stepInString(content, index, frames, marks);
            if (frames.isEmpty()) {
                return next;
            }
            if (frames.size() == 1) {
                openInterpolation = -1;
            }
            else if (openInterpolation < 0) {
                openInterpolation = index;
            }
            index = next;
        }
        if (kind == SLASHY || kind == DOLLAR_SLASHY) {
            // The string is read as code instead, which finds its comments again.
            clear(marks, from, content.length());
            fill(comments, from, content.length(), false);
            return -1;
        }
        if (openInterpolation >= 0) {
            clear(marks, openInterpolation, content.length());
            fill(comments, openInterpolation, content.length(), false);
        }
        return content.length();
    }

    /**
     * Reads the text of the string on top of the frames at {@code index}: an escape, its end, which pops it, the start of an interpolation, which pushes
     * one, or an interpolated name such as {@code $libs.ares}, which is marked.
     *
     * @return the offset after what was read
     */
    private static int stepInString(String content, int index, Deque<Frame> frames, StringMarks marks) {
        Frame string = frames.element();
        int escape = endOfEscape(content, index, string);
        if (escape >= 0) {
            return escape;
        }
        String closing = CLOSING_DELIMITERS.get(string.kind);
        if (content.startsWith(closing, index)) {
            frames.pop();
            return string.kind == TRIPLE_DOUBLE_QUOTED ? endOfTripledQuotes(content, index, closing) : index + closing.length();
        }
        if (string.kind == DOUBLE_QUOTED && content.charAt(index) == '\n') {
            frames.pop();
            return index + 1;
        }
        if (content.startsWith("${", index)) {
            string.interpolating = true;
            frames.push(new Frame(INTERPOLATION));
            return index + 2;
        }
        int end = index + 1;
        if (content.charAt(index) == '$' && end < content.length() && content.charAt(end) != '$' && Character.isJavaIdentifierStart(content.charAt(end))) {
            while (end < content.length() && (Character.isLetterOrDigit(content.charAt(end)) || content.charAt(end) == '_' || content.charAt(end) == '.')) {
                end++;
            }
            fill(marks == null ? null : marks.interpolated, index + 1, end, true);
            string.interpolating = true;
        }
        return end;
    }

    /**
     * @param string the string the escape would be in
     * @return the offset after the escape that starts at {@code index}, or -1 if none does: in quotes a backslash escapes the next character, and in a
     *         slashy string only {@code \/} is an escape
     */
    private static int endOfEscape(String content, int index, Frame string) {
        if (string.kind == SLASHY) {
            return content.startsWith("\\/", index) ? index + 2 : -1;
        }
        if (string.kind == DOLLAR_SLASHY) {
            return endOfDollarSlashyEscape(content, index, string.interpolating);
        }
        return content.charAt(index) == '\\' ? endOfQuotedEscape(content, index) : -1;
    }

    /**
     * @param index the offset of a backslash in a quoted string
     * @return the offset after the escape it starts: the backslash and the next character, or the whole line break of a line continuation, also a
     *         {@code \r\n} one, so that its {@code \n} does not end a single-quoted string
     */
    private static int endOfQuotedEscape(String content, int index) {
        return content.startsWith("\r\n", index + 1) ? index + 3 : index + 2;
    }

    /**
     * In a dollar slashy string {@code $/$}, {@code $/} and a run of dollar signs are escapes. Groovy reads such a run as text as long as the string has
     * not interpolated, e.g. in {@code $/$$${ares1}/$}. Once it has, Groovy pairs the dollar signs of a run from the left, so the last one of an odd run
     * starts an interpolation, e.g. in {@code $/${''}$$${ares1}/$}.
     *
     * @param interpolating whether the string has interpolated before {@code index}
     * @return the offset after the escape that starts at {@code index}, or -1 if none does
     */
    private static int endOfDollarSlashyEscape(String content, int index, boolean interpolating) {
        if (content.startsWith("$/", index)) {
            return index + (content.startsWith("$/$", index) ? 3 : 2);
        }
        if (!content.startsWith("$$", index)) {
            return -1;
        }
        int end = index;
        while (end < content.length() && content.charAt(end) == '$') {
            end++;
        }
        boolean lastStartsInterpolation = interpolating && (end - index) % 2 == 1 && end < content.length()
                && (content.charAt(end) == '{' || Character.isJavaIdentifierStart(content.charAt(end)));
        return lastStartsInterpolation ? end - 1 : end;
    }

    /**
     * Reads the code of the interpolation on top of the frames at {@code index}: a comment, which is marked in {@code comments}, a single-quoted string,
     * which is skipped, a string that interpolates, which pushes its frame, the brace that closes the interpolation, which pops it, or a token of code,
     * which is marked in {@code interpolated}.
     *
     * @return the offset after what was read
     */
    private static int stepInInterpolation(String content, int index, Deque<Frame> frames, StringMarks marks, boolean[] comments) {
        Frame interpolation = frames.element();
        int end = endOfComment(content, index);
        if (end >= 0) {
            fill(comments, index, end, true);
            return end;
        }
        char character = content.charAt(index);
        if (character == '\'') {
            String delimiter = content.startsWith("'''", index) ? "'''" : "'";
            interpolation.previous = "\"";
            mark(marks, index);
            return endOfString(content, index + delimiter.length(), delimiter);
        }
        int kind = interpolatingStringAt(content, index, interpolation.previous);
        if (kind >= 0) {
            interpolation.previous = "\"";
            mark(marks, index);
            frames.push(new Frame(kind));
            return index + OPENING_DELIMITERS.get(kind).length();
        }
        if (character == '}' && interpolation.depth == 0) {
            frames.pop();
            return index + 1;
        }
        if (character == '{') {
            interpolation.depth++;
        }
        else if (character == '}') {
            interpolation.depth--;
        }
        end = endOfCodeToken(content, index);
        fill(marks == null ? null : marks.interpolated, index, end, true);
        interpolation.previous = tokenAfter(interpolation.previous, content.substring(index, end));
        return end;
    }

    /** Sets the marks between the offsets to the value, unless there are no marks to set. */
    private static void fill(boolean[] marks, int from, int to, boolean value) {
        if (marks != null) {
            Arrays.fill(marks, from, to, value);
        }
    }

    /** Records that a string starts at the offset, unless there are no marks to set. */
    private static void mark(StringMarks marks, int start) {
        if (marks != null) {
            marks.starts[start] = true;
        }
    }

    /** Takes back the marks between the offsets, e.g. of a slashy string that turns out not to be closed, unless there are no marks to take back. */
    private static void clear(StringMarks marks, int from, int to) {
        if (marks != null) {
            Arrays.fill(marks.interpolated, from, to, false);
            Arrays.fill(marks.starts, from, to, false);
        }
    }

    /**
     * @param from      the offset after the opening delimiter
     * @param delimiter the quote that closes the string
     * @return the offset after the closing delimiter; a string with a single quote also ends at the end of its line
     */
    private static int endOfString(String content, int from, String delimiter) {
        int index = from;
        while (index < content.length()) {
            if (content.charAt(index) == '\\') {
                index = endOfQuotedEscape(content, index);
            }
            else if (content.startsWith(delimiter, index)) {
                return endOfTripledQuotes(content, index, delimiter);
            }
            else if (delimiter.length() == 1 && content.charAt(index) == '\n') {
                return index + 1;
            }
            else {
                index++;
            }
        }
        return content.length();
    }

    /**
     * Groovy closes a string of tripled quotes with the last three quotes of a run, so the first of the four quotes of {@code """a""""} is content and the
     * string is {@code a"}.
     *
     * @param index the offset of the first quote of the run, which is as long as the delimiter at least
     * @return the offset after the quotes that close the string
     */
    private static int endOfTripledQuotes(String content, int index, String delimiter) {
        if (delimiter.length() < 3) {
            return index + delimiter.length();
        }
        int end = index;
        while (end < content.length() && content.charAt(end) == delimiter.charAt(0)) {
            end++;
        }
        return end;
    }

    /**
     * @return the offset of the line terminator after {@code from}, which for Groovy is also a lone carriage return, or the length of the content
     */
    private static int endOfLine(String content, int from) {
        int index = from;
        while (index < content.length() && content.charAt(index) != '\n' && content.charAt(index) != '\r') {
            index++;
        }
        return index;
    }

    /** A string that interpolates, or an interpolation within one, that {@link #endOfInterpolatingString} reads. */
    private static final class Frame {

        private final int kind;

        /** For an interpolation, the number of braces of its code that are open. */
        private int depth;

        /** For an interpolation, the last token of its code, which decides whether a {@code /} opens a slashy string; an expression follows its start. */
        private String previous = "{";

        /** For a string, whether it has interpolated, which changes how a dollar slashy string reads a run of dollar signs. */
        private boolean interpolating;

        private Frame(int kind) {
            this.kind = kind;
        }
    }

    private GradleStringSyntax() {
        throw new UnsupportedOperationException("Utility class");
    }
}
