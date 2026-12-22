package de.tum.cit.aet.artemis.sandbox.util;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * The types the single-type imports and the single-static imports of a file may give a simple name. A single-static import may import a member type, e.g.
 * {@code import static example.Markers.Test}, which binds the simple name as well, but also a field or a method, which does not.
 *
 * @param types         the type of each simple name; a single-type import comes before a static one, which then imports no type of the name
 * @param staticMembers the members of each simple name that only single-static imports import, e.g. {@code example.Markers.Test}, in the order of the source
 */
record ImportedTypes(Map<String, String> types, Map<String, Set<String>> staticMembers) {

    /** A single-type import such as {@code import example.Test;}, whose first group is the type. */
    private static final Pattern SINGLE_NON_STATIC_IMPORT = Pattern.compile("(?<![\\p{javaJavaIdentifierPart}.])import\\s++(" + AresPolicyAnnotations.QUALIFIED_NAME + ")\\s*+;");

    /** A single-static import such as {@code import static example.Markers.Test;}, whose first group is the imported member. */
    private static final Pattern SINGLE_STATIC_IMPORT = Pattern
            .compile("(?<![\\p{javaJavaIdentifierPart}.])import\\s++static\\s++(" + AresPolicyAnnotations.QUALIFIED_NAME + ")\\s*+;");

    private static final Pattern WHITESPACE = Pattern.compile("\\s++");

    /**
     * @param masked the masked content of a Java file
     * @return what its single-type imports and single-static imports import
     */
    static ImportedTypes of(String masked) {
        Map<String, String> types = new HashMap<>();
        importedNames(SINGLE_NON_STATIC_IMPORT, masked).forEach(type -> types.putIfAbsent(simpleNameOf(type), type));
        Map<String, Set<String>> staticMembers = new HashMap<>();
        for (String member : importedNames(SINGLE_STATIC_IMPORT, masked)) {
            String simpleName = simpleNameOf(member);
            if (!types.containsKey(simpleName)) {
                staticMembers.computeIfAbsent(simpleName, _ -> new LinkedHashSet<>()).add(member);
            }
        }
        staticMembers.forEach((simpleName, members) -> types.put(simpleName, members.iterator().next()));
        return new ImportedTypes(types, staticMembers);
    }

    /** @return the type the imports give the simple name, if a static one imports a type; null if none imports the name */
    @Nullable
    String get(String simpleName) {
        return types.get(simpleName);
    }

    /** @return whether only single-static imports import the simple name, so that it may name a field or a method instead of a type */
    boolean isStatic(String simpleName) {
        return staticMembers.containsKey(simpleName);
    }

    /** @return what the imports give the imported simple name, as {@link AresTestCases.TestSignature#importMarkedText()} marks it */
    String marked(String simpleName) {
        Set<String> members = staticMembers.get(simpleName);
        return members == null ? types.get(simpleName) : AresTestCases.STATIC_MARK + String.join(AresTestCases.STATIC_SEPARATOR, members);
    }

    /**
     * @param importPattern the pattern of one kind of import, whose first group is the imported name
     * @param masked        the masked content of a Java file
     * @return the names its imports of that kind import, in the order of the source and without the whitespace Java allows around their dots
     */
    private static List<String> importedNames(Pattern importPattern, String masked) {
        return importPattern.matcher(masked).results().map(imported -> WHITESPACE.matcher(imported.group(1)).replaceAll("")).toList();
    }

    private static String simpleNameOf(String qualifiedName) {
        return qualifiedName.substring(qualifiedName.lastIndexOf('.') + 1);
    }
}
