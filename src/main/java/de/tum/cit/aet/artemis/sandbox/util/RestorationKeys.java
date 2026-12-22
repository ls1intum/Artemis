package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The keys by which the annotation of a test method is restored when the sandbox is switched on again, see {@link TestRepositoryFiles#methodSignatures}: a
 * test method keeps the state of its annotation across spellings of its parameter types, while a method with other parameter types is another method.
 */
final class RestorationKeys {

    /** Marks a static wildcard import in the list of wildcard imports, see {@link AresPolicyAnnotations#allWildcardImports}. */
    private static final String STATIC = "static ";

    /** An identifier of Java. */
    private static final String IDENTIFIER = "\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+";

    /**
     * A parameter type in the import-marked text of a signature, see {@link AresTestCases.TestSignature#importMarkedText()}: either one that a single-type
     * import resolves, e.g. {@code !Outer=a.Outer!.Inner}, with its simple name, the import and the rest of the name as the groups {@code simple},
     * {@code imported} and {@code importRest}, and the marks of a bound in the header of a top-level type and of a static import as {@code importHeader} and
     * {@code static}, or a name that the file does not resolve, see {@link AresTestCases#UNRESOLVED_TYPE}, with its first name and
     * the rest of a qualified name, e.g. {@code .Inner} in {@code ?a.Inner}, as the groups {@code first} and {@code rest}.
     */
    private static final Pattern TYPE_NAME = Pattern.compile("!(?<importHeader>\\" + AresTestCases.HEADER_TYPE + ")?(?<simple>" + IDENTIFIER + ")=(?<static>"
            + AresTestCases.STATIC_MARK + ")?(?<imported>[^!]++)!(?<importRest>(?:\\." + IDENTIFIER + ")*+)|\\?(?<header>\\" + AresTestCases.HEADER_TYPE + ")?(?<first>"
            + IDENTIFIER + ")(?<rest>(?:\\." + IDENTIFIER + ")++)?");

    /** A qualified name in the canonical text of a signature, e.g. {@code de.example.First.Value}. */
    private static final Pattern QUALIFIED_NAME = Pattern.compile("(?<![\\p{javaJavaIdentifierPart}.?])" + IDENTIFIER + "(?:\\." + IDENTIFIER + ")++");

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

        /**
         * @param qualifiedType a type of the repository, e.g. {@code de.example.First}
         * @return the qualified name of its member type with the name, also one it inherits, named by the type that declares it, e.g.
         *         {@code de.example.Root.Value} for {@code First.Value}; empty if the type is no top-level type of the repository or has no such member type
         */
        Optional<String> memberOf(String qualifiedType, String simpleName);

        /**
         * @param qualifiedType a top-level type of the repository, e.g. {@code helpers.Imports}
         * @return the qualified names of the member types of the name that a static import of the type provides to the class, see
         *         {@link AresTestInheritance.MemberTypes#staticallyImported}; empty if they are unknown
         */
        Optional<Set<String>> staticallyImported(String qualifiedType, String simpleName);

        /**
         * @param qualifiedType a top-level type of the repository, e.g. {@code helpers.Imports}
         * @return the qualified names of the member types of the name that an import on demand of the type provides to the class, see
         *         {@link AresTestInheritance.MemberTypes#importedOnDemand}; empty if they are unknown
         */
        Optional<Set<String>> importedOnDemand(String qualifiedType, String simpleName);

        /**
         * @param qualifiedType a top-level type of the repository
         * @return whether it is known which member type of the name it has: it declares one itself, or its member types are known, see
         *         {@link AresTestInheritance.MemberTypes#knowsMember}
         */
        boolean knowsMember(String qualifiedType, String simpleName);

        /**
         * @param qualifiedTypes top-level types of the repository, or member types of them
         * @return a fingerprint of their supertypes as far as the repository shows them, or of the declarations of the member types, see
         *         {@link AresTestInheritance.MemberTypes#ancestry}
         */
        String ancestry(Collection<String> qualifiedTypes);

        /** @return the qualified name of the class whose body the names are resolved in */
        String enclosingType();

        /** @return whether the qualified name names a top-level type of the repository, e.g. {@code de.example.First} */
        boolean isTopLevelType(String qualifiedName);
    }

    /**
     * Names each member type of a type of the repository that a qualified name in the text reaches, also one written with its package, e.g.
     * {@code de.example.First.Value}, by the type that declares it, e.g. {@code de.example.Root.Value}, see {@link #membersThrough}.
     */
    private static String throughDeclaringTypes(String text, RepositoryNames names, Set<String> unknownMembers) {
        StringBuilder canonical = new StringBuilder();
        Matcher qualified = QUALIFIED_NAME.matcher(text);
        while (qualified.find()) {
            String name = qualified.group();
            String replacement = name;
            // The longest start of the name that is a top-level type of the repository or a type of the JDK; what follows it are member types.
            for (int dot = name.lastIndexOf('.'); dot > 0; dot = name.lastIndexOf('.', dot - 1)) {
                if (names.isTopLevelType(name.substring(0, dot)) || JdkTypes.isType(name.substring(0, dot))) {
                    replacement = membersThrough(name.substring(0, dot), name.substring(dot), names, unknownMembers);
                    break;
                }
            }
            qualified.appendReplacement(canonical, Matcher.quoteReplacement(replacement));
        }
        qualified.appendTail(canonical);
        return canonical.toString();
    }

    /**
     * Resolves the member types that a qualified name names through a type of the repository, e.g. {@code de.example.Root.Value} for {@code Value} through
     * {@code de.example.First}, which inherits it from {@code Root}, so that the name is the same however the member type is reached.
     *
     * @param qualifiedType  the type the name starts with
     * @param rest           the rest of the name, e.g. {@code .Value}; empty for none
     * @param unknownMembers collects the types whose member type of the name is unknown, which the name is then marked for
     */
    private static String membersThrough(String qualifiedType, String rest, RepositoryNames names, Set<String> unknownMembers) {
        if (rest.isEmpty()) {
            return qualifiedType;
        }
        int next = rest.indexOf('.', 1);
        String member = next < 0 ? rest.substring(1) : rest.substring(1, next);
        String after = next < 0 ? "" : rest.substring(next);
        if (!names.isTopLevelType(qualifiedType)) {
            // A member type of the JDK is named by the type that declares it, e.g. java.util.Map.Entry also through java.util.HashMap; one of a library stays as
            // written, like its fully qualified name.
            return JdkTypes.isType(qualifiedType) ? JdkTypes.memberType(qualifiedType, member).map(qualifiedMember -> qualifiedMember + after).orElse(qualifiedType + rest)
                    : qualifiedType + rest;
        }
        // A type whose member types are unknown, e.g. one that extends a type of a library, may reach another member type than the same name did before, so
        // the name is marked as unresolved, which keeps it apart from the name of a known member type.
        if (!names.knowsMember(qualifiedType, member)) {
            unknownMembers.add(qualifiedType);
            return AresTestCases.UNRESOLVED_TYPE + qualifiedType + rest;
        }
        // A member type of a member type is not read, so the rest after it stays as it is written; what it means depends on the declaration of the member type
        // and the types nested in it, e.g. on the superclass of Outer for Holder.Outer.Value, so the name is the same only through the same declarations.
        return names.memberOf(qualifiedType, member).map(qualifiedMember -> {
            if (!after.isEmpty()) {
                unknownMembers.add(qualifiedMember);
            }
            return qualifiedMember + after;
        }).orElse(qualifiedType + rest);
    }

    /**
     * @return the text of the signature in a canonical form, by which a method is identified across spellings of its parameter types: a simple name the file
     *         does not resolve itself is qualified where a top-level type of the package of the file, or else {@code java.lang} or a wildcard import of a JDK
     *         package, provides it, e.g. {@code check(java.lang.String)} for {@code check(?String)} and {@code check(java.lang.String)}, which stays apart from
     *         a type {@code String} of the default package, {@code sorts(java.util.Date)} for {@code sorts(?Date)} with {@code import java.util.*;} and
     *         {@code sorts(java.util.Date)}, and {@code sorts(de.example.Payload)} for {@code sorts(?Payload)} with a type {@code de.example.Payload}.
     *         Types of other packages keep their package, e.g. {@code java.sql.Date}. A simple name of a member type in scope, also one that shadows a
     *         single-type import, and the first name of a qualified name such as {@code SortingTest.Payload}, are qualified with the type that declares the
     *         member type, e.g. {@code sorts(de.example.First.Value)}, so it stays apart from the type it shadows and from a member type of the same name of
     *         another superclass; where that type is unknown, the name keeps its mark, e.g. {@code ?Value}. If such a name may name a type of a wildcard import, whose
     *         types are
     *         unknown, the text ends with the wildcard imports, e.g. {@code sorts(?Date) with example.*}, so the same text with {@code import other.*;}
     *         is another method. The first name of a qualified name that names a package, but that a member type in scope may have, makes the text end
     *         with that name, e.g. {@code sorts(java.util.Date) shadowing java by ?java}, after the supertypes of the class if that member type is unknown.
     *
     * @param signature the signature of a test method
     * @param names     how the repository resolves simple names where the method is declared
     */
    static String of(AresTestCases.TestSignature signature, RepositoryNames names) {
        Canonicalization canonicalization = new Canonicalization(signature, names);
        StringBuilder canonical = new StringBuilder();
        Matcher type = TYPE_NAME.matcher(signature.importMarkedText());
        while (type.find()) {
            String replacement = type.group("simple") != null ? canonicalization.importedType(type) : canonicalization.firstNameType(type);
            type.appendReplacement(canonical, Matcher.quoteReplacement(replacement));
        }
        type.appendTail(canonical);
        return canonicalization.withSuffixes(throughDeclaringTypes(canonical.toString(), names, canonicalization.unknownMembers));
    }

    /**
     * What the canonical form of one signature collects while its type names are replaced: whether a name stays unknown, the simple names that a single-type
     * import marks, and the types whose member types are unknown.
     */
    private static final class Canonicalization {

        /**
         * Resolves a simple type name through {@code java.lang} and the wildcard imports, as the compiler does if no single-type import, no member type in scope
         * and no type of the package has the name: a package of the JDK provides its public types, and a static import of a type of the JDK or of the repository
         * its static member types, also inherited ones, named by the type that declares them.
         *
         * @param unknownMembers collects a type of the repository whose member types a static import provides but are unknown
         * @return the only type of the name; empty if an import provides types that are unknown, e.g. a package of a library, or if no type or several have the
         *         name
         */
        private static Optional<String> throughImports(String simpleName, List<String> wildcardImports, RepositoryNames names, Set<String> unknownMembers) {
            Optional<String> resolved = throughImportsOnce(simpleName, wildcardImports, names, unknownMembers);
            if (resolved.isEmpty()) {
                // The name stays unresolved, so it is the same only through the same supertypes of every type of the repository whose members a wildcard import
                // provides, also of one that provided a candidate before another import left the name open.
                wildcardImports.stream().map(imported -> imported.startsWith(STATIC) ? imported.substring(STATIC.length()) : imported)
                        .map(imported -> declarationOf(imported, names)).flatMap(Optional::stream).forEach(unknownMembers::add);
            }
            return resolved;
        }

        private static Optional<String> throughImportsOnce(String simpleName, List<String> wildcardImports, RepositoryNames names, Set<String> unknownMembers) {
            Set<String> candidates = new LinkedHashSet<>();
            JdkTypes.inJavaLang(simpleName).ifPresent(candidates::add);
            for (String imported : wildcardImports) {
                Optional<Set<String>> provided = providedBy(imported, simpleName, names, unknownMembers);
                if (provided.isEmpty()) {
                    return Optional.empty();
                }
                candidates.addAll(provided.get());
            }
            return candidates.size() == 1 ? Optional.of(candidates.iterator().next()) : Optional.empty();
        }

        /**
         * @param imported a wildcard import, e.g. {@code java.util}, {@code java.util.Map} or {@code static de.example.Imports}
         * @return the types of the name that the import provides; empty if they are unknown, e.g. for a package of a library
         */
        private static Optional<Set<String>> providedBy(String imported, String simpleName, RepositoryNames names, Set<String> unknownMembers) {
            boolean staticImport = imported.startsWith(STATIC);
            String name = staticImport ? imported.substring(STATIC.length()) : imported;
            if (!staticImport && JdkTypes.isPackage(name)) {
                return Optional.of(JdkTypes.inPackage(name, simpleName).map(Set::of).orElse(Set.of()));
            }
            // An import on demand of a type provides its member types, a static one only its static member types, e.g. import java.util.Map.*; provides Entry.
            if (names.isTopLevelType(name)) {
                Optional<Set<String>> provided = staticImport ? names.staticallyImported(name, simpleName) : names.importedOnDemand(name, simpleName);
                if (provided.isEmpty()) {
                    // The member types of the type are unknown, so the name is the same only through the same supertypes of that type.
                    unknownMembers.add(name);
                }
                return provided;
            }
            if (JdkTypes.isType(name)) {
                Optional<String> member = staticImport ? JdkTypes.staticMember(name, simpleName) : JdkTypes.publicMember(name, simpleName);
                return Optional.of(member.map(Set::of).orElse(Set.of()));
            }
            return Optional.empty();
        }

        /**
         * @param imported the type a wildcard import names, e.g. {@code helpers.Holder} or {@code helpers.Holder.Outer}
         * @return the declaration of the repository that decides which types the import provides: the top-level type, or for a type nested in one, the member
         *         type of the top-level type around it that the name passes through, whose description covers the types nested in it, e.g.
         *         {@code helpers.Holder.Outer}; empty for a type outside the repository
         */
        private static Optional<String> declarationOf(String imported, RepositoryNames names) {
            if (names.isTopLevelType(imported)) {
                return Optional.of(imported);
            }
            for (int dot = imported.lastIndexOf('.'); dot > 0; dot = imported.lastIndexOf('.', dot - 1)) {
                String enclosing = imported.substring(0, dot);
                if (names.isTopLevelType(enclosing)) {
                    String rest = imported.substring(dot + 1);
                    return Optional.of(enclosing + "." + (rest.indexOf('.') < 0 ? rest : rest.substring(0, rest.indexOf('.'))));
                }
            }
            return Optional.empty();
        }

        private final AresTestCases.TestSignature signature;

        private final RepositoryNames names;

        private boolean unknown;

        private final Set<String> markedImports = new HashSet<>();

        private final Set<String> unknownMembers = new TreeSet<>();

        private Canonicalization(AresTestCases.TestSignature signature, RepositoryNames names) {
            this.signature = signature;
            this.names = names;
        }

        /** @return the canonical form of a simple name that a single-type import marks, which a member type in scope shadows */
        private String importedType(MatchResult type) {
            String simpleName = type.group("simple");
            String rest = type.group("importRest");
            // No member type is in scope in the header of a top-level type.
            boolean header = type.group("importHeader") != null;
            if (!header) {
                markedImports.add(simpleName);
            }
            if (header || !names.isMemberType(simpleName)) {
                return type.group("static") != null ? staticallyImportedType(simpleName, List.of(type.group("imported").split(AresTestCases.STATIC_SEPARATOR)), rest)
                        : membersThrough(type.group("imported"), rest, names, unknownMembers);
            }
            Optional<String> memberType = names.memberType(simpleName);
            if (memberType.isEmpty()) {
                // A member type that the class may inherit from a supertype outside the repository is the same only through the same supertypes.
                unknown = true;
                unknownMembers.add(names.enclosingType());
            }
            return memberType.orElse(AresTestCases.UNRESOLVED_TYPE + simpleName) + rest;
        }

        /**
         * A single-static import gives a name the member type it imports, which shadows a type of the package. If it imports only a field or a method, the name
         * keeps the type it has without the import, e.g. {@code de.example.String} with {@code import static helpers.Names.String;} for a field {@code String}.
         *
         * @param members the members that the single-static imports of the simple name import, e.g. {@code helpers.Names.String}
         * @param rest    the rest of the name, e.g. {@code .Inner}; empty for none
         * @return the canonical form of a simple name that single-static imports import and no member type in scope shadows
         */
        private String staticallyImportedType(String simpleName, List<String> members, String rest) {
            Set<String> provided = new TreeSet<>();
            List<String> undecided = new ArrayList<>();
            for (String member : members) {
                String declaring = member.substring(0, member.length() - simpleName.length() - 1);
                providedBy(STATIC + declaring, simpleName, names, unknownMembers).ifPresentOrElse(provided::addAll, () -> undecided.add(member));
            }
            // The source compiles, so all of its static imports that import a type of the name import the same one.
            if (provided.size() == 1) {
                return membersThrough(provided.iterator().next(), rest, names, unknownMembers);
            }
            Optional<String> withoutImport = names.packageType(simpleName).or(() -> throughImports(simpleName, signature.wildcardImports(), names, unknownMembers));
            if (undecided.isEmpty()) {
                unknown |= withoutImport.isEmpty();
                return withoutImport.map(qualified -> membersThrough(qualified, rest, names, unknownMembers)).orElse(AresTestCases.UNRESOLVED_TYPE + simpleName + rest);
            }
            // Without another type of the name, the import must import the type, e.g. one of a library.
            if (withoutImport.isEmpty() && signature.wildcardImports().isEmpty()) {
                return membersThrough(undecided.getFirst(), rest, names, unknownMembers);
            }
            // Whether the import of a type whose members are unknown imports a type or a field decides which type the name has, so the name is the same only
            // through the same declaration of that type and with the same type it has without the import.
            unknown |= withoutImport.isEmpty();
            undecided.stream().map(member -> declarationOf(member.substring(0, member.length() - simpleName.length() - 1), names)).flatMap(Optional::stream)
                    .forEach(unknownMembers::add);
            return AresTestCases.UNRESOLVED_TYPE + String.join("|", undecided) + "|" + withoutImport.orElse(simpleName) + rest;
        }

        /**
         * A member type in scope shadows a type of the package, which shadows java.lang and the wildcard imports; the first name of a qualified name names a
         * type the same way, e.g. SortingTest in SortingTest.Payload.
         *
         * @return the canonical form of a type name that no import marks
         */
        private String firstNameType(MatchResult type) {
            String firstName = type.group("first");
            String rest = Objects.toString(type.group("rest"), "");
            // A bound in the header of a top-level type has no member type in scope. The simple name of the class itself names the class, which no member
            // type it declares may be named like, also where its supertypes are unknown.
            String enclosingType = names.enclosingType();
            boolean enclosing = firstName.equals(enclosingType.substring(enclosingType.lastIndexOf('.') + 1));
            boolean memberType = !enclosing && type.group("header") == null && names.isMemberType(firstName);
            Optional<String> resolved;
            if (enclosing) {
                resolved = Optional.of(enclosingType);
            }
            else if (memberType) {
                resolved = names.memberType(firstName);
            }
            else {
                resolved = names.packageType(firstName).or(() -> throughImports(firstName, signature.wildcardImports(), names, unknownMembers));
            }
            unknown |= resolved.isEmpty();
            if (memberType && resolved.isEmpty()) {
                unknownMembers.add(names.enclosingType());
            }
            return resolved.map(qualified -> membersThrough(qualified, rest, names, unknownMembers)).orElse(AresTestCases.UNRESOLVED_TYPE + firstName + rest);
        }

        /** @return the text with what tells it apart from the same text of another method: supertypes, wildcard imports and shadowed packages */
        private String withSuffixes(String simpleText) {
            // The first name of a qualified name that names a package, e.g. java in java.util.Date, means a member type of that name if one is in scope.
            // Where that member type is unknown, the class may inherit it from a supertype outside the repository, so it is the same only through the same
            // supertypes.
            List<String> shadowing = signature.importedNames().stream().filter(name -> !markedImports.contains(name) && names.isMemberType(name)).sorted().toList();
            if (shadowing.stream().anyMatch(name -> names.memberType(name).isEmpty())) {
                unknownMembers.add(names.enclosingType());
            }
            StringBuilder text = new StringBuilder(simpleText);
            // A member type reached through a type whose member types are unknown, also the class itself, is the same only through the same supertypes.
            if (!unknownMembers.isEmpty()) {
                text.append(" through ").append(names.ancestry(unknownMembers));
            }
            if (unknown && !signature.wildcardImports().isEmpty()) {
                text.append(" with ").append(signature.wildcardImports().stream().map(imported -> imported + ".*").collect(Collectors.joining(", ")));
            }
            if (!shadowing.isEmpty()) {
                text.append(" shadowing ").append(
                        shadowing.stream().map(name -> name + " by " + names.memberType(name).orElse(AresTestCases.UNRESOLVED_TYPE + name)).collect(Collectors.joining(", ")));
            }
            return text.toString();
        }
    }
}
