package de.tum.cit.aet.artemis.sandbox.util;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * The types the single-type imports and the single-static imports of a file may give a simple name. A single-static import may import a member type, e.g.
 * {@code import static example.Markers.Test}, which binds the simple name as well.
 *
 * @param types the type of each simple name; a single-type import comes before a static one
 */
record ImportedTypes(Map<String, String> types) {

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
        importedNames(SINGLE_STATIC_IMPORT, masked).forEach(member -> types.putIfAbsent(simpleNameOf(member), member));
        return new ImportedTypes(types);
    }

    /** @return the type the imports give the simple name, if a static one imports a type; null if none imports the name */
    @Nullable
    String get(String simpleName) {
        return types.get(simpleName);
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
