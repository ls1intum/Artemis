package de.tum.cit.aet.artemis.sandbox.util;

import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.sandbox.domain.UnsupportedReasonType;

/**
 * How test classes inherit test methods from the test classes they extend, as far as the annotations that Ares applies depend on it: which method of a
 * superclass a subclass overrides, and which it runs as its own test.
 */
final class AresTestInheritance {

    /**
     * The most test classes in a row that Artemis follows from a test class to the classes it extends, and the most supertypes in a row whose member types
     * it reads. Test classes extend few others; a longer chain is not one Artemis can tell, see {@link UnsupportedReasonType#TEST_CLASS_HIERARCHY_TOO_DEEP},
     * and following it for every class would take a time that grows with the cube of its length.
     */
    static final int MAX_HIERARCHY_DEPTH = 32;

    private AresTestInheritance() {
    }

    /**
     * The class a type extends, among the types of the repository: like Java, the first candidate that exists wins, so a class of the type's own package
     * takes precedence over one of a wildcard import.
     */
    static Optional<String> superclassOf(AresTestSources.TypeDeclaration type, Set<String> allTypeNames) {
        return type.superclass().stream().filter(allTypeNames::contains).findFirst();
    }

    /**
     * A class whose superclass is a nested class of the repository, e.g. {@code Bridge.Middle}, may inherit tests through it, which Artemis cannot follow,
     * as it reads the supertypes of top-level types only. Like Java, the first candidate of the superclass that exists wins.
     *
     * @param typesByName the top-level types of the repository by their qualified name
     * @param memberTypes the member types of the types of the repository
     * @return the qualified names of the top-level types that extend a nested class of the repository, sorted
     */
    static List<String> extendingNestedClasses(Map<String, AresTestSources.TypeDeclaration> typesByName, MemberTypes memberTypes) {
        List<String> extending = new ArrayList<>();
        for (AresTestSources.TypeDeclaration type : typesByName.values()) {
            type.superclass().stream().filter(candidate -> typesByName.containsKey(candidate) || isNestedType(candidate, typesByName, memberTypes)).findFirst()
                    .filter(superclass -> !typesByName.containsKey(superclass)).ifPresent(_ -> extending.add(type.qualifiedName()));
        }
        extending.sort(null);
        return extending;
    }

    /**
     * @return whether the name names a member type of a top-level type of the repository, e.g. {@code de.example.Bridge.Middle}; also one whose member
     *         types are unknown, which may have it
     */
    private static boolean isNestedType(String qualifiedName, Map<String, AresTestSources.TypeDeclaration> typesByName, MemberTypes memberTypes) {
        for (int dot = qualifiedName.lastIndexOf('.'); dot > 0; dot = qualifiedName.lastIndexOf('.', dot - 1)) {
            String enclosing = qualifiedName.substring(0, dot);
            if (typesByName.containsKey(enclosing)) {
                int end = qualifiedName.indexOf('.', dot + 1);
                String member = qualifiedName.substring(dot + 1, end < 0 ? qualifiedName.length() : end);
                return !memberTypes.knowsMember(enclosing, member) || memberTypes.qualifiedMember(enclosing, member).isPresent();
            }
        }
        return false;
    }

    /**
     * A method annotation that Ares applies to a test the class runs.
     *
     * @param inherited whether the class inherits the test method from another test class instead of declaring it
     */
    record MethodPolicyInEffect(AresPolicyAnnotations.Annotation annotation, boolean inherited) {
    }

    /**
     * Ares applies the annotation of a test method instead of the one of its class, also to the test methods a class inherits from other test classes, because
     * it reads the annotation of the method where it is declared before the one of the class that runs it, unless a class in between overrides the method.
     * An active one in a class whose annotation switches the sandbox off runs that test with the sandbox, and an inherited one keeps the test of the subclass
     * on another policy than its class. Neither the state of the class nor its assignments could show that, so such a class is not supported.
     *
     * @return the method annotations Ares applies to the tests the class runs: its own and those of the test methods it inherits without an override
     */
    static List<MethodPolicyInEffect> methodPoliciesInEffect(AresTestSources.TypeDeclaration testClass, Map<String, AresTestSources.TypeDeclaration> testClassesByName,
            Map<String, AresTestSources.TypeDeclaration> typesByName, MemberTypes memberTypes) {
        Hierarchy hierarchy = Hierarchy.of(testClass, testClassesByName, typesByName, memberTypes);
        SignatureIndex declared = new SignatureIndex();
        List<MethodPolicyInEffect> policies = new ArrayList<>();
        for (int index = 0; index < hierarchy.chain().size(); index++) {
            AresTestSources.TypeDeclaration type = hierarchy.chain().get(index);
            Map<String, List<AresTestCases.TestSignature>> testSignatures = testSignaturesByName(type);
            for (Map.Entry<String, AresPolicyAnnotations.Annotation> methodPolicy : type.methodPolicies().entrySet()) {
                List<AresTestCases.TestSignature> signatures = testSignatures.getOrDefault(methodPolicy.getKey(), List.of());
                if (!isOverridden(type, signatures, hierarchy.chain().subList(0, index), hierarchy.memberTypes(), declared)) {
                    policies.add(new MethodPolicyInEffect(methodPolicy.getValue(), index > 0));
                }
            }
        }
        return policies;
    }

