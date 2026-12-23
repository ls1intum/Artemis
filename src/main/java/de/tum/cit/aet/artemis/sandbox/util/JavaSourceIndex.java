package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;

/**
 * What a masked Java source imports and declares, and where its brackets close, read once: each use of a simple name and each bracket is then resolved
 * without reading the source again, so a source with very many uses is still read in linear time.
 */
final class JavaSourceIndex {

    private final int length;

    /** The types the single-type imports import, by their simple name, in the order of the imports. */
    private final Map<String, List<String>> importedTypes = new HashMap<>();

    /** The packages and types whose members the type-imports-on-demand import, in the order of the imports. */
    private final List<String> onDemandImports;

    /** The same as {@link #onDemandImports}, to look them up. */
    private final Set<String> importedOnDemand;

    /** For each opening parenthesis or brace the offset of the one that closes it; -1 for every other offset and an unclosed bracket. */
    private final int[] closing;

    /** The scopes of the types the source declares, by their simple name: the body that declares a type, or the whole source for a top-level type. */
    private final Map<String, List<int[]>> scopes = new HashMap<>();

    /**
     * For each simple name looked up, where a type the source declares shadows it: the starts and the ends of the disjoint ranges the scopes cover, sorted;
     * computed on the first lookup of the name and as small as the number of its scopes, so that many names looked up keep little.
     */
    private final Map<String, int[][]> shadowed = new HashMap<>();

    /** For each offset whether a brace there opens the body of a type, see {@link #typeBodyBraces}. */
    private final boolean[] typeBodyBrace;

    private JavaSourceIndex(String masked) {
        length = masked.length();
        for (String imported : AresPolicyAnnotations.singleTypeImports(masked)) {
            importedTypes.computeIfAbsent(imported.substring(imported.lastIndexOf('.') + 1), _ -> new ArrayList<>()).add(imported);
        }
        onDemandImports = AresPolicyAnnotations.wildcardImports(masked);
        importedOnDemand = new HashSet<>(onDemandImports);
        closing = new int[length];
        Arrays.fill(closing, -1);
        List<MatchResult> declarations = AresPolicyAnnotations.TYPE_DECLARATION.matcher(masked).results().toList();
        int[] enclosingBrace = matchBrackets(masked, declarations);
        typeBodyBrace = typeBodyBraces(masked, declarations);
        for (int declaration = 0; declaration < declarations.size(); declaration++) {
            MatchResult declared = declarations.get(declaration);
            scopes.computeIfAbsent(declared.group(2), _ -> new ArrayList<>()).add(scope(enclosingBrace[declaration], declared.start()));
        }
    }

    /**
     * Fills {@link #closing} in one pass over the source.
     *
     * @param declarations the type declarations of the source, in their order
     * @return for each declaration the offset of the innermost brace that is open where it starts, or -1 for a top-level declaration
     */
    private int[] matchBrackets(String masked, List<MatchResult> declarations) {
        int[] enclosingBrace = new int[declarations.size()];
        int[] openParentheses = new int[length];
        int parentheses = 0;
        int[] openBraces = new int[length];
        int braces = 0;
        int next = 0;
        for (int index = 0; index < length; index++) {
            while (next < declarations.size() && declarations.get(next).start() == index) {
                enclosingBrace[next++] = braces > 0 ? openBraces[braces - 1] : -1;
            }
            char character = masked.charAt(index);
            if (character == '(') {
                openParentheses[parentheses++] = index;
            }
            else if (character == '{') {
                openBraces[braces++] = index;
            }
            else if (character == ')' && parentheses > 0) {
                closing[openParentheses[--parentheses]] = index;
            }
            else if (character == '}' && braces > 0) {
                closing[openBraces[--braces]] = index;
            }
        }
        return enclosingBrace;
    }

    /**
     * @param brace       the brace that opens the body a type is declared in, or -1 for a top-level type
     * @param declaration the offset where the declaration of the type starts
     * @return the scope of the type: the whole source for a top-level type, the body that declares it for a member type, and that body from the declaration
     *         on for a local type, which a statement before it does not see (JLS 6.3)
     */
    private int[] scope(int brace, int declaration) {
        if (brace < 0) {
            return new int[] { 0, length };
        }
        int end = closing[brace] < 0 ? length : closing[brace];
        return new int[] { typeBodyBrace[brace] ? brace + 1 : declaration, end };
    }

    /**
     * @param declarations the type declarations of the source, in their order
     * @return for each offset whether a brace there opens the body of a type, so that a type declared in that body is a member type and not a local one.
     *         The body of a type opens before the next declaration; otherwise its header would contain that declaration, which no type that compiles has.
     *         Searching each body only up to the next declaration reads the source once, also one with very many declarations without a body.
     */
    private boolean[] typeBodyBraces(String masked, List<MatchResult> declarations) {
        boolean[] bodyBraces = new boolean[length + 1];
        for (int declaration = 0; declaration < declarations.size(); declaration++) {
            int next = declaration + 1 < declarations.size() ? declarations.get(declaration + 1).start() : length;
            int body = typeBodyBrace(masked, declarations.get(declaration).end(), next);
            if (body >= 0) {
                bodyBraces[body] = true;
            }
        }
        return bodyBraces;
    }

