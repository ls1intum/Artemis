package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The {@code -javaagent} options in the arguments of a Gradle call, e.g. of {@code jvmArgs '-javaagent:ares-agent.jar'}, or in the value an argument
 * provider returns, see {@link AresAgentDetection}. Only an option that is a whole argument counts, so that Artemis can tell that Gradle passes it to the JVM
 * as it is.
 */
final class GradleArgumentList {

    /**
     * The {@code -javaagent} option after a quote; group 1 is the agent. Gradle passes each string as one argument, so only an option at the start of one
     * loads an agent, see {@link #isWholeArgument}: not one after whitespace or a quote within it, e.g. not in
     * {@code '-Dexample=some -javaagent:ares-agent.jar'} or {@code '-Dexample="-javaagent:ares-agent.jar"'}, which are single system properties.
     */
    private static final Pattern GRADLE_JAVA_AGENT = Pattern.compile("(?<=['\"])-javaagent:((?:\\$\\{[^}'\"\\n]*+}?|[^'\"\\s,)<$]|\\$(?!\\{))*+)");

    /** A conversion of a Gradle string to a plain string, which keeps its value, like the templates use for the arguments of their provider. */
    private static final String TO_STRING = ".toString()";

    /** The most brackets around an argument the detection follows, e.g. three in {@code jvmArgs((['-javaagent:ares-agent.jar']))}. */
    private static final int MAX_ARGUMENT_NESTING = 4;

