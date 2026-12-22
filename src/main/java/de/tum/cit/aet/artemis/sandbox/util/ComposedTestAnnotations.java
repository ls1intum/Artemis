package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads what a Java source of the tests repository means beyond its own text, for {@link AresTestSources}: the annotation types of the repository that
 * make a method a test, and the Unicode escapes through which Java reads a source differently than it is written. All searches run on the masked source,
 * see {@link AresPolicyAnnotations#mask(String)}.
 */
final class ComposedTestAnnotations {

    /** The u of a Unicode escape after its backslash, one or more, and its four hexadecimal digits, group 1 (JLS 3.3). */
    private static final Pattern UNICODE_ESCAPE_REST = Pattern.compile("u++([0-9A-Fa-f]{4})");

    /** The digits of the escapes of a quote, a backslash or a line break, which change where a literal ends. */
    private static final Set<String> LITERAL_ENDING_ESCAPES = Set.of("0022", "0027", "005c", "000a", "000d");

    /** An annotation, with the qualifier of its name, if any, and its simple name. */
    static final Pattern ANNOTATION_USE = Pattern.compile(AresPolicyAnnotations.ANNOTATION_START
            + "((?:\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+\\s*+\\.\\s*+)*+)(\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+)");

    /** The declaration of an annotation type, with its simple name. */
    private static final Pattern ANNOTATION_TYPE_DECLARATION = Pattern.compile(
            AresPolicyAnnotations.ANNOTATION_START + "interface" + AresPolicyAnnotations.END_OF_IDENTIFIER + "\\s*+(\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+)");

    /** The modifiers that may stand between the annotations of an annotation type and its declaration. */
    private static final Set<String> ANNOTATION_TYPE_MODIFIERS = Set.of("public", "protected", "private", "abstract", "static", "strictfp");

    private ComposedTestAnnotations() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Finds the annotation types of a repository that make a method a test: those that carry a JUnit or Ares test annotation, e.g. {@code SortingCase} in
     * {@code @Test @interface SortingCase}, and those that carry such an annotation type in turn, in any file. The annotations are read by their simple name,
     * see {@link AresTestSources}.
     *
     * @param sources the contents of all Java files of the repository
     * @return the simple names of the annotation types
     */
    static Set<String> find(Collection<String> sources) {
        List<String> declaringAnnotationTypes = sources.stream().filter(source -> source.contains("interface")).map(AresPolicyAnnotations::mask)
                .filter(masked -> ANNOTATION_TYPE_DECLARATION.matcher(masked).find()).toList();
        // The annotation types each annotation annotates, by its simple name, read in one pass over each file; the test annotations are then followed
        // through them once, so a long chain of annotation types is not read again for each of its links.
        Map<String, Set<String>> annotatedBy = new HashMap<>();
        for (String masked : declaringAnnotationTypes) {
            Matcher annotation = ANNOTATION_USE.matcher(masked);
            AnnotatedType run = new AnnotatedType(Optional.empty(), -1);
            while (annotation.find()) {
                // The annotations before one declaration annotate the same type, so the declaration is looked for once for all of them.
                if (annotation.start() >= run.end()) {
                    run = annotatedAnnotationType(masked, annotation.end());
                }
                String name = annotation.group(2);
                run.type().ifPresent(type -> annotatedBy.computeIfAbsent(name, _ -> new HashSet<>()).add(type));
            }
        }
        Set<String> composedTests = new HashSet<>();
        Deque<String> markers = new ArrayDeque<>(AresTestSources.TEST_MARKER_NAMES);
        while (!markers.isEmpty()) {
            for (String type : annotatedBy.getOrDefault(markers.poll(), Set.of())) {
                if (composedTests.add(type)) {
                    markers.add(type);
                }
            }
        }
        return Set.copyOf(composedTests);
    }

    /**
     * Java translates every Unicode escape before it reads the code (JLS 3.3), but this class reads the source as written, so an escape in the code or in a
     * comment, e.g. in the name of a test annotation or as a line break that ends a line comment, may hide what Java reads. In a literal an escape is only
     * text, unless it writes a character that ends the literal or an escape sequence: a quote, a backslash or a line break. Likewise, Java leaves out a
     * character of the code that is ignorable in identifiers, so {@code Te}, a zero width non-joiner and {@code st} name {@code Test}.
     *
     * @param masked the source masked by {@link AresPolicyAnnotations#mask(String)}
     */
    static boolean hasUnreadableUnicodeEscape(String source, String masked) {
        // Java also ignores an identifier-ignorable character in an identifier (JLS 3.8), e.g. a zero width non-joiner in the name of a test annotation.
        if (masked.codePoints().anyMatch(Character::isIdentifierIgnorable)) {
            return true;
        }
        if (!source.contains("\\u")) {
            return false;
        }
        String commentsMasked = AresPolicyAnnotations.maskComments(source);
        Matcher rest = UNICODE_ESCAPE_REST.matcher(source);
        // A backslash starts an escape only if an even number of backslashes precedes it, so each run of backslashes is counted once, from its start.
        int run = 0;
        for (int backslash = 0; backslash < source.length(); backslash++) {
            if (source.charAt(backslash) != '\\') {
                run = 0;
                continue;
            }
            run++;
            if (run % 2 == 1 && rest.region(backslash + 1, source.length()).lookingAt() && changesTheCode(masked, commentsMasked, backslash, rest.group(1))) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param backslash the offset of the backslash of a Unicode escape
     * @param digits    its hexadecimal digits
     * @return whether the escape changes how Java reads the code: one in code or in a comment, or one in a literal that ends it
     */
    private static boolean changesTheCode(String masked, String commentsMasked, int backslash, String digits) {
        boolean inCode = masked.charAt(backslash) == '\\';
        boolean inComment = commentsMasked.charAt(backslash) != '\\';
        return inCode || inComment || LITERAL_ENDING_ESCAPES.contains(digits.toLowerCase(Locale.ROOT));
    }

    /**
     * The annotation type that a run of annotations annotates.
     *
     * @param type the simple name of the annotation type; empty if the annotations annotate no annotation type
     * @param end  the offset where the run ends: after the name of the type, or where something else than an annotation or a modifier follows
     */
    private record AnnotatedType(Optional<String> type, int end) {
    }

    /**
     * @param from the offset after the name of an annotation
     * @return the annotation type the annotation annotates, if it annotates one, and where the annotations before it end; other annotations and modifiers may
     *         come in between
     */
    private static AnnotatedType annotatedAnnotationType(String masked, int from) {
        int index = from;
        while (true) {
            while (index < masked.length() && Character.isWhitespace(masked.charAt(index))) {
                index++;
            }
            if (index >= masked.length()) {
                return new AnnotatedType(Optional.empty(), masked.length());
            }
            if (masked.charAt(index) == '@') {
                Matcher declaration = ANNOTATION_TYPE_DECLARATION.matcher(masked).region(index, masked.length());
                if (declaration.lookingAt()) {
                    return new AnnotatedType(Optional.of(declaration.group(1)), declaration.end());
                }
            }
            int next = afterAnnotationOrModifier(masked, index);
            if (next < 0) {
                return new AnnotatedType(Optional.empty(), index);
            }
            index = next;
        }
    }

    /**
     * @param index the offset of something other than whitespace
     * @return the offset after the arguments, the annotation or the modifier of an annotation type that starts there; the end of the source for arguments that
     *         are not closed; -1 if something else starts there
     */
    private static int afterAnnotationOrModifier(String masked, int index) {
        char next = masked.charAt(index);
        if (next == '(') {
            int end = endOfParentheses(masked, index);
            return end < 0 ? masked.length() : end;
        }
        if (next == '@') {
            Matcher annotation = ANNOTATION_USE.matcher(masked).region(index, masked.length());
            return annotation.lookingAt() ? annotation.end() : -1;
        }
        if (Character.isJavaIdentifierStart(next)) {
            int end = index + 1;
            while (end < masked.length() && Character.isJavaIdentifierPart(masked.charAt(end))) {
                end++;
            }
            return ANNOTATION_TYPE_MODIFIERS.contains(masked.substring(index, end)) ? end : -1;
        }
        return -1;
    }

    /**
     * @return the offset after the parenthesis that closes the one at {@code open}, or -1 if none does
     */
    private static int endOfParentheses(String masked, int open) {
        int depth = 0;
        for (int index = open; index < masked.length(); index++) {
            char character = masked.charAt(index);
            if (character == '(') {
                depth++;
            }
            else if (character == ')' && --depth == 0) {
                return index + 1;
            }
        }
        return -1;
    }
}