    /**
     * In a type header a brace only occurs within parentheses, as in the annotation argument of {@code implements @A({"note"}) Runnable} or a record
     * component, so the body opens at the first brace outside of them.
     *
     * @param masked the source the index was read from, see {@link #of(String)}
     * @return the offset of the brace that opens the body of a type whose header lies between the offsets, or -1 if none does there
     */
    int typeBodyBrace(String masked, int from, int to) {
        int offset = from;
        while (offset < to) {
            char character = masked.charAt(offset);
            if (character == '{') {
                return offset;
            }
            if (character == '(') {
                int closingParenthesis = closing[offset];
                if (closingParenthesis < 0 || closingParenthesis >= to) {
                    return -1;
                }
                offset = closingParenthesis;
            }
            offset++;
        }
        return -1;
    }

    /**
     * @param masked the source with comments and literals masked, see {@link AresPolicyAnnotations#mask(String)}
     * @return the index of the source
     */
    static JavaSourceIndex of(String masked) {
        return new JavaSourceIndex(masked);
    }

    /**
     * @return the types of the simple name that the single-type imports import, in the order of the imports; empty if none does
     */
    List<String> importedTypes(String simpleName) {
        return importedTypes.getOrDefault(simpleName, List.of());
    }

    /**
     * @return whether a type-import-on-demand imports the members of the package or type, e.g. {@code import de.tum.cit.ase.ares.api.jupiter.*;}
     */
    boolean importsOnDemand(String packageOrType) {
        return importedOnDemand.contains(packageOrType);
    }

    /**
     * Java resolves a simple type name to a single-type import before a type of the own package, and to such a type before a type-import-on-demand
     * (JLS 6.4.1, 7.5). A type that the source itself declares where the name is used comes first, see {@link #isShadowedAt}.
     * <p>
     * A single-static import counts as such an import as well, although it may import a field or a method instead of a member type, which would leave the
     * name to the imports and the package. Whether it is a type is not known here, as the imported type is outside the source. Counting it can only report
     * a class as not supported, while not counting it would read an annotation as the Ares one although it may be another, and so report a sandbox as
     * configured that Ares does not enforce.
     *
     * @param qualifiedName     the fully qualified name of a type
     * @param packageDeclaresIt whether the package of the source declares a type of the same simple name
     * @return whether the simple name of the type refers to it in the source, as far as its imports and its package decide
     */
    boolean simpleNameRefersTo(String qualifiedName, boolean packageDeclaresIt) {
        int dot = qualifiedName.lastIndexOf('.');
        List<String> imported = importedTypes(qualifiedName.substring(dot + 1));
        if (!imported.isEmpty()) {
            return imported.contains(qualifiedName);
        }
        return !packageDeclaresIt && importsOnDemand(qualifiedName.substring(0, dot));
    }

    /**
     * @return the packages and types whose members the type-imports-on-demand import, in the order of the imports
     */
    List<String> onDemandImports() {
        return onDemandImports;
    }

    /**
     * The body of a type is found from its declaration on, so a brace in an annotation argument of its header, as in {@code implements @A({"note"}) Runnable},
     * does not hide the declaration.
     *
     * @param brace the offset of an opening brace
     * @return whether the brace opens the body of a type declaration, e.g. {@code class Edges {}}, and not that of a method, an initializer or an anonymous
     *         class
     */
    boolean opensTypeBody(int brace) {
        return brace >= 0 && brace < length && typeBodyBrace[brace];
    }

    /**
     * @param open the offset of an opening parenthesis or brace
     * @return the offset of the bracket that closes it, or -1 if none does
     */
    int closingBracket(int open) {
        return closing[open];
    }

    /**
     * A type that the source declares itself shadows a type of the same name that an import provides (JLS 6.4.1): a top-level type in the whole source, a
     * member or local type only within the body that declares it. A member type that a class inherits from a supertype is not considered, as the
     * supertypes are not part of the source.
     *
     * @param simpleName the simple name of a type
     * @param offset     where the simple name is used
     * @return whether a type that the source declares shadows the simple name at the offset
     */
    boolean isShadowedAt(String simpleName, int offset) {
        List<int[]> nameScopes = scopes.get(simpleName);
        if (nameScopes == null || offset >= length) {
            return false;
        }
        int[][] ranges = shadowed.computeIfAbsent(simpleName, _ -> coverage(nameScopes));
        // The last range that starts at or before the offset is the only one that can contain it, since the ranges are disjoint.
        int found = Arrays.binarySearch(ranges[0], offset);
        int range = found >= 0 ? found : -found - 2;
        return range >= 0 && offset < ranges[1][range];
    }

    /**
     * @return the starts and the ends (exclusive) of the disjoint ranges that the scopes cover, sorted, with nested and overlapping scopes merged
     */
    private static int[][] coverage(List<int[]> nameScopes) {
        List<int[]> sorted = new ArrayList<>(nameScopes);
        sorted.sort((first, second) -> Integer.compare(first[0], second[0]));
        List<int[]> merged = new ArrayList<>();
        for (int[] scope : sorted) {
            if (scope[0] >= scope[1]) {
                continue;
            }
            int[] last = merged.isEmpty() ? null : merged.getLast();
            if (last != null && scope[0] <= last[1]) {
                last[1] = Math.max(last[1], scope[1]);
            }
            else {
                merged.add(new int[] { scope[0], scope[1] });
            }
        }
        int[][] ranges = new int[2][merged.size()];
        for (int index = 0; index < merged.size(); index++) {
            ranges[0][index] = merged.get(index)[0];
            ranges[1][index] = merged.get(index)[1];
        }
        return ranges;
    }
}
