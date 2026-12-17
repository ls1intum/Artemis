package de.tum.cit.aet.artemis.sandbox.util;

/**
 * Reads where a statement of a Gradle build file ends, for {@link AresAgentDetection}, which reads what a statement gives a variable or a configuration.
 */
final class GradleStatements {

    /** The last characters of a line after which a Gradle statement continues on the next line. */
    private static final String CONTINUING_ENDS = "=(,.+:";

    private GradleStatements() {
    }

    /**
     * @return the rest of the statement after the offset, up to a semicolon outside a quoted string, e.g. not the one of {@code jvmArgs '-Dseparator=;', ...},
     *         and at most {@link AresAgentDetection#MAX_STATEMENT_LENGTH} characters: the rest of its line and every following line while the statement continues, because a
     *         line ends with an operator such as {@code =} or the next one starts with a method call, as in {@code def agentJar =} followed by
     *         {@code configurations.aresAgent} on the next line. Its end is found before any text is copied, so reading many statements of one long line
     *         copies only each statement.
     */
    static String after(String code, int offset) {
        int limit = Math.min(code.length(), offset + AresAgentDetection.MAX_STATEMENT_LENGTH);
        int lastText = offset - 1;
        char quote = 0;
        boolean escaped = false;
        for (int index = offset; index < limit; index++) {
            char character = code.charAt(index);
            if (character == '\n') {
                int next = index + 1;
                while (next < code.length() && Character.isWhitespace(code.charAt(next))) {
                    next++;
                }
                boolean continues = (lastText >= offset && CONTINUING_ENDS.indexOf(code.charAt(lastText)) >= 0) || (next < code.length() && code.charAt(next) == '.');
                if (!continues) {
                    return code.substring(offset, index);
                }
                // The white space up to the next line holds neither a quote nor a semicolon, and it ends an escape.
                escaped = false;
                index = next - 1;
                continue;
            }
            if (!Character.isWhitespace(character)) {
                lastText = index;
            }
            if (escaped) {
                escaped = false;
            }
            else if (quote != 0) {
                if (character == '\\') {
                    escaped = true;
                }
                else if (character == quote) {
                    quote = 0;
                }
            }
            else if (character == '\'' || character == '"') {
                quote = character;
            }
            else if (character == ';') {
                return code.substring(offset, index);
            }
        }
        return code.substring(offset, limit);
    }
}