    /**
     * Which test classes run test methods they inherit from other test classes of the repository, i.e. extend them without overriding the methods. Ares
     * applies the annotations of these methods also when a subclass runs them, so changing them changes the policy of the subclass, and the subclass runs
     * them with its class annotation where they have none.
     *
     * @param runBySubclasses the names of the inherited test methods by the qualified name of the class that declares them; a class without such methods is
     *                            left out
     * @param runInherited    the names of the inherited test methods by the qualified name of the test class that runs them; a class without such methods is
     *                            left out
     */
    record Inheritance(Map<String, Set<String>> runBySubclasses, Map<String, Set<String>> runInherited) {
    }

    /**
     * @param testClasses the test classes of the repository, see {@link TestRepositoryFiles#testClasses(List)}
     * @param typesByName the top-level types of the repository by their qualified name
     * @param memberTypes the member types of the types of the repository, read once for the whole analysis
     * @return the test methods inherited without an override, see {@link Inheritance}
     */
    static Inheritance inheritance(List<AresTestSources.TypeDeclaration> testClasses, Map<String, AresTestSources.TypeDeclaration> typesByName, MemberTypes memberTypes) {
        Map<String, AresTestSources.TypeDeclaration> testClassesByName = new HashMap<>();
        testClasses.forEach(testClass -> testClassesByName.put(testClass.qualifiedName(), testClass));
        Map<String, Set<String>> runBySubclasses = new HashMap<>();
        Map<String, Set<String>> runInherited = new HashMap<>();
        SignatureIndex declared = new SignatureIndex();
        for (AresTestSources.TypeDeclaration testClass : testClasses) {
            Hierarchy hierarchy = Hierarchy.of(testClass, testClassesByName, typesByName, memberTypes);
            for (int index = 1; index < hierarchy.chain().size(); index++) {
                AresTestSources.TypeDeclaration type = hierarchy.chain().get(index);
                List<AresTestSources.TypeDeclaration> subclasses = hierarchy.chain().subList(0, index);
                // Each name is checked once, with all test methods that share it, so the work grows with the number of tests, not with its square.
                testSignaturesByName(type).forEach((method, signatures) -> {
                    if (!isOverridden(type, signatures, subclasses, hierarchy.memberTypes(), declared)) {
                        runBySubclasses.computeIfAbsent(type.qualifiedName(), _ -> new HashSet<>()).add(method);
                        runInherited.computeIfAbsent(testClass.qualifiedName(), _ -> new HashSet<>()).add(method);
                    }
                });
            }
        }
        return new Inheritance(runBySubclasses, runInherited);
    }

    /**
     * @return whether the test class extends more test classes in a row than {@link #MAX_HIERARCHY_DEPTH}, so that Artemis cannot tell which tests it
     *         inherits
     */
    static boolean extendsTooManyTestClasses(AresTestSources.TypeDeclaration testClass, Map<String, AresTestSources.TypeDeclaration> testClassesByName,
            Map<String, AresTestSources.TypeDeclaration> typesByName) {
        return testClassChain(testClass, testClassesByName, typesByName, MAX_HIERARCHY_DEPTH + 1).size() > MAX_HIERARCHY_DEPTH;
    }

    /**
     * @param limit the most classes to follow
     * @return the test class first, then the class it extends and so on, as long as they are test classes, up to the limit
     */
    private static List<AresTestSources.TypeDeclaration> testClassChain(AresTestSources.TypeDeclaration testClass, Map<String, AresTestSources.TypeDeclaration> testClassesByName,
            Map<String, AresTestSources.TypeDeclaration> typesByName, int limit) {
        List<AresTestSources.TypeDeclaration> chain = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        Optional<AresTestSources.TypeDeclaration> declaring = Optional.of(testClass);
        // Like Java, the first candidate of the superclass that exists wins, also if it is no test class, which ends the chain of test classes.
        while (declaring.isPresent() && chain.size() < limit && visited.add(declaring.get().qualifiedName())) {
            chain.add(declaring.get());
            declaring = superclassOf(declaring.get(), typesByName.keySet()).map(testClassesByName::get);
        }
        return chain;
    }

    /**
     * A test class with the test classes it extends, at most {@link #MAX_HIERARCHY_DEPTH}; a test class that extends more is not supported, see
     * {@link #extendsTooManyTestClasses}.
     *
     * @param chain       the test class first, then the class it extends and so on, as long as they are test classes
     * @param memberTypes the simple names of the member types in scope in each class of the chain, by its qualified name; empty where unknown
     */
    private record Hierarchy(List<AresTestSources.TypeDeclaration> chain, Map<String, Optional<Set<String>>> memberTypes) {

