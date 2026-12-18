package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Set;

/**
 * Reads the modifiers of a type declaration in a masked source, see {@link AresPolicyAnnotations#mask(String)}, e.g. to tell a nested type that a subclass
 * inherits from a private one.
 */
final class TypeModifiers {

    /** The modifiers a type declaration may have. */
    private static final Set<String> TYPE_MODIFIERS = Set.of("public", "protected", "private", "static", "final", "abstract", "sealed", "non-sealed", "strictfp");

    private TypeModifiers() {
    }

    /**
     * Reads the modifiers of a type declaration backwards from its keyword, past annotations among them, e.g. {@code public @Deprecated static}, and past
     * comments, which the masked source holds as spaces, however long they are.
     *
     * @return the modifiers before the type declaration at the offset, in their order, each followed by one space, e.g. {@code public static }; empty if it has
     *         none
     */
    static String before(String masked, int declaration) {
        Deque<String> modifiers = new ArrayDeque<>();
        int position = declaration;
        while (true) {
            position = afterLastCode(masked, position);
            if (position == 0) {
                break;
            }
            int nameEnd = position;
            if (masked.charAt(position - 1) == ')') {
                // The arguments of an annotation, whose name and @ come before them.
                int open = openingParenthesis(masked, position - 1);
                if (open < 0) {
                    break;
                }
                nameEnd = afterLastCode(masked, open);
            }
            int nameStart = qualifiedNameStart(masked, nameEnd);
            if (nameStart == nameEnd) {
                break;
            }
            int beforeName = afterLastCode(masked, nameStart);
            if (beforeName > 0 && masked.charAt(beforeName - 1) == '@') {
                position = beforeName - 1;
                continue;
            }
            String word = masked.substring(nameStart, nameEnd).strip();
            if (nameEnd != position) {
                // Arguments that belong to no annotation, e.g. those of a method call before a local type, end the modifiers.
                break;
            }
            if ("sealed".equals(word) && masked.startsWith("non-", nameStart - "non-".length())) {
                word = "non-sealed";
                nameStart -= "non-".length();
            }
            if (!TYPE_MODIFIERS.contains(word)) {
                break;
            }
            modifiers.addFirst(word);
            position = nameStart;
        }
        return modifiers.isEmpty() ? "" : String.join(" ", modifiers) + " ";
    }

    /**
     * @return the start of the name that ends at the offset, also a qualified one whose parts whitespace or comments separate from the dots, e.g.
     *         {@code java.lang . Deprecated}; the offset itself if no name ends there
     */
    private static int qualifiedNameStart(String masked, int end) {
        int start = end;
        while (start > 0 && Character.isJavaIdentifierPart(masked.charAt(start - 1))) {
            start--;
        }
        while (start < end) {
            int beforeName = afterLastCode(masked, start);
            if (beforeName == 0 || masked.charAt(beforeName - 1) != '.') {
                return start;
            }
            int partEnd = afterLastCode(masked, beforeName - 1);
            int partStart = partEnd;
            while (partStart > 0 && Character.isJavaIdentifierPart(masked.charAt(partStart - 1))) {
                partStart--;
            }
            if (partStart == partEnd) {
                return start;
            }
            start = partStart;
        }
        return start;
    }

    /** @return the offset after the last character before the offset that is no whitespace; 0 if there is none */
    private static int afterLastCode(String masked, int offset) {
        int position = offset;
        while (position > 0 && Character.isWhitespace(masked.charAt(position - 1))) {
            position--;
        }
        return position;
    }

    /** @return the offset of the parenthesis that the one at the offset closes; -1 if there is none */
    private static int openingParenthesis(String masked, int closing) {
        int depth = 0;
        for (int index = closing; index >= 0; index--) {
            char character = masked.charAt(index);
            if (character == ')') {
                depth++;
            }
            else if (character == '(' && --depth == 0) {
                return index;
            }
        }
        return -1;
    }
}
