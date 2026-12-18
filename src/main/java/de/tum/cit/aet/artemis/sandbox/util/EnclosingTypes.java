package de.tum.cit.aet.artemis.sandbox.util;

/**
 * Tells member types from local and anonymous ones by the braces around an offset of a masked Java source, see {@link AresPolicyAnnotations#mask}.
 */
final class EnclosingTypes {

    private EnclosingTypes() {
    }

    /**
     * @param offset an offset in a type nested in a top-level type
     * @return whether each type around the offset inside the top-level type is a member type, declared in the body of the type around it, and none of them a
     *         local or anonymous type in a method, a lambda or an initializer
     */
    static boolean inMemberTypes(String masked, int[] depth, int offset) {
        int inner = offset;
        for (int level = depth[offset]; level > 1; level--) {
            int brace = enclosingBrace(masked, depth, inner, level - 1);
            if (brace < 0 || !opensTypeBody(masked, brace)) {
                return false;
            }
            inner = brace;
        }
        return true;
    }

    /** @return the offset of the brace before the offset that opens the body it lies in, whose depth outside is the given one; -1 if there is none */
    private static int enclosingBrace(String masked, int[] depth, int offset, int outside) {
        for (int index = offset - 1; index >= 0; index--) {
            if (masked.charAt(index) == '{' && depth[index] == outside) {
                return index;
            }
        }
        return -1;
    }

    /** @return whether the brace opens the body of a type declaration, e.g. {@code class Edges {}}, and not that of a method or an anonymous class */
    private static boolean opensTypeBody(String masked, int brace) {
        int headerStart = brace - 1;
        while (headerStart >= 0 && "{};".indexOf(masked.charAt(headerStart)) < 0) {
            headerStart--;
        }
        return AresPolicyAnnotations.TYPE_DECLARATION.matcher(masked).region(headerStart + 1, brace).find();
    }
}