        static Hierarchy of(AresTestSources.TypeDeclaration testClass, Map<String, AresTestSources.TypeDeclaration> testClassesByName,
                Map<String, AresTestSources.TypeDeclaration> typesByName, MemberTypes repositoryMemberTypes) {
            List<AresTestSources.TypeDeclaration> chain = testClassChain(testClass, testClassesByName, typesByName, MAX_HIERARCHY_DEPTH);
            // A member type shadows an import of the same simple name in the class that declares or inherits it, not in its superclasses.
            Map<String, Optional<Set<String>>> memberTypes = new HashMap<>();
            chain.forEach(type -> memberTypes.put(type.qualifiedName(), repositoryMemberTypes.inScope(type)));
            return new Hierarchy(List.copyOf(chain), memberTypes);
        }
    }

    /**
     * The member types that are in scope in the body of each type of the repository and shadow a single-type import of the same simple name there: its own
     * and those it inherits. Like Java, a type inherits the member types of its direct superclass and superinterfaces that are not private and, if they are
     * package-private, belong to its own package; the first candidate name of a supertype that exists wins. The member types of each type are read once for
     * the whole analysis of the repository, each after those of its supertypes, without recursion, so a long chain of supertypes neither overflows the stack
     * nor is read again for each of its types.
     */
    static final class MemberTypes {

        private final Map<String, AresTestSources.TypeDeclaration> types;

        /** The member types of each type read so far, by its qualified name; empty where unknown. */
        private final Map<String, Optional<Set<InheritedMemberType>>> resolved = new HashMap<>();

        /** The length of the longest chain of supertypes of each type read so far, by its qualified name. */
        private final Map<String, Integer> heights = new HashMap<>();

        /** The simple names of the member types in scope in each type asked for so far, by its qualified name, see {@link #inScope}. */
        private final Map<String, Optional<Set<String>>> namesInScope = new HashMap<>();

        /** The qualified names of the member types in scope in each type asked for so far, by its qualified name, see {@link #qualifiedInScope}. */
        private final Map<String, Optional<Map<String, String>>> qualifiedNamesInScope = new HashMap<>();

        /** The member types in scope in each type asked for so far by their simple names, by the qualified name of the type, see {@link #staticallyImported}. */
        private final Map<String, Optional<Map<String, List<InheritedMemberType>>>> membersByName = new HashMap<>();

        /** The simple names of the member types each type asked for so far declares itself, by its qualified name. */
        private final Map<String, Set<String>> ownMemberNames = new HashMap<>();

        /** The member types each top-level type declares, by their simple names, see {@link #memberTypeOf}. */
        private final Map<String, Map<String, AresTestSources.MemberType>> memberTypesByName = new HashMap<>();

        /** The fingerprints of the ancestries asked for, by the sorted names they describe, see {@link #ancestry}. */
        private final Map<String, String> ancestries = new HashMap<>();

        /**
         * @param types the top-level types of the repository, by their qualified names
         */
        MemberTypes(Map<String, AresTestSources.TypeDeclaration> types) {
            this.types = types;
        }

        /**
         * @param type a top-level type of the repository
         * @return the simple names of the member types in scope in its body; empty if the type extends or implements a type outside the repository, e.g. of a
         *         library, whose member types are unknown, if its supertypes form a cycle, or if a chain of its supertypes is longer than
         *         {@link #MAX_HIERARCHY_DEPTH}
         */
        Optional<Set<String>> inScope(AresTestSources.TypeDeclaration type) {
            if (!namesInScope.containsKey(type.qualifiedName())) {
                namesInScope.put(type.qualifiedName(),
                        resolve(type).map(memberTypes -> memberTypes.stream().map(InheritedMemberType::simpleName).collect(Collectors.toUnmodifiableSet())));
            }
            return namesInScope.get(type.qualifiedName());
        }

        /**
         * @param type a top-level type of the repository
         * @return for the simple name of each member type in scope in its body the qualified name of the type it names, e.g. {@code de.example.First.Value}:
         *         its own member type, which hides an inherited one of the same name, or the only one it inherits of that name; none for a name that
         *         several supertypes provide; empty where the member types are unknown, see {@link #inScope}
         */
        Optional<Map<String, String>> qualifiedInScope(AresTestSources.TypeDeclaration type) {
            // Restoring the keys of a class asks for its member types once for each of its annotated methods, so they are read once per type.
            if (!qualifiedNamesInScope.containsKey(type.qualifiedName())) {
                qualifiedNamesInScope.put(type.qualifiedName(), readQualifiedInScope(type));
            }
            return qualifiedNamesInScope.get(type.qualifiedName());
        }

        private Optional<Map<String, String>> readQualifiedInScope(AresTestSources.TypeDeclaration type) {
            return resolve(type).map(memberTypes -> {
                Map<String, Set<String>> declaringTypes = new HashMap<>();
                memberTypes.forEach(memberType -> declaringTypes.computeIfAbsent(memberType.simpleName(), _ -> new HashSet<>()).add(memberType.declaringType()));
                Map<String, String> qualified = new HashMap<>();
                declaringTypes.forEach((simpleName, declaring) -> {
                    if (declaring.contains(type.qualifiedName())) {
                        qualified.put(simpleName, type.qualifiedName() + "." + simpleName);
                    }
                    else if (declaring.size() == 1) {
                        qualified.put(simpleName, declaring.iterator().next() + "." + simpleName);
                    }
                });
                return Map.copyOf(qualified);
            });
        }

