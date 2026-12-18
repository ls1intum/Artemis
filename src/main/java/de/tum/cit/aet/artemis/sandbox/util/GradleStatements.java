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
        return code.substring(offset, new Reading(code, offset).end());
    }

    /** Reads a statement character by character, tracking the quoted strings in it and the last character of text before a line break. */
    private static final class Reading {

        private final String code;

        private final int offset;

        private int lastText;

        private char quote;

        private boolean escaped;

        private Reading(String code, int offset) {
            this.code = code;
            this.offset = offset;
            this.lastText = offset - 1;
        }

        /** @return where the statement ends, see {@link GradleStatements#after} */
        private int end() {
            int limit = Math.min(code.length(), offset + AresAgentDetection.MAX_STATEMENT_LENGTH);
            int index = offset;
            while (index < limit) {
                char character = code.charAt(index);
                if (character == '\n') {
                    int next = nextText(index + 1);
                    if (!continuesAt(next)) {
                        return index;
                    }
                    // The white space up to the next line holds neither a quote nor a semicolon, and it ends an escape.
                    escaped = false;
                    index = next;
                }
                else if (endsWith(character, index)) {
                    return index;
                }
                else {
                    index++;
                }
            }
            return limit;
        }

        /** @return the index of the first character after the white space that starts at the index */
        private int nextText(int index) {
            int next = index;
            while (next < code.length() && Character.isWhitespace(code.charAt(next))) {
                next++;
            }
            return next;
        }

        /** @return whether the statement goes on after a line break: its line ends with an operator, or the next line starts with a method call */
        private boolean continuesAt(int next) {
            return (lastText >= offset && CONTINUING_ENDS.indexOf(code.charAt(lastText)) >= 0) || (next < code.length() && code.charAt(next) == '.');
        }

        /**
         * Reads a character other than a line break.
         *
         * @return whether it is a semicolon outside a quoted string, which ends the statement
         */
        private boolean endsWith(char character, int index) {
            if (!Character.isWhitespace(character)) {
                lastText = index;
            }
            if (escaped) {
                escaped = false;
            }
            else if (quote != 0) {
                escaped = character == '\\';
                quote = character == quote ? 0 : quote;
            }
            else if (character == '\'' || character == '"') {
                quote = character;
            }
            else {
                return character == ';';
            }
            return false;
        }
    }
}
