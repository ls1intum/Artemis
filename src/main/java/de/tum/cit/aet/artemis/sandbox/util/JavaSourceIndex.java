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

    /** For each simple name looked up, whether a type the source declares shadows it at each offset; computed on the first lookup of the name. */
    private final Map<String, boolean[]> shadowed = new HashMap<>();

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
            switch (masked.charAt(index)) {
                case '(' -> openParentheses[parentheses++] = index;
                case ')' -> {
                    if (parentheses > 0) {
                        closing[openParentheses[--parentheses]] = index;
                    }
                }
                case '{' -> openBraces[braces++] = index;
                case '}' -> {
                    if (braces > 0) {
                        closing[openBraces[--braces]] = index;
                    }
                }
                default -> {
                }
            }
        }
        for (int declaration = 0; declaration < declarations.size(); declaration++) {
            int brace = enclosingBrace[declaration];
            int[] scope = brace < 0 ? new int[] { 0, length } : new int[] { brace + 1, closing[brace] < 0 ? length : closing[brace] };
            scopes.computeIfAbsent(declarations.get(declaration).group(2), _ -> new ArrayList<>()).add(scope);
        }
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
     * @return the packages and types whose members the type-imports-on-demand import, in the order of the imports
     */
    List<String> onDemandImports() {
        return onDemandImports;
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
        return nameScopes != null && offset < length && shadowed.computeIfAbsent(simpleName, _ -> coverage(nameScopes))[offset];
    }

    /**
     * @return for each offset whether it lies in one of the scopes, marked by their starts and ends once each, so that nested scopes are not marked again
     */
    private boolean[] coverage(List<int[]> nameScopes) {
        int[] change = new int[length + 1];
        for (int[] scope : nameScopes) {
            change[scope[0]]++;
            change[scope[1]]--;
        }
        boolean[] covered = new boolean[length];
        int depth = 0;
        for (int index = 0; index < length; index++) {
            depth += change[index];
            covered[index] = depth > 0;
        }
        return covered;
    }
}