        /**
         * @param qualifiedType a type, e.g. {@code de.example.First}
         * @return the qualified name of its member type with the name: the one it declares itself, also where the member types of a supertype are unknown,
         *         or else the one in scope, see {@link #qualifiedInScope}; empty if the type is no top-level type of the repository or has no such member type
         */
        Optional<String> qualifiedMember(String qualifiedType, String simpleName) {
            AresTestSources.TypeDeclaration type = types.get(qualifiedType);
            if (type == null) {
                return Optional.empty();
            }
            // A member type the type declares itself hides any it inherits, so it is known also where the member types of a supertype are not.
            if (declaresMember(type, simpleName)) {
                return Optional.of(qualifiedType + "." + simpleName);
            }
            return qualifiedInScope(type).map(members -> members.get(simpleName));
        }

        /**
         * @param qualifiedType a top-level type of the repository
         * @return whether it is known which member type of the name the type has: one it declares itself hides any it inherits; otherwise its member types
         *         must be known, see {@link #inScope}
         */
        boolean knowsMember(String qualifiedType, String simpleName) {
            AresTestSources.TypeDeclaration type = types.get(qualifiedType);
            return type != null && (ownMemberNamesOf(type).contains(simpleName) || resolve(type).isPresent());
        }

        /**
         * @param type a top-level type of the repository
         * @return whether the type declares a member type of the name itself
         */
        boolean declaresMember(AresTestSources.TypeDeclaration type, String simpleName) {
            return ownMemberNamesOf(type).contains(simpleName);
        }

        private Set<String> ownMemberNamesOf(AresTestSources.TypeDeclaration type) {
            return ownMemberNames.computeIfAbsent(type.qualifiedName(),
                    _ -> type.memberTypes().stream().map(AresTestSources.MemberType::simpleName).collect(Collectors.toUnmodifiableSet()));
        }

        /**
         * Describes the supertypes of a type as far as the repository shows them, e.g.
         * {@code de.example.First(de.example.Root){Value public static};de.example.Imports(de.example.First,?example.Library){};de.example.Root(){}}: each type of the
         * repository that the type reaches through its supertypes, once and sorted by name, with its supertypes, each other one by the names it may have, marked
         * as unknown, and with the member types it declares, each with its access and whether it is static. Where the member types of a type are unknown, the same description
         * means the same known
         * supertypes, so a member type reached through the
         * type is the same as far as the repository shows. Each type is described once, so a hierarchy whose supertypes share ancestors, e.g. through
         * interfaces that extend the same interfaces, stays as small as the number of its types.
         * <p>
         * The description of several types is one, in which each declaration they reach is described once, also where they share it, and only its
         * fingerprint is kept and returned, which is computed once for the same types. So a key that reaches a large hierarchy, also many keys of the same
         * class that reach the same one, stays small.
         *
         * @param qualifiedTypes top-level types of the repository, or member types of them, e.g. {@code de.example.Root.Outer}, each of which is described by
         *                           its declaration and the types nested in it, see {@link AresTestSources.MemberType#binding()}
         * @return the SHA-256 fingerprint of the description, in hexadecimal
         */
        String ancestry(Collection<String> qualifiedTypes) {
            List<String> roots = qualifiedTypes.stream().distinct().sorted().toList();
            return ancestries.computeIfAbsent(String.join(",", roots), _ -> fingerprint(roots + "=" + describe(roots)));
        }

        /** @return the description of the types, see {@link #ancestry} */
        private String describe(Collection<String> qualifiedTypes) {
            // Each type and member type is described once, also where many of the others depend on it, e.g. a shared supertype.
            Map<String, String> described = new TreeMap<>();
            Deque<String> pending = new ArrayDeque<>(qualifiedTypes);
            while (!pending.isEmpty()) {
                described.computeIfAbsent(pending.pop(), name -> describeDeclaration(name, pending));
            }
            return described.entrySet().stream().map(entry -> entry.getKey() + entry.getValue()).collect(Collectors.joining(";"));
        }

