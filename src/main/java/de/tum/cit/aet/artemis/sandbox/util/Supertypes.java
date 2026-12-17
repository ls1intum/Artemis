package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * The types a declaration extends or implements, as written, without their annotations and type arguments.
 *
 * @param superclass the first type after {@code extends}, which is the superclass of a class; null if there is none
 * @param all        every type it extends or implements; the record components and the permitted subclasses are none
 */
record Supertypes(@Nullable String superclass, List<String> all) {

    /** Separates the names in the clauses {@code extends} and {@code implements} of a type declaration. */
    private static final Pattern SUPERTYPE_SEPARATOR = Pattern.compile("[\\s,]+");

    /**
     * Reads both the superclass and the other supertypes from the header, so an annotation, e.g. in {@code extends @Marker ParentTest}, hides neither.
     *
     * @param header the part of a type declaration between its name and its body
     */
    static Supertypes of(String header) {
        String outsideBrackets = outsideBrackets(AresTestCases.withoutAnnotations(header));
        List<String> names = new ArrayList<>();
        String superclass = null;
        String keyword = null;
        for (String token : SUPERTYPE_SEPARATOR.split(withoutWhitespaceAroundDots(outsideBrackets))) {
            if ("permits".equals(token)) {
                break;
            }
            if ("extends".equals(token) || "implements".equals(token)) {
                keyword = token;
            }
            else if (keyword != null && !token.isEmpty()) {
                superclass = superclass == null && "extends".equals(keyword) ? token : superclass;
                names.add(token);
            }
        }
        return new Supertypes(superclass, List.copyOf(names));
    }

    /**
     * Removes the whitespace Java allows around the dots of a qualified name, e.g. in {@code extends de.example . ParentTest}, in one pass, so a long run of
     * whitespace without a dot after it is read once.
     */
    private static String withoutWhitespaceAroundDots(String header) {
        StringBuilder joined = new StringBuilder(header.length());
        int index = 0;
        while (index < header.length()) {
            char character = header.charAt(index);
            int runEnd = endOfWhitespace(header, index);
            if (runEnd == index) {
                joined.append(character);
                // Whitespace after a dot belongs to the qualified name.
                index = character == '.' ? endOfWhitespace(header, index + 1) : index + 1;
            }
            else {
                // Whitespace before a dot belongs to the qualified name, other whitespace separates names.
                if (runEnd >= header.length() || header.charAt(runEnd) != '.') {
                    joined.append(header, index, runEnd);
                }
                index = runEnd;
            }
        }
        return joined.toString();
    }

    /** @return the index after the run of whitespace that starts at the index; the index itself if there is none */
    private static int endOfWhitespace(String text, int index) {
        int end = index;
        while (end < text.length() && Character.isWhitespace(text.charAt(end))) {
            end++;
        }
        return end;
    }

    /**
     * @param header a header without annotations, whose arguments may contain a {@code <} or {@code >}, e.g. {@code Marker<@Flag(1 > 0) Date>}, so the
     *                   parentheses enclose the record components only
     * @return the header without its type arguments and record components
     */
    private static String outsideBrackets(String header) {
        StringBuilder outsideBrackets = new StringBuilder();
        int nesting = 0;
        for (char character : header.toCharArray()) {
            if (character == '<' || character == '(') {
                nesting++;
            }
            else if (character == '>' || character == ')') {
                nesting = Math.max(0, nesting - 1);
                // The brackets separate tokens, e.g. Parent and implements in extends Parent<String>implements Marker.
                outsideBrackets.append(nesting == 0 ? " " : "");
            }
            else if (nesting == 0) {
                outsideBrackets.append(character);
            }
        }
        return outsideBrackets.toString();
    }
}