    private GradleArgumentList() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * The agents of the options that start a string between the offsets which is a whole argument, see {@link #GRADLE_JAVA_AGENT} and
     * {@link #isWholeArgument}, and whose dollar signs Groovy all interpolates, see {@link #interpolatesEveryDollarSign}.
     *
     * @param from      the offset where the arguments start, e.g. right after {@code jvmArgs}
     * @param afterCall whether the arguments follow the name of a call, so that parentheses right at their start are those of the call
     */
    static List<String> javaAgentsIn(String code, boolean[] strings, int from, int to, boolean afterCall) {
        // More agents than the detection follows make the build file one whose agent cannot be told, see AresAgentDetection#gradleAttachesAresAgent.
        // The agent runs to the end of its string, spaces included, and every dollar sign of that whole value must be interpolated, also one after a space.
        return GRADLE_JAVA_AGENT.matcher(code).region(from, to).results().limit(AresAgentDetection.MAX_GRADLE_DECLARATIONS + 1L)
                .filter(agent -> strings[agent.start()] && isWholeArgument(code, strings, agent.start() - 1, new ArgumentList(from, to, afterCall)))
                .map(agent -> new QuotedAgent(code.charAt(agent.start() - 1), code.substring(agent.start(1), endOfLiteralValue(code, strings, agent.start() - 1))))
                .filter(agent -> interpolatesEveryDollarSign(agent.quote(), agent.value())).map(QuotedAgent::value).toList();
    }

    /**
     * An agent as written in a string literal.
     *
     * @param quote the quote that opens the literal
     * @param value the agent, up to the end of the literal
     */
    private record QuotedAgent(char quote, String value) {
    }

    /**
     * The end of the value of the string literal whose opening quote is at the offset, i.e. the offset of its closing delimiter. Gradle passes the whole
     * literal as one argument, so the agent of {@code '-javaagent:/opt/test agents/ares-agent.jar'} runs to that delimiter, spaces included.
     */
    private static int endOfLiteralValue(String code, boolean[] strings, int quote) {
        char delimiter = code.charAt(quote);
        int opening = quote;
        while (opening > 0 && quote - opening < 2 && code.charAt(opening - 1) == delimiter) {
            opening--;
        }
        int end = quote + 1;
        while (end < code.length() && strings[end]) {
            end++;
        }
        int closing = end;
        while (closing > quote + 1 && end - closing < quote - opening + 1 && code.charAt(closing - 1) == delimiter) {
            closing--;
        }
        return closing;
    }

    /**
     * Whether Groovy interpolates every dollar sign of an agent, so that the JVM receives the file Artemis reads from it. A single-quoted string, e.g.
     * {@code '-javaagent:${agentJar.singleFile.absolutePath}'}, interpolates nothing, and an escaped dollar sign, e.g. in
     * {@code "-javaagent:\${agentJar.singleFile.absolutePath}"}, stays as it is: the JVM then looks for a file whose name contains the placeholder, which is
     * no agent Artemis can tell.
     *
     * @param quote the quote that opens the string of the agent
     * @param agent the agent as written in the string
     */
    private static boolean interpolatesEveryDollarSign(char quote, String agent) {
        int dollar = agent.indexOf('$');
        if (dollar >= 0 && quote == '\'') {
            return false;
        }
        for (; dollar >= 0; dollar = agent.indexOf('$', dollar + 1)) {
            int backslashes = 0;
            while (dollar - backslashes > 0 && agent.charAt(dollar - backslashes - 1) == '\\') {
                backslashes++;
            }
            if (backslashes % 2 == 1) {
                return false;
            }
        }
        return true;
    }

    /**
     * The arguments of a call or the value of a method between two offsets.
     *
     * @param afterCall whether the arguments follow the name of a call, so that parentheses right at their start are those of the call
     */
    private record ArgumentList(int from, int to, boolean afterCall) {
    }

    /**
     * Whether the string literal whose opening quote is at the offset is a whole argument, so that it starts the argument Gradle passes: it opens a literal,
     * also as the last of the three quotes of a triple-quoted one, rather than standing within one, e.g. not the inner quote of
     * {@code '-Dexample="-javaagent:ares-agent.jar"'}; the code before it separates arguments (the name of the call, {@code (}, {@code [}, {@code ,} or the
     * {@code +=} of a scalar addition); and
     * the code after it ends one, see {@link #endsArgument}, also after {@code .toString()}. A literal that is concatenated with another one, e.g.
     * {@code '-Dexample=' + '-javaagent:ares-agent.jar'}, or transformed is no argument Artemis can tell.
     */
    private static boolean isWholeArgument(String code, boolean[] strings, int quote, ArgumentList arguments) {
        int opening = quote;
        while (opening > 0 && quote - opening < 2 && code.charAt(opening - 1) == code.charAt(quote)) {
            opening--;
        }
        if (opening > 0 && strings[opening - 1]) {
            return false;
        }
        int before = opening - 1;
        while (before >= arguments.from() && Character.isWhitespace(code.charAt(before))) {
            before--;
        }
        // A scalar addition, e.g. jvmArgs += "-javaagent:ares-agent.jar", passes the literal as one argument like a list of it.
        boolean scalarAddition = "+=".equals(code.substring(arguments.from(), opening).strip());
        if (!scalarAddition && (before >= arguments.from() && "([,".indexOf(code.charAt(before)) < 0 || !inArgumentList(code, strings, opening, arguments))) {
            return false;
        }
        int after = quote + 1;
        while (after < code.length() && strings[after]) {
            after++;
        }
        if (code.startsWith(TO_STRING, after)) {
            after += TO_STRING.length();
        }
        return endsArgument(code, after, arguments.to());
    }

    /** Whether the code at the offset ends an argument: after whitespace, {@code ,}, {@code )}, {@code ]}, {@code ;}, a brace or the end of the arguments. */
    private static boolean endsArgument(String code, int offset, int to) {
        int after = offset;
        while (after < to && Character.isWhitespace(code.charAt(after))) {
            after++;
        }
        return after >= to || ",)];{}".indexOf(code.charAt(after)) >= 0;
    }

    /**
     * Whether the offset lies directly in the argument list: each bracket around it opens right where the arguments, or the bracket around it, start, and is
     * no brace, e.g. {@code jvmArgs(...)}, {@code jvmArgs([...])} or {@code jvmArgs += [...]}. A bracket after other code groups an expression, e.g.
     * {@code '-Dexample=' + ('-javaagent:ares-agent.jar')}, whose value Artemis cannot tell, and so does one whose value code after it transforms, e.g.
     * {@code ['-javaagent:ares-agent.jar'].collect { ... }}; only the parentheses of the call pass their arguments whatever follows them. A list passes its
     * elements only as the whole value: a list in a list, or next to other arguments, e.g. {@code jvmArgs(['-javaagent:ares-agent.jar'], '-Xmx1g')}, passes
     * its text, and {@code jvmArgs ['-javaagent:ares-agent.jar']} reads an element of the arguments.
     */
    private static boolean inArgumentList(String code, boolean[] strings, int offset, ArgumentList arguments) {
        Deque<Integer> open = openBracketsBefore(code, strings, arguments.from(), offset);
        if (open.size() > MAX_ARGUMENT_NESTING) {
            return false;
        }
        int start = arguments.from();
        boolean inCall = false;
        boolean inList = false;
        // Grouping parentheses directly in the call, e.g. jvmArgs((['-javaagent:ares-agent.jar']), '-Xmx1g'), keep it the argument of the call.
        int groups = 0;
        // Whether the offset lies in a later argument, e.g. ('-javaagent:ares-agent.jar') of jvmArgs('-Xmx1g', ('-javaagent:ares-agent.jar')), where a list is
        // one of several arguments, whose text Gradle passes.
        boolean laterArgument = false;
        for (Iterator<Integer> outward = open.descendingIterator(); outward.hasNext();) {
            int bracket = outward.next();
            Optional<Enclosure> enclosure = enclosureOf(code, arguments, start, bracket);
            if (enclosure.isEmpty() || (enclosure.get() == Enclosure.LIST && (inList || laterArgument))
                    || !passesItsValue(code, strings, arguments, bracket, enclosure.get(), inCall, groups)) {
                return false;
            }
            laterArgument |= enclosure.get() == Enclosure.GROUP && code.substring(start, bracket).strip().endsWith(",");
            boolean group = enclosure.get() == Enclosure.GROUP && inCall;
            groups = group ? groups + 1 : 0;
            inCall = enclosure.get() == Enclosure.CALL || group;
            inList |= enclosure.get() == Enclosure.LIST;
            start = bracket + 1;
        }
        return true;
    }

    /** What a bracket around an argument is. */
    private enum Enclosure {
        /** The parentheses of the call, e.g. of {@code jvmArgs(...)}. */
        CALL,
        /** A list, e.g. of {@code jvmArgs([...])}. */
        LIST,
        /** Parentheses that group an expression, e.g. of {@code jvmArgs = (...)}. */
        GROUP
    }

    /**
     * What the bracket at the offset is, if it opens right where the arguments, or the bracket around it, start, or right after {@code =} or {@code +=} at
     * the start of the arguments; empty for a brace, a bracket after other code, or a list right after the name of the call, which reads an element.
     *
     * @param start the offset where the arguments, or the bracket around this one, start
     */
    private static Optional<Enclosure> enclosureOf(String code, ArgumentList arguments, int start, int bracket) {
        char kind = code.charAt(bracket);
        String before = code.substring(start, bracket).strip();
        boolean first = start == arguments.from();
        boolean assignment = first && ("=".equals(before) || "+=".equals(before));
        // Parentheses that start a later argument, e.g. jvmArgs('-Xmx1g', ('-javaagent:ares-agent.jar')), group it like those of the first one; a list there
        // still passes its text.
        if (kind == '(' && !first && before.endsWith(",")) {
            return Optional.of(Enclosure.GROUP);
        }
        if (kind == '{' || !(before.isEmpty() || assignment)) {
            return Optional.empty();
        }
        boolean rightAfterTheName = first && arguments.afterCall() && !assignment;
        if (kind == '(') {
            return Optional.of(rightAfterTheName ? Enclosure.CALL : Enclosure.GROUP);
        }
        return rightAfterTheName ? Optional.empty() : Optional.of(Enclosure.LIST);
    }

    /**
     * Whether a bracket passes its value as it is: nothing after its closing bracket transforms the value, and a list in the parentheses of the call is the
     * only argument. The parentheses of the call pass their arguments whatever follows them.
     */
    private static boolean passesItsValue(String code, boolean[] strings, ArgumentList arguments, int bracket, Enclosure enclosure, boolean inCall, int groups) {
        if (enclosure == Enclosure.CALL) {
            return true;
        }
        int closing = closingBracket(code, strings, bracket, arguments.to());
        if (closing < 0) {
            return false;
        }
        return enclosure == Enclosure.LIST && inCall ? closesCall(code, afterGroups(code, closing + 1, arguments.to(), groups), arguments.to())
                : endsArgument(code, closing + 1, arguments.to());
    }

    /** The offset after the given number of parentheses that close groups at the offset, with the space between them; -1 if another character comes first. */
    private static int afterGroups(String code, int offset, int to, int groups) {
        int after = offset;
        for (int closed = 0; closed < groups; closed++) {
            while (after < to && Character.isWhitespace(code.charAt(after))) {
                after++;
            }
            if (after >= to || code.charAt(after) != ')') {
                return to;
            }
            after++;
        }
        return after;
    }

    /** The offsets of the brackets that the code between the offsets opens and does not close, outside strings, innermost first. */
    private static Deque<Integer> openBracketsBefore(String code, boolean[] strings, int from, int offset) {
        Deque<Integer> open = new ArrayDeque<>();
        for (int index = from; index < offset; index++) {
            char character = code.charAt(index);
            if (!strings[index] && "([{".indexOf(character) >= 0) {
                open.push(index);
            }
            else if (!strings[index] && ")]}".indexOf(character) >= 0 && !open.isEmpty()) {
                open.pop();
            }
        }
        return open;
    }

    /** Whether the parenthesis of the call follows the offset, after whitespace, so that the value before it is the only argument. */
    private static boolean closesCall(String code, int offset, int to) {
        int after = offset;
        while (after < to && Character.isWhitespace(code.charAt(after))) {
            after++;
        }
        return after < to && code.charAt(after) == ')';
    }

    /** The offset of the bracket that closes the one at the offset, outside strings, or -1 if it is not closed before {@code to}. */
    static int closingBracket(String code, boolean[] strings, int bracket, int to) {
        int open = 0;
        for (int index = bracket; index < to; index++) {
            if (!strings[index]) {
                open += AresAgentDetection.bracketChange(code.charAt(index));
                if (open == 0) {
                    return index;
                }
            }
        }
        return -1;
    }
}