        private static String fingerprint(String description) {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(description.getBytes(StandardCharsets.UTF_8)));
            }
            catch (NoSuchAlgorithmException e) {
                // Every Java platform has SHA-256 (Java SE MessageDigest).
                throw new IllegalStateException(e);
            }
        }

        /**
         * Describes a top-level type of the repository by its supertypes and the member types it declares, or a member type by its declaration and the types
         * nested in it, see {@link AresTestSources.MemberType#binding()}, and adds the declarations of the repository the description depends on.
         *
         * @param pending the declarations still to describe; the ones this one depends on are added
         */
        private String describeDeclaration(String name, Deque<String> pending) {
            AresTestSources.TypeDeclaration type = types.get(name);
            if (type == null) {
                Optional<AresTestSources.MemberType> memberType = memberTypeOf(name);
                if (memberType.isEmpty()) {
                    return String.valueOf(AresTestCases.UNRESOLVED_TYPE);
                }
                // Each supertype is described by the names it may have, so that another import of it changes the description, e.g. b.Base instead of a.Base
                // outside the repository, or p.Types.Group.Right.Base instead of p.Types.Group.Left.Base, which both depend on the same declaration p.Types.Group.
                List<String> supertypes = new ArrayList<>();
                for (List<String> candidates : memberType.get().supertypes()) {
                    Optional<String> dependency = dependency(candidates);
                    dependency.ifPresent(pending::push);
                    supertypes.add((dependency.isPresent() ? "" : String.valueOf(AresTestCases.UNRESOLVED_TYPE)) + String.join("|", candidates));
                }
                return "{" + memberType.get().binding() + "}" + (supertypes.isEmpty() ? "" : "(" + String.join(",", supertypes) + ")");
            }
            List<String> supertypes = new ArrayList<>();
            for (List<String> candidates : type.supertypes()) {
                Optional<String> inRepository = candidates.stream().filter(types::containsKey).findFirst();
                // A nested supertype, e.g. Holder.Marker, may inherit member types as well.
                inRepository.or(() -> dependency(candidates)).ifPresent(pending::push);
                supertypes.add(inRepository.orElse(AresTestCases.UNRESOLVED_TYPE + String.join("|", candidates)));
            }
            // The member types the type declares decide which one a name means, also where those of a supertype are unknown, and so do their declarations,
            // e.g. the supertypes of a member type through which a name reaches another member type, which are described as declarations of their own.
            type.memberTypes().forEach(memberType -> pending.push(name + "." + memberType.simpleName()));
            String memberTypes = type.memberTypes().stream().map(AresTestInheritance::describe).sorted().collect(Collectors.joining(","));
            return "(" + String.join(",", supertypes) + "){" + memberTypes + "}";
        }

        /**
         * @param candidates the qualified names a supertype named in the declaration of a member type may have
         * @return the declaration of the repository it depends on: the first candidate that is a top-level type, or the member type of the innermost
         *         top-level type around it that the name passes through, named by the type that declares it, also an inherited one, e.g.
         *         {@code de.example.FirstParent.Base} for {@code de.example.Holder.Base} or {@code de.example.Holder.Base.Inner}, or else that top-level type,
         *         whose supertypes decide which member type the name means; empty for a type outside the repository
         */
        private Optional<String> dependency(List<String> candidates) {
            for (String candidate : candidates) {
                if (types.containsKey(candidate)) {
                    return Optional.of(candidate);
                }
                // The innermost top-level type around the name, also several levels out, e.g. de.example.Base for de.example.Base.Middle.Inner, whose member
                // type on the way, Middle, declares the types nested in it.
                int dot = innermostTopLevelTypeEnd(candidate);
                if (dot > 0) {
                    String enclosing = candidate.substring(0, dot);
                    String rest = candidate.substring(dot + 1);
                    String member = rest.indexOf('.') < 0 ? rest : rest.substring(0, rest.indexOf('.'));
                    if (!knowsMember(enclosing, member)) {
                        return Optional.of(enclosing);
                    }
                    Optional<String> declared = qualifiedMember(enclosing, member);
                    if (declared.isPresent()) {
                        return declared;
                    }
                }
            }
            return Optional.empty();
        }

        /** @return the offset of the dot after the innermost top-level type of the repository that the qualified name starts with; -1 if there is none */
        private int innermostTopLevelTypeEnd(String qualifiedName) {
            int dot = qualifiedName.lastIndexOf('.');
            while (dot > 0 && !types.containsKey(qualifiedName.substring(0, dot))) {
                dot = qualifiedName.lastIndexOf('.', dot - 1);
            }
            return dot;
        }

        /** @return the member type of a top-level type of the repository with the name, e.g. {@code de.example.Root.Outer}; empty if there is none */
        private Optional<AresTestSources.MemberType> memberTypeOf(String qualifiedName) {
            int dot = qualifiedName.lastIndexOf('.');
            AresTestSources.TypeDeclaration enclosing = dot < 0 ? null : types.get(qualifiedName.substring(0, dot));
            if (enclosing == null) {
                return Optional.empty();
            }
            // The member types of a type are indexed by name once, since a description may ask for each of very many of them.
            Map<String, AresTestSources.MemberType> byName = memberTypesByName.computeIfAbsent(enclosing.qualifiedName(), _ -> {
                Map<String, AresTestSources.MemberType> indexed = new HashMap<>();
                enclosing.memberTypes().forEach(memberType -> indexed.putIfAbsent(memberType.simpleName(), memberType));
                return indexed;
            });
            return Optional.ofNullable(byName.get(qualifiedName.substring(dot + 1)));
        }

        /**
         * The member types of the name that a static import of the type provides to a file of the package, as Java does (JLS 7.5.4): its own member type, which
         * hides an inherited one, or else those it inherits, if they are static and accessible there, i.e. public or of the same package and not private.
         *
         * @param qualifiedType    a top-level type of the repository, e.g. {@code de.example.Imports}
         * @param importingPackage the package of the file with the static import
         * @return the qualified names of the member types, named by the types that declare them, e.g. {@code de.example.Root.Value}; several if the import
         *         is ambiguous; empty if the type is no top-level type of the repository or its member types are unknown
         */
        Optional<Set<String>> staticallyImported(String qualifiedType, String simpleName, String importingPackage) {
            return importedOnDemand(qualifiedType, simpleName, importingPackage, true);
        }

        /**
         * The member types of the name that an import on demand of the type, e.g. {@code import de.example.Imports.*;}, provides to a file of the package, as
         * Java does (JLS 7.5.2): like {@link #staticallyImported}, but also those that are not static.
         *
         * @param qualifiedType    a top-level type of the repository
         * @param importingPackage the package of the file with the import
         * @return the qualified names of the member types, named by the types that declare them; several if the import is ambiguous; empty if the type is
         *         no top-level type of the repository or its member types are unknown
         */
        Optional<Set<String>> importedOnDemand(String qualifiedType, String simpleName, String importingPackage) {
            return importedOnDemand(qualifiedType, simpleName, importingPackage, false);
        }

        private Optional<Set<String>> importedOnDemand(String qualifiedType, String simpleName, String importingPackage, boolean staticImport) {
            AresTestSources.TypeDeclaration type = types.get(qualifiedType);
            return Optional.ofNullable(type).flatMap(this::membersByNameOf).map(byName -> {
                List<InheritedMemberType> named = byName.getOrDefault(simpleName, List.of());
                boolean ownType = named.stream().anyMatch(memberType -> memberType.declaringType().equals(qualifiedType));
                return named.stream().filter(memberType -> !ownType || memberType.declaringType().equals(qualifiedType))
                        .filter(memberType -> (!staticImport || memberType.staticType()) && memberType.inheritable()
                                && (memberType.publicType() || memberType.declaringPackage().equals(importingPackage)))
                        .map(memberType -> memberType.declaringType() + "." + simpleName).collect(Collectors.toUnmodifiableSet());
            });
        }

        private Optional<Map<String, List<InheritedMemberType>>> membersByNameOf(AresTestSources.TypeDeclaration type) {
            if (!membersByName.containsKey(type.qualifiedName())) {
                membersByName.put(type.qualifiedName(),
                        resolve(type).map(memberTypes -> Map.copyOf(memberTypes.stream().collect(Collectors.groupingBy(InheritedMemberType::simpleName)))));
            }
            return membersByName.get(type.qualifiedName());
        }

        /**
         * Resolves the type and the supertypes it reaches depth first. Each pending type keeps how far it has read its supertypes, so each edge of the hierarchy
         * is read once, also where a type has very many direct supertypes.
         */
        private Optional<Set<InheritedMemberType>> resolve(AresTestSources.TypeDeclaration start) {
            if (resolved.containsKey(start.qualifiedName())) {
                return resolved.get(start.qualifiedName());
            }
            Deque<PendingType> pending = new ArrayDeque<>();
            Set<String> onPath = new HashSet<>();
            pending.push(new PendingType(start, start.supertypes().iterator()));
            onPath.add(start.qualifiedName());
            while (!pending.isEmpty()) {
                PendingType current = pending.peek();
                String next = nextUnresolvedSupertype(current);
                if (next != null && !onPath.contains(next)) {
                    AresTestSources.TypeDeclaration supertype = types.get(next);
                    pending.push(new PendingType(supertype, supertype.supertypes().iterator()));
                    onPath.add(next);
                    continue;
                }
                // A supertype on the path is a cycle, whose member types are unknown.
                resolved.put(current.type().qualifiedName(), next != null ? Optional.empty() : combine(current.type()));
                pending.pop();
                onPath.remove(current.type().qualifiedName());
            }
            return resolved.get(start.qualifiedName());
        }

        /**
         * Reads the supertypes of a pending type on to the next one of the repository that is not resolved yet.
         *
         * @return its qualified name; null if every supertype is read
         */
        private @Nullable String nextUnresolvedSupertype(PendingType current) {
            while (current.supertypes().hasNext()) {
                Optional<String> supertype = current.supertypes().next().stream().filter(types::containsKey).findFirst();
                if (supertype.isPresent() && !resolved.containsKey(supertype.get())) {
                    return supertype.get();
                }
            }
            return null;
        }

        /**
         * @param type a type whose supertypes in the repository are resolved
         * @return its own member types and those it inherits; empty if they are unknown
         */
        private Optional<Set<InheritedMemberType>> combine(AresTestSources.TypeDeclaration type) {
            Set<InheritedMemberType> memberTypes = new HashSet<>();
            Set<String> ownNames = type.memberTypes().stream().map(AresTestSources.MemberType::simpleName).collect(Collectors.toSet());
            type.memberTypes().forEach(memberType -> memberTypes.add(new InheritedMemberType(memberType.simpleName(), type.qualifiedName(), type.packageName(),
                    memberType.visibleInOtherPackages(), !memberType.privateType(), memberType.publicType(), memberType.staticType())));
            int height = 0;
            for (List<String> candidates : type.supertypes()) {
                Optional<String> supertype = candidates.stream().filter(types::containsKey).findFirst();
                Optional<Set<InheritedMemberType>> inherited = supertype.isPresent() ? resolved.get(supertype.get()) : jdkMemberTypes(candidates);
                if (inherited.isEmpty()) {
                    return Optional.empty();
                }
                height = Math.max(height, supertype.map(heights::get).orElse(0) + 1);
                // A private member type is in scope only in the type that declares it, and a member type of the type hides an inherited one of the same name.
                inherited.get().stream()
                        .filter(memberType -> memberType.inheritable() && (memberType.visibleInOtherPackages() || memberType.declaringPackage().equals(type.packageName())))
                        .filter(memberType -> !ownNames.contains(memberType.simpleName())).forEach(memberTypes::add);
            }
            if (height > MAX_HIERARCHY_DEPTH) {
                return Optional.empty();
            }
            heights.put(type.qualifiedName(), height);
            return Optional.of(memberTypes);
        }

        /**
         * The member types of a supertype of the JDK, which reflection reads, e.g. none for {@code java.io.Serializable}. The supertype counts as one of the JDK
         * only if each name it may have is either that type or a type of a package of the JDK that does not exist; a name in the own package or in a package of
         * a library may be another type, whose member types are unknown.
         *
         * @param candidates the qualified names the supertype may have, see {@link AresTestSources.TypeDeclaration#supertypes()}
         * @return its member types; empty if the supertype is no known type of the JDK
         */
        private static Optional<Set<InheritedMemberType>> jdkMemberTypes(List<String> candidates) {
            Optional<String> jdkType = Optional.empty();
            for (String candidate : candidates) {
                if (JdkTypes.isType(candidate)) {
                    if (jdkType.isPresent() && !jdkType.get().equals(candidate)) {
                        return Optional.empty();
                    }
                    jdkType = Optional.of(candidate);
                }
                else if (!JdkTypes.isPackage(candidate.substring(0, Math.max(0, candidate.lastIndexOf('.'))))) {
                    return Optional.empty();
                }
            }
            return jdkType.flatMap(JdkTypes::memberTypes).map(members -> members.stream()
                    .map(member -> new InheritedMemberType(member.simpleName(), member.declaringType(), member.packageName(),
                            Modifier.isPublic(member.modifiers()) || Modifier.isProtected(member.modifiers()), !Modifier.isPrivate(member.modifiers()),
                            Modifier.isPublic(member.modifiers()), Modifier.isStatic(member.modifiers()) || Modifier.isInterface(member.modifiers())))
                    .collect(Collectors.toSet()));
        }
    }

    /**
     * @return the name of a member type with what decides where it is in scope, e.g. {@code Value public static}: its access and whether it is static
     */
    private static String describe(AresTestSources.MemberType memberType) {
        return memberType.simpleName() + " " + accessOf(memberType) + (memberType.staticType() ? " static" : "");
    }

    /** @return the access of a member type as the keyword that declares it, or {@code package} for none */
    private static String accessOf(AresTestSources.MemberType memberType) {
        if (memberType.privateType()) {
            return "private";
        }
        if (memberType.publicType()) {
            return "public";
        }
        return memberType.visibleInOtherPackages() ? "protected" : "package";
    }

    /**
     * A type whose member types are being resolved, with the supertypes it has not read yet.
     */
    private record PendingType(AresTestSources.TypeDeclaration type, Iterator<List<String>> supertypes) {
    }

    /**
     * A member type of a type, with the type that declares it and its package.
     *
     * @param declaringType the qualified name of the top-level type that declares it
     * @param inheritable   whether a subclass inherits it, i.e. it is not private
     * @param publicType    whether it is public, see {@link AresTestSources.MemberType#publicType()}
     * @param staticType    whether it is static, see {@link AresTestSources.MemberType#staticType()}
     */
    private record InheritedMemberType(String simpleName, String declaringType, String declaringPackage, boolean visibleInOtherPackages, boolean inheritable, boolean publicType,
            boolean staticType) {
    }

    /** @return the test methods of the type, grouped by their name, in the order of their first declaration */
    private static Map<String, List<AresTestCases.TestSignature>> testSignaturesByName(AresTestSources.TypeDeclaration type) {
        return type.testSignatures().stream().collect(Collectors.groupingBy(AresTestCases.TestSignature::name, LinkedHashMap::new, Collectors.toCollection(ArrayList::new)));
    }

    /**
     * The method signatures of each type by their text, built once per type, so that looking up an override does not scan every method of the subclass.
     */
    private static final class SignatureIndex {

        private final Map<String, Map<String, List<AresTestCases.TestSignature>>> byType = new HashMap<>();

        List<AresTestCases.TestSignature> declared(AresTestSources.TypeDeclaration type, String text) {
            return byType
                    .computeIfAbsent(type.qualifiedName(),
                            _ -> type.methodSignatures().stream()
                                    .collect(Collectors.groupingBy(AresTestCases.TestSignature::text, HashMap::new, Collectors.toCollection(ArrayList::new))))
                    .getOrDefault(text, List.of());
        }
    }

    /**
     * Whether a subclass overrides the test method, decided as for the tests a class runs: also a member type that the class hierarchy declares or inherits
     * can make a method of the same signature text an overload, e.g. {@code runs(Date)} with an import of {@code java.util.Date} in a subclass of a class
     * that declares a member type {@code Date}.
     *
     * @param subclasses  the classes between the class that runs the tests and the type, including the former
     * @param memberTypes the member types of the types of the repository, read once for the whole analysis
     */
    static boolean isOverridden(AresTestSources.TypeDeclaration type, AresTestCases.TestSignature signature, List<AresTestSources.TypeDeclaration> subclasses,
            MemberTypes memberTypes) {
        Map<String, Optional<Set<String>>> inScope = new HashMap<>();
        inScope.put(type.qualifiedName(), memberTypes.inScope(type));
        subclasses.forEach(subclass -> inScope.put(subclass.qualifiedName(), memberTypes.inScope(subclass)));
        return isOverridden(type, signature, subclasses, inScope, new SignatureIndex());
    }

    /**
     * Whether the subclasses override every test method of the type with a name, so that none of them runs as an inherited test. A name that several test
     * methods of the type share counts as inherited as long as one of them is not overridden.
     *
     * @param signatures  the test methods of the type with the name
     * @param subclasses  the classes between the class that runs the tests and the type, including the former
     * @param memberTypes the simple names of the member types in scope in each class of the hierarchy, by its qualified name; empty where unknown
     */
    private static boolean isOverridden(AresTestSources.TypeDeclaration type, List<AresTestCases.TestSignature> signatures, List<AresTestSources.TypeDeclaration> subclasses,
            Map<String, Optional<Set<String>>> memberTypes, SignatureIndex declared) {
        return !signatures.isEmpty() && signatures.stream().allMatch(signature -> isOverridden(type, signature, subclasses, memberTypes, declared));
    }

    /**
     * Whether a subclass overrides the test method, so that JUnit runs the override with its own annotations instead, or no test at all if the override is
     * no test method: it declares a method with the same signature, and is in the same package unless the method is public or protected. A signature with a
     * simple type name that may name different types in the two files, e.g. through wildcard imports of {@code java.util.*} and {@code java.sql.*}, or that
     * a member type of the class hierarchy may shadow, also an unknown one of a supertype outside the repository, counts as inherited. So does a test method
     * whose override takes the type argument of the subclass in place of a type variable, e.g. {@code runs(Timestamp)} in a subclass of
     * {@code SortingTest<Timestamp>} for {@code runs(T)}: the signatures are compared by their erasure, and type arguments are not substituted. Counting a
     * test as inherited can only report a class as not supported, while missing an inherited test would hide the policy it runs with.
     *
     * @param signature   the signature of a test method of the type
     * @param subclasses  the classes between the class that runs the tests and the type, including the former
     * @param memberTypes the simple names of the member types in scope in each class of the hierarchy, by its qualified name; empty where unknown
     */
    private static boolean isOverridden(AresTestSources.TypeDeclaration type, AresTestCases.TestSignature signature, List<AresTestSources.TypeDeclaration> subclasses,
            Map<String, Optional<Set<String>>> memberTypes, SignatureIndex declared) {
        if (signature.dependsOnPackage() || !importsAreNotShadowed(signature, type, memberTypes)) {
            return false;
        }
        for (AresTestSources.TypeDeclaration subclass : subclasses) {
            boolean canOverride = signature.visibleInOtherPackages() || subclass.packageName().equals(type.packageName());
            if (canOverride && declares(subclass, signature, memberTypes, declared)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return whether the class declares a method with the signature, whose type names really name the types the signature names; JUnit runs no test method
     *         that a subclass overrides, also if the override has no test annotation
     */
    private static boolean declares(AresTestSources.TypeDeclaration type, AresTestCases.TestSignature signature, Map<String, Optional<Set<String>>> memberTypes,
            SignatureIndex declared) {
        return declared.declared(type, signature.text()).stream().anyMatch(candidate -> importsAreNotShadowed(candidate, type, memberTypes));
    }

    /**
     * @param declaringType the class that declares the signature
     * @param memberTypes   the member types in scope in each class of the hierarchy, see {@link #isOverridden}
     * @return whether every type name of the signature that an import resolves, or that starts with a package, e.g. {@code a.Inner}, really names that type:
     *         no member type in scope of the class, also no unknown one of a supertype outside the repository, has the name of the import or the package, and
     *         no name comes from a single-static import, which may import a field or a method instead of a type
     */
    private static boolean importsAreNotShadowed(AresTestCases.TestSignature signature, AresTestSources.TypeDeclaration declaringType,
            Map<String, Optional<Set<String>>> memberTypes) {
        if (signature.importMarkedText().contains(AresTestCases.STATIC_MARK)) {
            return false;
        }
        return signature.importedNames().isEmpty()
                || memberTypes.get(declaringType.qualifiedName()).map(types -> signature.importedNames().stream().noneMatch(types::contains)).orElse(false);
    }
}
