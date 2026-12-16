package de.tum.cit.aet.artemis.sandbox.util;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The keys by which the annotation of a test method is restored when the sandbox is switched on again, see {@link TestRepositoryFiles#methodSignature}: a
 * test method keeps the state of its annotation across spellings of its parameter types, while a method with other parameter types is another method.
 */
final class RestorationKeys {

    /** An identifier of Java. */
    private static final String IDENTIFIER = "\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+";

    /**
     * A parameter type in the import-marked text of a signature, see {@link AresTestCases.TestSignature#importMarkedText()}: either one that a single-type
     * import resolves, e.g. {@code !Date=java.util.Date}, with its simple name and the import as the groups {@code simple} and {@code imported}, or a name that
     * the file does not resolve, see {@link AresTestCases#UNRESOLVED_TYPE}, with its first name and the rest of a qualified name, e.g. {@code .Inner} in
     * {@code ?a.Inner}, as the groups {@code first} and {@code rest}.
     */
    private static final Pattern TYPE_NAME = Pattern.compile(
            "!(?<simple>" + IDENTIFIER + ")=(?<imported>" + IDENTIFIER + "(?:\\." + IDENTIFIER + ")*+)|\\?(?<first>" + IDENTIFIER + ")(?<rest>(?:\\." + IDENTIFIER + ")++)?");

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
     *         Types of other packages keep their package, e.g. {@code java.sql.Date}. A simple name of a member type in scope, also one that shadows a
     *         single-type import, and the first name of a qualified name such as {@code SortingTest.Payload}, are qualified with the type that declares the
     *         member type, e.g. {@code sorts(de.example.First.Value)}, so it stays apart from the type it shadows and from a member type of the same name of
     *         another superclass; where that type is unknown, the name keeps its mark, e.g. {@code ?Value}. If such a name may name a type of a wildcard import, whose
     *         types are
     *         unknown, the text ends with the wildcard imports, e.g. {@code sorts(?Date) with example.*}, so the same text with {@code import other.*;}
     *         is another method. The first name of a qualified name that names a package, but that a member type in scope may have, makes the text end
     *         with that name, e.g. {@code sorts(java.util.Date) shadowing java by ?java}.
     *
     * @param signature the signature of a test method
     * @param names     how the repository resolves simple names where the method is declared
     */
    static String of(AresTestCases.TestSignature signature, RepositoryNames names) {
        boolean unknown = false;
        Set<String> markedImports = new HashSet<>();
        StringBuilder canonical = new StringBuilder();
        Matcher type = TYPE_NAME.matcher(signature.importMarkedText());
        while (type.find()) {
            String replacement;
            if (type.group("simple") != null) {
                // A member type in scope shadows a single-type import.
                String simpleName = type.group("simple");
                markedImports.add(simpleName);
                Optional<String> memberType = names.memberType(simpleName);
                unknown |= names.isMemberType(simpleName) && memberType.isEmpty();
                replacement = names.isMemberType(simpleName) ? memberType.orElse(AresTestCases.UNRESOLVED_TYPE + simpleName) : type.group("imported");
            }
            else {
                // A member type in scope shadows a type of the package, which shadows java.lang and the wildcard imports; the first name of a qualified name
                // names a type the same way, e.g. SortingTest in SortingTest.Payload.
                String firstName = type.group("first");
                String rest = Objects.toString(type.group("rest"), "");
                Optional<String> resolved = names.isMemberType(firstName) ? names.memberType(firstName)
                        : names.packageType(firstName).or(() -> JdkTypes.resolve(firstName, signature.wildcardImports()));
                unknown |= resolved.isEmpty();
                replacement = resolved.orElse(AresTestCases.UNRESOLVED_TYPE + firstName) + rest;
            }
            type.appendReplacement(canonical, Matcher.quoteReplacement(replacement));
        }
        type.appendTail(canonical);
        String simpleText = JAVA_LANG_QUALIFIER.matcher(canonical).replaceAll("");
        if (unknown && !signature.wildcardImports().isEmpty()) {
            simpleText += " with " + signature.wildcardImports().stream().map(imported -> imported + ".*").collect(Collectors.joining(", "));
        }
        // The first name of a qualified name that names a package, e.g. java in java.util.Date, means a member type of that name if one is in scope.
        List<String> shadowedPackages = signature.importedNames().stream().filter(name -> !markedImports.contains(name) && names.isMemberType(name))
                .map(name -> name + " by " + names.memberType(name).orElse(AresTestCases.UNRESOLVED_TYPE + name)).sorted().toList();
        return shadowedPackages.isEmpty() ? simpleText : simpleText + " shadowing " + String.join(", ", shadowedPackages);
    }
}
