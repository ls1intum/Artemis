package de.tum.cit.aet.artemis.sandbox.util;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The keys by which the annotation of a test method is restored when the sandbox is switched on again, see {@link TestRepositoryFiles#methodSignature}: a
 * test method keeps the state of its annotation across spellings of its parameter types, while a method with other parameter types is another method.
 */
final class RestorationKeys {

    /**
     * A name in the text of a signature that the file does not resolve, see {@link AresTestCases#UNRESOLVED_TYPE}: the first group is its first name, the second the rest
     * of a qualified name, e.g. {@code .Inner} in {@code ?a.Inner}, whose first name may name a type or a package.
     */
    private static final Pattern UNRESOLVED_SIMPLE_NAME = Pattern
            .compile("\\?(\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+)((?:\\.\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+)++)?");

    /** The package {@code java.lang} before a type name in the text of a signature, which every file imports implicitly. */
    private static final Pattern JAVA_LANG_QUALIFIER = Pattern.compile("(?<![\\p{javaJavaIdentifierPart}.])java\\.lang\\.(?=\\p{javaJavaIdentifierStart})");

    private RestorationKeys() {
    }

    /**
     * How the repository resolves a simple type name in the body of a test class, beyond what its file says, see {@link #of}.
     */
    interface RepositoryNames {

        /**
         * @return whether a member type in scope of the class may have the name: its own, also a private one, or one it inherits, also an unknown one of a
         *         supertype outside the repository
         */
        boolean isMemberType(String simpleName);

        /**
         * @return the qualified name of the member type in scope of the class with the name, e.g. {@code de.example.First.Value}; empty if there is none,
         *         if several supertypes provide one, or if the member types are unknown
         */
        Optional<String> memberType(String simpleName);

        /** @return the qualified name of the top-level type of the package of the class with the name; empty if there is none */
        Optional<String> packageType(String simpleName);
    }

    /**
     * @return the text of the signature in a canonical form, by which a method is identified across spellings of its parameter types, without the package
     *         {@code java.lang}: a simple name the file does not resolve itself is qualified where a top-level type of the package of the file, or else
     *         {@code java.lang} or a wildcard import of a JDK package, provides it, e.g. {@code check(String)} for {@code check(?String)} and
     *         {@code check(java.lang.String)}, {@code sorts(java.util.Date)} for {@code sorts(?Date)} with {@code import java.util.*;} and
     *         {@code sorts(java.util.Date)}, and {@code sorts(de.example.Payload)} for {@code sorts(?Payload)} with a type {@code de.example.Payload}.
     *         Types of other packages keep their package, e.g. {@code java.sql.Date}. A simple name of a member type in scope is qualified with the type
     *         that declares it, e.g. {@code sorts(de.example.First.Value)}, so it stays apart from the type it shadows and from a member type of the same
     *         name of another superclass; where that type is unknown, the name keeps its mark, e.g. {@code ?Value}. If such a name may name a type of a wildcard import, whose
     *         types are
     *         unknown, the text ends with the wildcard imports, e.g. {@code sorts(?Date) with example.*}, so the same text with {@code import other.*;}
     *         is another method. A name that an import resolves, but that a member type in scope may shadow, makes the text end with that name, e.g.
     *         {@code sorts(java.util.Date) shadowing Date by de.example.Base.Date}, since the parameter may take the member type instead.
     *
     * @param signature the signature of a test method
     * @param names     how the repository resolves simple names where the method is declared
     */
    static String of(AresTestCases.TestSignature signature, RepositoryNames names) {
        boolean unknown = false;
        StringBuilder canonical = new StringBuilder();
        Matcher unresolved = UNRESOLVED_SIMPLE_NAME.matcher(signature.text());
        while (unresolved.find()) {
            String simpleName = unresolved.group(1);
            Optional<String> resolved = Optional.empty();
            if (unresolved.group(2) == null) {
                // A member type in scope shadows a type of the package, which shadows java.lang and the wildcard imports.
                resolved = names.isMemberType(simpleName) ? names.memberType(simpleName)
                        : names.packageType(simpleName).or(() -> JdkTypes.resolve(simpleName, signature.wildcardImports()));
            }
            unknown |= resolved.isEmpty();
            unresolved.appendReplacement(canonical,
                    Matcher.quoteReplacement(resolved.orElse(AresTestCases.UNRESOLVED_TYPE + simpleName) + Objects.toString(unresolved.group(2), "")));
        }
        unresolved.appendTail(canonical);
        String simpleText = JAVA_LANG_QUALIFIER.matcher(canonical).replaceAll("");
        if (unknown && !signature.wildcardImports().isEmpty()) {
            simpleText += " with " + signature.wildcardImports().stream().map(imported -> imported + ".*").collect(Collectors.joining(", "));
        }
        List<String> shadowedImports = signature.importedNames().stream().filter(names::isMemberType)
                .map(name -> name + " by " + names.memberType(name).orElse(AresTestCases.UNRESOLVED_TYPE + name)).sorted().toList();
        return shadowedImports.isEmpty() ? simpleText : simpleText + " shadowing " + String.join(", ", shadowedImports);
    }
}
