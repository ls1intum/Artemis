package de.tum.cit.aet.artemis.sandbox.util;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tells whether code of a Gradle build file runs only under a condition, for {@link AresAgentDetection}: a call in such code may never run, so an agent it
 * passes does not count.
 */
final class GradleConditions {

    /** The first word of the code before the brace of a block, e.g. {@code if} of {@code if (...)}. */
    private static final Pattern GRADLE_FIRST_WORD = Pattern.compile("^[A-Za-z_$][\\w$]*+");

    /** The words that start a block that runs only under a condition, e.g. {@code if (...)}. */
    private static final Set<String> CONDITIONAL_WORDS = Set.of("if", "else", "for", "while", "switch", "catch", "do");

    /** The method called last before the brace of a block, e.g. {@code each} of {@code .each}; group 1 is the method. */
    private static final Pattern GRADLE_LAST_CALL = Pattern.compile("\\.\\s*+([A-Za-z_$][\\w$]*+)\\s*+(?:\\([^()]*+\\))?$");

    /** The methods that run a block for each element of something, or only under a condition, e.g. {@code each} or {@code onlyIf}. */
    private static final Set<String> ITERATING_METHODS = Set.of("each", "eachWithIndex", "forEach", "times", "upto", "downto", "step", "collect", "collectMany", "findAll", "find",
            "any", "every", "grep", "inject", "onlyIf");

    /** The header of a statement that runs only under a condition, e.g. {@code if (...)} before a call without braces, or a ternary or short-circuit operator. */
    private static final Pattern GRADLE_CONDITION = Pattern.compile("(?<![\\w$])(?:if|else|for|while)(?![\\w$])|\\?|&&|\\|\\|");

    private GradleConditions() {
    }

    /**
     * Whether the call at the offset runs only under a condition: in a block that runs only under a condition or for each element of something, e.g.
     * {@code if (...) { ... }} or {@code .each { ... }}, see {@link #isConditionalBlock}, or in a statement with a condition without braces, e.g.
     * {@code if (ares) jvmArgs '...'}, also with the condition on the line before, or as an operand of a ternary or short-circuit operator.
     *
     * @param strings for each character of the build file whether it belongs to a string
     */
    static boolean runsConditionally(String code, boolean[] strings, GradleBraces braces, int offset) {
        return runsConditionally(code, strings, braces, offset, new HashMap<>());
    }

    /**
     * Like {@link #runsConditionally(String, boolean[], GradleBraces, int)}, for many calls on the same lines.
     *
     * @param conditionStarts for each start of a line read so far, where its statement starts together with a condition on the lines before, see
     *                            {@link #conditionStart}
     */
    static boolean runsConditionally(String code, boolean[] strings, GradleBraces braces, int offset, Map<Integer, Integer> conditionStarts) {
        if (braces.around(offset).stream().anyMatch(brace -> isConditionalBlock(GradleBraces.blockOpener(code, strings, brace)))) {
            return true;
        }
        int lineStart = code.lastIndexOf('\n', offset - 1) + 1;
        return hasConditionInStatement(code, strings, conditionStarts.computeIfAbsent(lineStart, start -> conditionStart(code, strings, start)), offset);
    }

    /**
     * Whether the statement before the offset, read from the start, has a condition: the code outside strings after the last semicolon or brace up to the
     * offset, e.g. {@code useAres ? } or {@code if (ares) }. Only that part is read, backwards from the offset, so many statements on one line are each read
     * once. A statement longer than {@link AresAgentDetection#MAX_STATEMENT_LENGTH} counts as one with a condition, which can only make the detection miss an agent.
     */
    static boolean hasConditionInStatement(String code, boolean[] strings, int start, int offset) {
        int from = offset;
        while (from > start && (strings[from - 1] || ";{}".indexOf(code.charAt(from - 1)) < 0)) {
            if (offset - from >= AresAgentDetection.MAX_STATEMENT_LENGTH) {
                return true;
            }
            from--;
        }
        StringBuilder statement = new StringBuilder();
        for (int index = from; index < offset; index++) {
            if (!strings[index]) {
                statement.append(code.charAt(index));
            }
        }
        return GRADLE_CONDITION.matcher(statement).find();
    }

    /**
     * Where the statement on the line that starts at the offset begins, together with a condition without braces on the lines before it, which applies to
     * the first statement after it: an else, or a header whose parentheses close at the end of the line before, also one that opens them on an earlier line.
     */
    static int conditionStart(String code, boolean[] strings, int lineStart) {
        int previousEnd = lineStart - 1;
        while (previousEnd > 0 && Character.isWhitespace(code.charAt(previousEnd - 1))) {
            previousEnd--;
        }
        if (previousEnd <= 0) {
            return lineStart;
        }
        int previousStart = code.lastIndexOf('\n', previousEnd - 1) + 1;
        String previous = code.substring(previousStart, previousEnd).strip();
        if (previous.endsWith("else")) {
            return previousStart;
        }
        if (!previous.endsWith(")")) {
            return lineStart;
        }
        int opening = GradleTestTasks.openingParenthesis(code, strings, previousEnd - 1, Math.max(0, lineStart - AresAgentDetection.MAX_STATEMENT_LENGTH));
        return opening < 0 ? previousStart : code.lastIndexOf('\n', opening) + 1;
    }

    /**
     * Whether the code before the brace of a block starts a block that runs only under a condition or for each element of something, e.g. {@code if (...)},
     * {@code else}, {@code for (...)} or {@code .each}: a call in it may never run.
     */
    private static boolean isConditionalBlock(String opener) {
        Matcher firstWord = GRADLE_FIRST_WORD.matcher(opener);
        Matcher lastCall = GRADLE_LAST_CALL.matcher(opener);
        return (firstWord.find() && CONDITIONAL_WORDS.contains(firstWord.group())) || (lastCall.find() && ITERATING_METHODS.contains(lastCall.group(1)));
    }
}
