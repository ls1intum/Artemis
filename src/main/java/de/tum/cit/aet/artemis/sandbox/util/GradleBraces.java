package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

/**
 * The blocks of a build file, computed once in linear time, so that the blocks around each call need not be searched from the start of the file again, and
 * the brackets and blocks of the Gradle build files that {@link AresAgentDetection} reads.
 */
final class GradleBraces {

    /** For each offset, the brace of the innermost block that is open there, or -1. */
    private final int[] innermost;

    /** For each brace that opens a block, the brace of the block around it, or -1. */
    private final int[] parent;

    private GradleBraces(int[] innermost, int[] parent) {
        this.innermost = innermost;
        this.parent = parent;
    }

    static GradleBraces of(String code, boolean[] strings) {
        int[] innermost = new int[code.length() + 1];
        int[] parent = new int[code.length()];
        Deque<Integer> open = new ArrayDeque<>();
        for (int index = 0; index < code.length(); index++) {
            innermost[index] = open.isEmpty() ? -1 : open.peek();
            if (!strings[index] && code.charAt(index) == '{') {
                parent[index] = innermost[index];
                open.push(index);
            }
            else if (!strings[index] && code.charAt(index) == '}' && !open.isEmpty()) {
                open.pop();
            }
        }
        innermost[code.length()] = open.isEmpty() ? -1 : open.peek();
        return new GradleBraces(innermost, parent);
    }

    /** The offset of the brace of the innermost block that is open at the offset, or -1. */
    int innermostAt(int offset) {
        return innermost[offset];
    }

    /** The offsets of the braces of the blocks around the offset, innermost first. */
    List<Integer> around(int offset) {
        List<Integer> braces = new ArrayList<>();
        for (int brace = innermost[offset]; brace >= 0; brace = parent[brace]) {
            braces.add(brace);
        }
        return braces;
    }

    /**
     * @return the code of the statement before the brace that opens a block, e.g. {@code tasks.withType(Test).configureEach} or {@code def configureAgent()}:
     *         from the end of the previous statement, on the last line that is not blank and does not continue the line before with a method call such as
     *         {@code .configureEach}
     */
    static String blockOpener(String code, boolean[] strings, int brace) {
        int start = brace;
        while (start > 0 && brace - start < AresAgentDetection.MAX_STATEMENT_LENGTH && (strings[start - 1] || ";{}".indexOf(code.charAt(start - 1)) < 0)) {
            start--;
        }
        String[] lines = code.substring(start, brace).split("\n", -1);
        int first = lines.length - 1;
        // A brace on a line of its own opens the block of the statement on the lines before it, such as an if with its condition.
        while (first > 0 && lines[first].isBlank()) {
            first--;
        }
        while (first > 0 && lines[first].strip().startsWith(".")) {
            first--;
        }
        // A header whose parentheses span several lines starts on the line that opens them; parentheses in strings do not count.
        while (first > 0 && parenthesesClosedBefore(code, strings, start + lineOffset(lines, first), brace) > 0) {
            first--;
        }
        return String.join("\n", Arrays.copyOfRange(lines, first, lines.length)).strip();
    }

    /** The offset of a line within the text the lines were split from at line breaks. */
    private static int lineOffset(String[] lines, int line) {
        int offset = 0;
        for (int index = 0; index < line; index++) {
            offset += lines[index].length() + 1;
        }
        return offset;
    }

    /**
     * How many parentheses the code between the offsets closes that it does not open, outside strings, e.g. 1 for ") {" of a header whose condition starts
     * on an earlier line.
     */
    private static int parenthesesClosedBefore(String code, boolean[] strings, int from, int to) {
        int open = 0;
        int unopened = 0;
        for (int index = from; index < to; index++) {
            if (strings[index]) {
                continue;
            }
            if (code.charAt(index) == '(') {
                open++;
            }
            else if (code.charAt(index) == ')') {
                if (open > 0) {
                    open--;
                }
                else {
                    unopened++;
                }
            }
        }
        return unopened;
    }

    /**
     * @param strings for each character of the build file whether it belongs to a string, whose brackets are text
     * @return the offset of the brace that closes the block whose content starts at the offset
     */
    static int endOfBlock(String code, boolean[] strings, int offset) {
        int open = 1;
        for (int index = offset; index < code.length(); index++) {
            if (strings[index]) {
                continue;
            }
            open += bracketChange(code.charAt(index));
            if (open == 0) {
                return index;
            }
        }
        return code.length();
    }

    static int openBrackets(String code, boolean[] strings, int from, int to) {
        int open = 0;
        for (int index = from; index < to; index++) {
            if (!strings[index]) {
                open += bracketChange(code.charAt(index));
            }
        }
        return open;
    }

    static int bracketChange(char character) {
        return switch (character) {
            case '(', '[', '{' -> 1;
            case ')', ']', '}' -> -1;
            default -> 0;
        };
    }
}
