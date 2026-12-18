package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.sandbox.domain.UnsupportedReasonType;

/**
 * Reads how a Java source of the tests repository uses Ares: its top-level types, their {@code @Policy} annotations, whether they register the Ares
 * sandbox and whether they contain tests.
 * <p>
 * Like {@link AresPolicyAnnotations}, all searches run on the masked source, so comments and string literals never count. The analysis only covers the
 * layout the Security Framework can manage reliably: one relevant top-level type per file, whose own {@code @Policy} annotation decides its sandbox.
 * Everything else is reported as a {@link UnsupportedReasonType}, so the caller neither reports a state for it nor changes it.
 */
final class AresTestSources {

    private static final String ARES_2_PACKAGE = "de.tum.cit.ase.ares.api";

    private static final String ARES_JUPITER_PACKAGE = ARES_2_PACKAGE + ".jupiter";

    private static final String ARES_1_PACKAGE = "de.tum.in.test.api";

    /**
     * A package declaration at the start of a line. Only the whitespace of its own line comes before it (JLS 3.6), so a file of blank lines is not read to its end
     * again from each of them. Its name may have whitespace or comments around each dot, e.g. {@code package de . example;}.
     */
    private static final Pattern PACKAGE_DECLARATION = Pattern.compile("^[ \\t\\f]*+package\\s++(" + AresPolicyAnnotations.QUALIFIED_NAME + ")\\s*+;", Pattern.MULTILINE);

    /** A type declaration; the keyword must not follow a dot, so {@code Foo.class} is no declaration. */
    private static final Pattern TYPE_DECLARATION = AresPolicyAnnotations.TYPE_DECLARATION;

    private static final String END_OF_IDENTIFIER = AresPolicyAnnotations.END_OF_IDENTIFIER;

    /** The modifier {@code private}, which keeps a member type from being inherited. Masked comments and literals cannot contain it. */
    private static final Pattern PRIVATE_MODIFIER = Pattern.compile("(?<!\\p{javaJavaIdentifierPart})private(?!\\p{javaJavaIdentifierPart})");

    private static final Pattern PUBLIC_MODIFIER = Pattern.compile("(?<!\\p{javaJavaIdentifierPart})public(?!\\p{javaJavaIdentifierPart})");

    private static final Pattern STATIC_MODIFIER = Pattern.compile("(?<!\\p{javaJavaIdentifierPart})static(?!\\p{javaJavaIdentifierPart})");

    /** An annotation up to the end of its name, e.g. {@code @A} of {@code @A({1})}. */
    private static final Pattern ANNOTATION_NAME = Pattern.compile(AresPolicyAnnotations.ANNOTATION_START + AresPolicyAnnotations.QUALIFIED_NAME);

    private static final String JUNIT_API_PACKAGE = "org.junit.jupiter.api";

    private static final String JUNIT_PARAMS_PACKAGE = "org.junit.jupiter.params";

    /** The JUnit annotations that make a method a test, by their simple name, with their package. */
    private static final Map<String, String> JUNIT_TEST_MARKERS = Map.of("Test", JUNIT_API_PACKAGE, "RepeatedTest", JUNIT_API_PACKAGE, "TestFactory", JUNIT_API_PACKAGE,
            "TestTemplate", JUNIT_API_PACKAGE, "ParameterizedTest", JUNIT_PARAMS_PACKAGE);

    /** The uses of each JUnit test annotation, by its simple name, compiled once. */
    private static final Map<String, Pattern> JUNIT_TEST_MARKER_USES = JUNIT_TEST_MARKERS.entrySet().stream()
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, marker -> Pattern.compile(annotationUse(marker.getValue(), marker.getKey()))));

    private static final String JUNIT_EXTENSION_PACKAGE = "org.junit.jupiter.api.extension";

    private static final String EXTEND_WITH_NAME = "ExtendWith";

    /** The uses of JUnit's {@code @ExtendWith}. */
    private static final Pattern EXTEND_WITH = Pattern.compile(annotationUse(JUNIT_EXTENSION_PACKAGE, EXTEND_WITH_NAME));

    private static final List<String> ARES_CLASS_MARKERS = List.of("Public", "Hidden");

    private static final List<String> ARES_METHOD_MARKERS = List.of("PublicTest", "HiddenTest");

    /** The simple names of the JUnit and Ares annotations that make a method a test; an annotation type that carries one makes a method a test, too. */
    static final Set<String> TEST_MARKER_NAMES = Stream.concat(JUNIT_TEST_MARKERS.keySet().stream(), ARES_METHOD_MARKERS.stream()).collect(Collectors.toUnmodifiableSet());

    /** An Ares annotation that registers the sandbox, but that the Security Framework does not manage. */
    private static final String UNSUPPORTED_ARES_MARKER = "JupiterAresTest";

    private static final String SECURITY_EXTENSION = "JupiterSecurityExtension";

    private static final String POLICY = "Policy";

    /** The simple names of the Ares annotations and the extension that a type of the same name in the package of a source may shadow. */
    private static final Set<String> ARES_SIMPLE_NAMES = Stream
            .of(Stream.of(POLICY, UNSUPPORTED_ARES_MARKER, SECURITY_EXTENSION), ARES_CLASS_MARKERS.stream(), ARES_METHOD_MARKERS.stream()).flatMap(Function.identity())
            .collect(Collectors.toUnmodifiableSet());

    /**
     * The simple names this class reads, both of Ares and of JUnit: a type of the same name that the package of a source declares shadows the one a
     * wildcard import provides, so the names of the types of the repository are collected for all of them, see {@link #shadowingTopLevelTypes(String)}.
     */
    private static final Set<String> SHADOWABLE_SIMPLE_NAMES = Stream.of(ARES_SIMPLE_NAMES.stream(), JUNIT_TEST_MARKERS.keySet().stream(), Stream.of(EXTEND_WITH_NAME))
            .flatMap(Function.identity()).collect(Collectors.toUnmodifiableSet());

    /** The {@code .class} after a type name. */
    private static final String CLASS_LITERAL = "\\s*\\.\\s*class" + END_OF_IDENTIFIER;

    /**
     * The security extension registered directly, e.g. in {@code @ExtendWith(JupiterSecurityExtension.class)}, with or without its package, which may have
     * whitespace or comments around each dot.
     */
    private static final Pattern SECURITY_EXTENSION_USE = Pattern
            .compile("(" + AresPolicyAnnotations.packagePrefix(ARES_JUPITER_PACKAGE) + ")?" + SECURITY_EXTENSION + CLASS_LITERAL);

    private static final Pattern WHITESPACE = Pattern.compile("\\s");

    private static final Pattern WHITESPACE_RUN = Pattern.compile("\\s++");

    /** The modifiers right before the keyword of a type declaration, e.g. {@code public static } before {@code class}, read backwards from the keyword. */
    private static final Pattern MODIFIERS_BEFORE = Pattern.compile("(?:\\b(?:public|protected|private|static|final|abstract|sealed|non-sealed|strictfp)\\s++)++$");

    /**
     * The lower-case subpackages and then the type or the {@code *} after {@link #ARES_2_PACKAGE} in an {@link #ARES_2_REFERENCE}. The subpackages are read
     * possessively, which Java matches in a loop rather than by recursion, so a reference with very many of them cannot overflow the stack.
     */
    private static final String ARES_2_NAMES_AFTER_PACKAGE = "((?:\\s*+\\.\\s*+[a-z_]\\p{javaJavaIdentifierPart}*+)*+\\s*+\\.\\s*+(?:[A-Z]\\p{javaJavaIdentifierPart}*+|\\*))";

    /**
     * A reference to an Ares 2 type or package in an import, an annotation or the code: the package, any lower-case subpackages and then a type or the
     * {@code *} of a wildcard import. A static import ends at the type, so its member is not part of the match.
     */
    private static final Pattern ARES_2_REFERENCE = Pattern.compile("(?<![\\p{javaJavaIdentifierPart}.])" + Pattern.quote(ARES_2_PACKAGE) + ARES_2_NAMES_AFTER_PACKAGE);

    /** The JUnit 5 subpackage of Ares, relative to {@link #ARES_2_PACKAGE}, as a prefix of the API names in {@link #SANDBOX_APIS}. */
    private static final String JUPITER = "jupiter.";

    /**
     * The parts of Ares the Security Framework itself switches on and off: the policy annotation and the markers and extension that register the sandbox,
     * relative to {@link #ARES_2_PACKAGE}. Tests that use only these keep working without the Ares library once the sandbox is off.
     */
    private static final Set<String> SANDBOX_APIS = Stream.concat(Stream.of(POLICY, JUPITER + "*", JUPITER + SECURITY_EXTENSION, JUPITER + UNSUPPORTED_ARES_MARKER),
            Stream.concat(ARES_CLASS_MARKERS.stream(), ARES_METHOD_MARKERS.stream()).map(marker -> JUPITER + marker)).collect(Collectors.toUnmodifiableSet());

    /** The {@code @} of an Ares marker and its optional package. */
    private static final String MARKER_PREFIX = AresPolicyAnnotations.ANNOTATION_START + "(" + AresPolicyAnnotations.packagePrefix(ARES_JUPITER_PACKAGE) + ")?";

    /** The uses of each Ares marker, with or without its package, compiled once; a name ends where a Java identifier ends, so {@code @Public$Tag} is no {@code @Public}. */
    private static final Map<String, Pattern> MARKER_USES = Stream.of(ARES_CLASS_MARKERS.stream(), ARES_METHOD_MARKERS.stream(), Stream.of(UNSUPPORTED_ARES_MARKER))
            .flatMap(Function.identity()).collect(Collectors.toUnmodifiableMap(Function.identity(), marker -> Pattern.compile(MARKER_PREFIX + marker + END_OF_IDENTIFIER)));

    /**
     * A top-level type of a source file.
     *
     * @param simpleName       the name as declared
     * @param qualifiedName    the name including the package of the file
     * @param superclass       the fully qualified names the class it extends may have: the one its single-type import or qualified name gives, or else the
     *                             one in its own package and one per wildcard import; empty if it extends nothing
     * @param supertypes       the fully qualified names each type it extends or implements may have, resolved like the superclass, which they include
     * @param policies         its own Ares {@code @Policy} annotations
     * @param methodPolicies   the Ares {@code @Policy} annotations of its methods, by the name of the method; Ares applies such an annotation instead of the
     *                             one of the class to that test case
     * @param registersSandbox whether it registers the Ares sandbox through {@code @Public} or {@code @Hidden} on the type or {@code @PublicTest} or
     *                             {@code @HiddenTest} on a method; in a type with a supertype only their qualified name counts on a method
     * @param containsTests    whether one of its methods is a JUnit or Ares test
     * @param testSignatures   the signatures of its test methods, in the order of the source, which a subclass may inherit
     * @param methodSignatures the signatures of all its methods, in the order of the source, which decide whether it overrides a test method it would
     *                             otherwise inherit, also without a test annotation of its own
     * @param memberTypes      the types declared directly in its body that its subclasses may inherit as member types, i.e. that are not private
     * @param interfaceType    whether it is an interface, which the file reports as {@link UnsupportedReasonType#TEST_INTERFACE} once it declares a test or an
     *                             Ares annotation
     */
    record TypeDeclaration(String simpleName, String qualifiedName, List<String> superclass, List<List<String>> supertypes, List<AresPolicyAnnotations.Annotation> policies,
            Map<String, AresPolicyAnnotations.Annotation> methodPolicies, boolean registersSandbox, boolean containsTests, List<AresTestCases.TestSignature> testSignatures,
            List<AresTestCases.TestSignature> methodSignatures, Set<MemberType> memberTypes, boolean interfaceType) {

        /**
         * @return the package of the type; empty for the default package
         */
        String packageName() {
            return qualifiedName.length() > simpleName.length() ? qualifiedName.substring(0, qualifiedName.length() - simpleName.length() - 1) : "";
        }

        /**
         * @return whether the type takes part in the sandbox decision: it is a test class or carries a {@code @Policy}
         */
        boolean isRelevant() {
            return containsTests || registersSandbox || !policies.isEmpty();
        }
    }

    /**
     * The analysis of one source file.
     *
     * @param path          the path of the file relative to the repository root
     * @param topLevelTypes its top-level types, in their order
     * @param problems      the parts of the file the Security Framework cannot manage
     * @param usesAres1     whether the file refers to Ares 1, whose own sandbox runs independently of the Security Framework
     * @param aresApis      the other parts of Ares 2 the file uses, see {@link #aresApis(String)}
     */
    record Summary(String path, List<TypeDeclaration> topLevelTypes, List<UnsupportedReasonType> problems, boolean usesAres1, List<String> aresApis) {
    }

    /**
     * A member type of a type, which is in scope in its body and, unless it is private, in the bodies of the subclasses that inherit it.
     *
     * @param simpleName             the name of the member type
     * @param visibleInOtherPackages whether it is public or protected, or declared in an interface, so a subclass in another package inherits it, too
     * @param privateType            whether it is private, so no subclass inherits it
     * @param publicType             whether it is public, or declared in an interface, so a static import in another package provides it
     * @param staticType             whether it is static, explicitly or as an interface, enum, record or annotation type or a member of an interface, so a
     *                                   static import provides it
     * @param binding                what decides which type a name reached through it means, e.g. {@code Value} in {@code Holder.Outer.Value}, see
     *                                   {@link AresTestSources#nestedDeclarations}
     * @param supertypes             the qualified names each supertype of it or of a type nested in it may have, see {@link TypeDeclaration#supertypes()},
     *                                   whose own supertypes decide such a name as well
     */
    record MemberType(String simpleName, boolean visibleInOtherPackages, boolean privateType, boolean publicType, boolean staticType, String binding,
            List<List<String>> supertypes) {
    }

    /**
     * The declaration of a top-level type in the masked source.
     *
     * @param start          the offset where the declaration starts
     * @param bodyStart      the offset of the brace that opens its body
     * @param bodyEnd        the offset of the brace that closes its body, or the end of the source if it is missing
     * @param annotationType whether it declares an annotation type
     * @param interfaceType  whether it declares an interface
     * @param simpleName     the name as declared
     * @param superclass     the first type after {@code extends} as written; null if there is none
     * @param supertypes     every type it extends or implements, as written
     */
    record Declaration(int start, int bodyStart, int bodyEnd, boolean annotationType, boolean interfaceType, String simpleName, @Nullable String superclass,
            List<String> supertypes) {
    }

    /**
     * The parts of a source file that the uses of the Ares markers are resolved against.
     *
     * @param masked       the masked source, see {@link AresPolicyAnnotations#mask(String)}
     * @param index        the index of the masked source
     * @param packageTypes the simple names of the types the package of the file declares, as far as they are named like an Ares annotation
     * @param declarations the top-level type declarations, in their order
     */
    private record Source(String masked, JavaSourceIndex index, Set<String> packageTypes, List<Declaration> declarations) {
    }

    /**
     * A use of an Ares marker.
     *
     * @param offset    the offset of its {@code @}
     * @param qualified whether it names the marker with its package, so no other type of the same simple name can shadow it
     */
    private record MarkerUse(int offset, boolean qualified) {
    }

    /**
     * The types of a repository that change how the annotations of its files are read.
     *
     * @param shadowing     the qualified names of the top-level types that are named like an Ares or JUnit annotation, see {@link #shadowingTopLevelTypes(String)}
     * @param composedTests the simple names of the annotation types that make a method a test, because they carry a JUnit or Ares test annotation, directly or
     *                          through another such type, e.g. {@code SortingCase} for {@code @Test @interface SortingCase}, see {@link ComposedTestAnnotations#find}
     */
    record RepositoryTypes(Set<String> shadowing, Set<String> composedTests) {

        /** The types of a repository that declares none of them. */
        static final RepositoryTypes NONE = new RepositoryTypes(Set.of(), Set.of());

        /**
         * @param sources the contents of all Java files of the repository
         * @return the types of the repository that change how the annotations of its files are read
         */
        static RepositoryTypes of(Collection<String> sources) {
            Set<String> shadowing = sources.stream().flatMap(source -> shadowingTopLevelTypes(source).stream()).collect(Collectors.toUnmodifiableSet());
            return new RepositoryTypes(shadowing, ComposedTestAnnotations.find(sources));
        }
    }

    private AresTestSources() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * @param path   the path of the file relative to the repository root
     * @param source the content of the file
     * @return how the file uses Ares, as if no other file of its package declared a type named like an Ares annotation
     */
    static Summary analyze(String path, String source) {
        return analyze(path, source, RepositoryTypes.NONE);
    }

    /**
     * @param path            the path of the file relative to the repository root
     * @param source          the content of the file
     * @param repositoryTypes the types of the repository that change how the annotations of the file are read, see {@link RepositoryTypes#of}
     * @return how the file uses Ares
     */
    static Summary analyze(String path, String source, RepositoryTypes repositoryTypes) {
        String masked = AresPolicyAnnotations.mask(source);
        JavaSourceIndex sourceIndex = JavaSourceIndex.of(masked);
        int[] depth = braceDepths(masked);
        String packageName = packageName(masked);
        // A type of the file's own package shadows an Ares annotation of the same simple name that only a wildcard import provides (JLS 6.4.1).
        Set<String> packageTypes = SHADOWABLE_SIMPLE_NAMES.stream().filter(name -> repositoryTypes.shadowing().contains(qualify(packageName, name))).collect(Collectors.toSet());
        List<Declaration> declarations = topLevelDeclarations(masked, sourceIndex, depth);
        List<UnsupportedReasonType> problems = new ArrayList<>();
        if (ComposedTestAnnotations.hasUnreadableUnicodeEscape(source, masked)) {
            problems.add(UnsupportedReasonType.UNICODE_ESCAPE);
        }
        List<AresPolicyAnnotations.Annotation> annotations = AresPolicyAnnotations.find(source, packageTypes.contains(POLICY));

        List<Map<String, AresPolicyAnnotations.Annotation>> methodPoliciesByType = new ArrayList<>();
        declarations.forEach(_ -> methodPoliciesByType.add(new LinkedHashMap<>()));
        Set<Integer> testDeclarations = AresTestCases.uniqueTestDeclarationOffsets(masked, sourceIndex, declarations, depth, repositoryTypes);
        List<List<AresPolicyAnnotations.Annotation>> policiesByType = policiesByType(annotations, masked, declarations, depth, testDeclarations, methodPoliciesByType, problems);
        boolean[] registers = new boolean[declarations.size()];
        boolean[] tests = new boolean[declarations.size()];
        Source file = new Source(masked, sourceIndex, packageTypes, declarations);
        markAresClassMarkers(file, depth, registers, problems);
        markAresMethodMarkers(file, depth, registers, tests, problems);
        if (!aresMarkerUses(masked, sourceIndex, packageTypes, UNSUPPORTED_ARES_MARKER).isEmpty() || registersSecurityExtensionDirectly(masked, sourceIndex, packageTypes)) {
            // Ares also registers its sandbox through these, but the Security Framework only manages tests that use @Public, @Hidden, @PublicTest or @HiddenTest.
            addOnce(problems, UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES);
        }
        markJUnitTests(file, depth, tests, problems);
        markComposedTests(file, depth, tests, problems, repositoryTypes.composedTests());

        List<TypeDeclaration> types = typeDeclarations(file, packageName, policiesByType, methodPoliciesByType, registers, tests, repositoryTypes);
        if (types.stream().filter(TypeDeclaration::isRelevant).count() > 1) {
            addOnce(problems, UnsupportedReasonType.MULTIPLE_TOP_LEVEL_TYPES);
        }
        for (int index = 0; index < declarations.size(); index++) {
            TypeDeclaration type = types.get(index);
            // Every test method counts, also a jqwik property or example, and every Ares annotation, also one on a method only.
            if (declarations.get(index).interfaceType() && (type.isRelevant() || !type.testSignatures().isEmpty() || !type.methodPolicies().isEmpty())) {
                addOnce(problems, UnsupportedReasonType.TEST_INTERFACE);
            }
        }
        return new Summary(path, List.copyOf(types), List.copyOf(problems), masked.contains(ARES_1_PACKAGE), aresApis(masked));
    }

    /**
     * @param source          the content of a Java file
     * @param repositoryTypes the qualified names of the top-level types of the repository that are named like an Ares or JUnit annotation, see
     *                            {@link #shadowingTopLevelTypes(String)}
     * @return whether the package of the file declares a top-level type named {@code Policy}, which shadows the Ares annotation a wildcard import provides
     */
    static boolean packageDeclaresPolicy(String source, Set<String> repositoryTypes) {
        return repositoryTypes.contains(qualify(packageName(AresPolicyAnnotations.mask(source)), POLICY));
    }

    /**
     * @param source the content of a Java file
     * @return the qualified names of the top-level types of the file that have the simple name of an Ares or JUnit annotation this class reads, e.g.
     *         {@code de.example.Policy}; without an import of the annotation such a type shadows it in its whole package, not only in its own file
     */
    static List<String> shadowingTopLevelTypes(String source) {
        if (SHADOWABLE_SIMPLE_NAMES.stream().noneMatch(source::contains)) {
            return List.of();
        }
        String masked = AresPolicyAnnotations.mask(source);
        int[] depth = braceDepths(masked);
        String packageName = packageName(masked);
        return TYPE_DECLARATION.matcher(masked).results().filter(declaration -> depth[declaration.start()] == 0 && SHADOWABLE_SIMPLE_NAMES.contains(declaration.group(2)))
                .map(declaration -> qualify(packageName, declaration.group(2))).toList();
    }

    /**
     * Assigns every {@code @Policy} annotation to the top-level type it annotates, or to the method of such a type, and records the annotations that annotate
     * neither. A test method may carry one annotation; Ares applies it to the test case instead of the annotation of the class. Ares reads it only from the
     * test method itself, so an annotation on another method, e.g. a helper the test calls, is not supported.
     *
     * @param testDeclarations     the offsets of the names of the test method declarations of the source whose name no other test method has
     * @param methodPoliciesByType receives the annotations of the methods of each declaration, by its index
     * @return the annotations of each declaration, by its index
     */
    private static List<List<AresPolicyAnnotations.Annotation>> policiesByType(List<AresPolicyAnnotations.Annotation> annotations, String masked, List<Declaration> declarations,
            int[] depth, Set<Integer> testDeclarations, List<Map<String, AresPolicyAnnotations.Annotation>> methodPoliciesByType, List<UnsupportedReasonType> problems) {
        List<List<AresPolicyAnnotations.Annotation>> policiesByType = new ArrayList<>();
        declarations.forEach(_ -> policiesByType.add(new ArrayList<>()));
        for (AresPolicyAnnotations.Annotation annotation : annotations) {
            if (!annotation.isEvaluable()) {
                addOnce(problems, UnsupportedReasonType.UNEVALUABLE_ARGUMENTS);
            }
            int owner = depth[annotation.start()] == 0 ? followingDeclaration(declarations, annotation.start()) : -1;
            if (owner < 0) {
                if (!assignToTestMethod(annotation, masked, declarations, depth, testDeclarations, methodPoliciesByType)) {
                    // A field, a nested type, a method that is no test or one of several test methods with the same name: the editor cannot tell which test
                    // case the annotation belongs to.
                    addOnce(problems, UnsupportedReasonType.POLICY_NOT_ON_TOP_LEVEL_TYPE);
                }
            }
            else if (declarations.get(owner).annotationType()) {
                addOnce(problems, UnsupportedReasonType.POLICY_ON_ANNOTATION_TYPE);
            }
            else {
                policiesByType.get(owner).add(annotation);
            }
        }
        return policiesByType;
    }

    /**
     * Assigns an annotation inside a top-level type to the test method it annotates. The annotation must be on a test declaration itself whose name no other
     * test method has: a method that is no test may share the name of one, e.g. an overload, and an entry could not tell overloaded test methods apart.
     *
     * @return whether the annotation annotates such a test method and is its only {@code @Policy} annotation
     */
    private static boolean assignToTestMethod(AresPolicyAnnotations.Annotation annotation, String masked, List<Declaration> declarations, int[] depth,
            Set<Integer> testDeclarations, List<Map<String, AresPolicyAnnotations.Annotation>> methodPoliciesByType) {
        int enclosing = enclosingDeclaration(declarations, annotation.start(), depth);
        String method = enclosing >= 0 && !declarations.get(enclosing).annotationType() ? AresTestCases.methodNameAfter(masked, annotation.end()) : null;
        boolean onTest = method != null && testDeclarations.contains(AresTestCases.methodNameOffsetAfter(masked, annotation.end()));
        return onTest && methodPoliciesByType.get(enclosing).putIfAbsent(method, annotation) == null;
    }

    /**
     * Marks the declarations that register the sandbox through an Ares class marker.
     */
    private static void markAresClassMarkers(Source file, int[] depth, boolean[] registers, List<UnsupportedReasonType> problems) {
        for (String marker : ARES_CLASS_MARKERS) {
            for (MarkerUse use : aresMarkerUses(file.masked(), file.index(), file.packageTypes(), marker)) {
                int owner = depth[use.offset()] == 0 ? followingDeclaration(file.declarations(), use.offset()) : -1;
                if (owner >= 0) {
                    registers[owner] = true;
                }
                else {
                    addOnce(problems, UnsupportedReasonType.TESTS_IN_NESTED_TYPE);
                }
            }
        }
    }

    /**
     * Marks the declarations that register the sandbox through an Ares method marker, whose methods are therefore Ares tests.
     */
    private static void markAresMethodMarkers(Source file, int[] depth, boolean[] registers, boolean[] tests, List<UnsupportedReasonType> problems) {
        List<Declaration> declarations = file.declarations();
        for (String marker : ARES_METHOD_MARKERS) {
            for (MarkerUse use : aresMarkerUses(file.masked(), file.index(), file.packageTypes(), marker)) {
                int owner = enclosingDeclaration(declarations, use.offset(), depth);
                if (owner >= 0) {
                    // A member type that the class inherits from a supertype shadows the simple name in its body (JLS 8.5), and whether a supertype, maybe
                    // one of a library, declares one is not known here; so only the qualified name is sure to be the Ares marker in such a class.
                    registers[owner] |= use.qualified() || declarations.get(owner).supertypes().isEmpty();
                    tests[owner] = true;
                }
                else {
                    addOnce(problems, UnsupportedReasonType.TESTS_IN_NESTED_TYPE);
                }
            }
        }
    }

    /**
     * Marks the declarations whose methods are JUnit tests.
     */
    private static void markJUnitTests(Source file, int[] depth, boolean[] tests, List<UnsupportedReasonType> problems) {
        String masked = file.masked();
        JUNIT_TEST_MARKER_USES.forEach((simpleName, uses) -> {
            String qualifiedName = JUNIT_TEST_MARKERS.get(simpleName) + "." + simpleName;
            Matcher junitMarkers = uses.matcher(masked);
            while (junitMarkers.find()) {
                // A simple name that an import, the package or a declaration of the file gives to another annotation does not make a test.
                if (junitMarkers.group(1) == null
                        && !simpleNameMayReferTo(file.index(), simpleName, qualifiedName, file.packageTypes().contains(simpleName), junitMarkers.start())) {
                    continue;
                }
                int owner = enclosingDeclaration(file.declarations(), junitMarkers.start(), depth);
                if (owner >= 0) {
                    tests[owner] = true;
                }
                else if (depth[junitMarkers.start()] > 0) {
                    addOnce(problems, UnsupportedReasonType.TESTS_IN_NESTED_TYPE);
                }
            }
        });
    }

    /**
     * Marks the declarations whose methods are tests through an annotation type of the repository that carries a JUnit or Ares test annotation, e.g.
     * {@code @SortingCase} for {@code @Test @interface SortingCase}. JUnit runs such a method, too, whether or not the class registers the sandbox. The use is
     * read by the simple name, whatever package declares the type: a type of the same name that is no such annotation can only make a class a test class,
     * which leaves the repository unsupported rather than reporting a test class without the sandbox as configured.
     */
    private static void markComposedTests(Source file, int[] depth, boolean[] tests, List<UnsupportedReasonType> problems, Set<String> composedTests) {
        if (composedTests.isEmpty()) {
            return;
        }
        Matcher annotation = ComposedTestAnnotations.ANNOTATION_USE.matcher(file.masked());
        while (annotation.find()) {
            if (!composedTests.contains(annotation.group(2))) {
                continue;
            }
            int owner = enclosingDeclaration(file.declarations(), annotation.start(), depth);
            if (owner >= 0) {
                tests[owner] = true;
            }
            else if (depth[annotation.start()] > 0) {
                addOnce(problems, UnsupportedReasonType.TESTS_IN_NESTED_TYPE);
            }
        }
    }

    /**
     * Java resolves a simple type name first to a type the file declares, then to a single-type import, and only then to a type of the package or of a
     * wildcard import (JLS 6.4.1, 7.5). A member type that a class inherits from its supertype shadows the name in the body of the class as well (JLS 8.5),
     * but the supertypes are not known here; such a name is read as the imported type, so a method is taken for a test, which can only make a test class
     * unsupported.
     *
     * @param packageDeclaresIt whether the package of the file declares a type of the simple name, which without an import of the qualified type gives the
     *                              name, see {@link #shadowingTopLevelTypes(String)}
     * @return whether the simple name used at the offset may refer to the type with the qualified name
     */
    private static boolean simpleNameMayReferTo(JavaSourceIndex index, String simpleName, String qualifiedName, boolean packageDeclaresIt, int offset) {
        boolean imported = false;
        for (String importedType : index.importedTypes(simpleName)) {
            if (!importedType.equals(qualifiedName)) {
                return false;
            }
            imported = true;
        }
        return (imported || !packageDeclaresIt) && !index.isShadowedAt(simpleName, offset);
    }

    /**
     * @return the top-level types of the file, in the order of their declarations
     */
    private static List<TypeDeclaration> typeDeclarations(Source file, @Nullable String packageName, List<List<AresPolicyAnnotations.Annotation>> policiesByType,
            List<Map<String, AresPolicyAnnotations.Annotation>> methodPoliciesByType, boolean[] registers, boolean[] tests, RepositoryTypes repositoryTypes) {
        String masked = file.masked();
        JavaSourceIndex sourceIndex = file.index();
        List<Declaration> declarations = file.declarations();
        List<TypeDeclaration> types = new ArrayList<>();
        NavigableMap<Integer, AresTestCases.TestSignature> signatures = new TreeMap<>(AresTestCases.testSignatures(masked, sourceIndex, repositoryTypes));
        NavigableMap<Integer, AresTestCases.TestSignature> allSignatures = new TreeMap<>(AresTestCases.methodSignatures(masked, sourceIndex));
        // Read once for all declarations, whose bodies then take only the types declared in them.
        NavigableMap<Integer, MatchResult> typeDeclarations = new TreeMap<>();
        AresPolicyAnnotations.TYPE_DECLARATION.matcher(masked).results().forEach(type -> typeDeclarations.put(type.start(), type));
        // Only the methods the type declares itself can override an inherited test, not those of a nested type, e.g. a jqwik group.
        int[] depth = braceDepths(masked);
        for (int index = 0; index < declarations.size(); index++) {
            Declaration declaration = declarations.get(index);
            String qualifiedName = qualify(packageName, declaration.simpleName());
            List<String> superclass = declaration.superclass() == null ? List.of() : resolveTypeName(sourceIndex, packageName, declaration.superclass());
            List<AresTestCases.TestSignature> testSignatures = declaredInBody(signatures, declaration, depth);
            List<AresTestCases.TestSignature> methodSignatures = declaredInBody(allSignatures, declaration, depth);
            Set<MemberType> memberTypes = declaredMemberTypes(masked, sourceIndex, typeDeclarations, declaration, depth, qualifiedName, packageName);
            List<List<String>> supertypes = declaration.supertypes().stream().map(name -> resolveTypeName(sourceIndex, packageName, name)).toList();
            types.add(new TypeDeclaration(declaration.simpleName(), qualifiedName, superclass, supertypes, List.copyOf(policiesByType.get(index)),
                    Collections.unmodifiableMap(new LinkedHashMap<>(methodPoliciesByType.get(index))), registers[index], tests[index], testSignatures, methodSignatures,
                    Set.copyOf(memberTypes), declaration.interfaceType()));
        }
        return types;
    }

    /**
     * @param signatures the signatures of methods of the file, by the offset of their names, in the order of the source
     * @return the signatures of the methods the declaration declares itself, not those of a nested type, e.g. a jqwik group
     */
    private static List<AresTestCases.TestSignature> declaredInBody(NavigableMap<Integer, AresTestCases.TestSignature> signatures, Declaration declaration, int[] depth) {
        List<AresTestCases.TestSignature> declared = new ArrayList<>();
        // Only the signatures within the body, so that each signature is read for one declaration only.
        signatures.subMap(declaration.bodyStart(), false, declaration.bodyEnd(), false).forEach((offset, signature) -> {
            if (isDeclaredInBody(declaration, offset, depth)) {
                declared.add(signature);
            }
        });
        return List.copyOf(declared);
    }

    /**
     * @return whether the offset lies directly in the body of the declaration, not in a member of it
     */
    static boolean isDeclaredInBody(Declaration declaration, int offset, int[] depth) {
        return declaration.bodyStart() < offset && offset < declaration.bodyEnd() && depth[offset] == 1;
    }

    /**
     * @param typeDeclarations the matches of {@link AresPolicyAnnotations#TYPE_DECLARATION} in the file, by their offsets
     * @return the member types: a type declared directly in the body is a member type; a local type of a method or a type nested in a member type is none
     */
    private static Set<MemberType> declaredMemberTypes(String masked, JavaSourceIndex index, NavigableMap<Integer, MatchResult> typeDeclarations, Declaration declaration,
            int[] depth, String qualifiedName, @Nullable String packageName) {
        Set<MemberType> memberTypes = new HashSet<>();
        for (MatchResult memberType : typeDeclarations.subMap(declaration.bodyStart(), false, declaration.bodyEnd(), false).values()) {
            if (isDeclaredInBody(declaration, memberType.start(), depth)) {
                String modifiers = masked.substring(AresTestCases.memberStart(masked, memberType.start()), memberType.start());
                // A member type of an interface is implicitly public.
                boolean privateType = !declaration.interfaceType() && !declaration.annotationType() && PRIVATE_MODIFIER.matcher(modifiers).find();
                boolean inInterface = declaration.interfaceType() || declaration.annotationType();
                boolean visible = inInterface || AresTestCases.VISIBLE_IN_OTHER_PACKAGES.matcher(modifiers).find();
                boolean publicType = inInterface || PUBLIC_MODIFIER.matcher(modifiers).find();
                // Only a member class can be an inner class; every other kind of member type is implicitly static (JLS 8.5.1).
                boolean staticType = inInterface || !"class".equals(memberType.group(1)) || STATIC_MODIFIER.matcher(modifiers).find();
                NestedDeclarations nested = nestedDeclarations(masked, index, typeDeclarations, memberType, qualifiedName, packageName);
                memberTypes.add(new MemberType(memberType.group(2), visible, privateType, publicType, staticType, nested.binding(), nested.supertypes()));
            }
        }
        return memberTypes;
    }

    /**
     * The declarations of a member type and the types nested in it.
     *
     * @param binding    what decides which type a name reached through the member type means, e.g. {@code Value} in {@code Holder.Outer.Value}: the header
     *                       of the member type and of each type nested in it, with its modifiers and supertypes, by its path, sorted, so that the order of the
     *                       declarations does not matter, e.g. {@code Outer static extends First;Outer.Value public static implements Marker}
     * @param supertypes the qualified names each of their supertypes may have, a member type of the top-level type around them first
     */
    private record NestedDeclarations(String binding, List<List<String>> supertypes) {
    }

    /**
     * Reads the declarations of a member type and of the types nested in it, each once for the member type it is nested in, without recursion.
     *
     * @param memberType    the declaration of a member type of a top-level type
     * @param enclosingType the qualified name of the top-level type
     */
    private static NestedDeclarations nestedDeclarations(String masked, JavaSourceIndex index, NavigableMap<Integer, MatchResult> typeDeclarations, MatchResult memberType,
            String enclosingType, @Nullable String packageName) {
        Integer next = typeDeclarations.higherKey(memberType.start());
        int open = index.typeBodyBrace(masked, memberType.end(), next == null ? masked.length() : next);
        int close = open < 0 ? -1 : index.closingBracket(open);
        if (close < 0) {
            return new NestedDeclarations(memberType.group(2), List.of());
        }
        List<String> entries = new ArrayList<>();
        List<List<String>> supertypes = new ArrayList<>();
        // The names and body ends of the types around the current one, the innermost first.
        Deque<String> path = new ArrayDeque<>();
        Deque<Integer> ends = new ArrayDeque<>();
        for (MatchResult type : typeDeclarations.subMap(memberType.start(), true, close, false).values()) {
            while (!ends.isEmpty() && ends.peekFirst() < type.start()) {
                ends.pollFirst();
                path.pollFirst();
            }
            Integer following = typeDeclarations.higherKey(type.start());
            int body = index.typeBodyBrace(masked, type.end(), following == null ? masked.length() : following);
            int end = body < 0 ? -1 : index.closingBracket(body);
            String header = body < 0 ? "" : masked.substring(type.end(), body);
            path.addFirst(type.group(2));
            // The modifiers decide whether a nested type can be inherited at all, e.g. a private one cannot, so another type of the name is meant then.
            String entry = String.join(".", path.reversed()) + " " + modifiersBefore(masked, type.start()) + WHITESPACE_RUN.matcher(header).replaceAll(" ").strip();
            entries.add(entry);
            supertypes.addAll(nestedSupertypes(index, header, enclosingType, packageName));
            ends.addFirst(end < 0 ? masked.length() : end);
        }
        entries.sort(null);
        return new NestedDeclarations(String.join(";", entries), List.copyOf(supertypes));
    }

    /** @return the modifiers before the type declaration at the offset, each followed by one space, e.g. {@code private static }; empty if it has none */
    private static String modifiersBefore(String masked, int declaration) {
        // Only a short stretch before the keyword can hold its modifiers, so the search does not read the source before it.
        int from = Math.max(0, declaration - 200);
        Matcher modifiers = MODIFIERS_BEFORE.matcher(masked).region(from, declaration);
        return modifiers.find() ? WHITESPACE_RUN.matcher(modifiers.group()).replaceAll(" ") : "";
    }

    /**
     * @param header the header of a type nested in a top-level type, between its name and its body
     * @return the qualified names each of its supertypes may have; within the top-level type, a name such as Base may name a member type of it, e.g.
     *         Holder.Base, which comes first
     */
    private static List<List<String>> nestedSupertypes(JavaSourceIndex index, String header, String enclosingType, @Nullable String packageName) {
        List<List<String>> supertypes = new ArrayList<>();
        for (String supertype : Supertypes.of(header).all()) {
            List<String> candidates = new ArrayList<>(List.of(enclosingType + "." + supertype));
            candidates.addAll(resolveTypeName(index, packageName, supertype));
            supertypes.add(List.copyOf(candidates));
        }
        return supertypes;
    }

    /**
     * Finds the parts of Ares 2 a file uses besides the sandbox, e.g. the structural test providers, {@code @StrictTimeout} or {@code ReflectionTestUtils}.
     * Removing the Ares library from the build would break such a file, so it shows what has to be migrated first (decision B4 of Ares2 issue #386). The
     * search runs on the masked source and therefore ignores comments and string literals.
     *
     * @param masked the masked source of a file, see {@link AresPolicyAnnotations#mask(String)}
     * @return the types and wildcard-imported packages, relative to the Ares package (e.g. {@code StrictTimeout} or {@code structural.*}), sorted and
     *         each once
     */
    static List<String> aresApis(String masked) {
        Set<String> apis = new TreeSet<>();
        Matcher references = ARES_2_REFERENCE.matcher(masked);
        while (references.find()) {
            String api = WHITESPACE.matcher(references.group(1)).replaceAll("").substring(1);
            if (!SANDBOX_APIS.contains(api)) {
                apis.add(api);
            }
        }
        return List.copyOf(apis);
    }

    /**
     * @return for every offset the number of braces that are open there; the brace that opens a body has the depth outside of it
     */
    static int[] braceDepths(String masked) {
        int[] depths = new int[masked.length() + 1];
        int depth = 0;
        for (int index = 0; index < masked.length(); index++) {
            char character = masked.charAt(index);
            if (character == '}') {
                depth = Math.max(0, depth - 1);
            }
            depths[index] = depth;
            if (character == '{') {
                depth++;
            }
        }
        depths[masked.length()] = depth;
        return depths;
    }

    static @Nullable String packageName(String masked) {
        Matcher matcher = PACKAGE_DECLARATION.matcher(masked);
        return matcher.find() ? WHITESPACE.matcher(matcher.group(1)).replaceAll("") : null;
    }

    /**
     * The body of a top-level type opens before the next top-level declaration; otherwise its header would contain that declaration, which no type that
     * compiles has. Searching each body only up to the next declaration reads the source once, also one with very many declarations without a body.
     *
     * @param depth the brace depths of the masked source, see {@link #braceDepths(String)}
     * @return the declarations of the top-level types of the file, in their order
     */
    static List<Declaration> topLevelDeclarations(String masked, JavaSourceIndex index, int[] depth) {
        List<MatchResult> candidates = TYPE_DECLARATION.matcher(masked).results().filter(candidate -> depth[candidate.start()] == 0).toList();
        List<Declaration> declarations = new ArrayList<>();
        for (int candidate = 0; candidate < candidates.size(); candidate++) {
            MatchResult match = candidates.get(candidate);
            int next = candidate + 1 < candidates.size() ? candidates.get(candidate + 1).start() : masked.length();
            int bodyStart = index.typeBodyBrace(masked, match.end(), next);
            if (bodyStart >= 0) {
                declarations.add(declaration(masked, index, match, bodyStart));
            }
        }
        return declarations;
    }

    /**
     * @param match     a match of {@link #TYPE_DECLARATION}
     * @param bodyStart the offset of the brace that opens the body of the matched type
     */
    private static Declaration declaration(String masked, JavaSourceIndex index, MatchResult match, int bodyStart) {
        int bodyEnd = index.closingBracket(bodyStart);
        Supertypes supertypes = Supertypes.of(masked.substring(match.end(), bodyStart));
        return new Declaration(match.start(), bodyStart, bodyEnd < 0 ? masked.length() : bodyEnd, match.group(1).startsWith("@"), "interface".equals(match.group(1)),
                match.group(2), supertypes.superclass(), supertypes.all());
    }

    private static String qualify(@Nullable String packageName, String simpleName) {
        return packageName == null ? simpleName : packageName + "." + simpleName;
    }

    /**
     * Resolves a type name as written in a source to the fully qualified names it may have: a qualified name stays as it is, a simple name refers to a
     * single-type import of that name, or otherwise to a type of the file's package or of one of its wildcard imports. Which of these exists is only known
     * across all sources, so all candidates are returned.
     */
    private static List<String> resolveTypeName(JavaSourceIndex index, @Nullable String packageName, String name) {
        int dot = name.indexOf('.');
        if (dot >= 0) {
            // A qualified name such as Bridge.Middle starts with a type if one of that name is in scope, and otherwise with a package. Its first name is resolved
            // like a simple name: a single-type import, then, for a name that is written like a type, a type of the own package and a wildcard import; the name
            // as written comes last. A name written like a package, e.g. java.util.Map, stays as it is.
            List<String> candidates = new ArrayList<>();
            List<String> importedFirst = index.importedTypes(name.substring(0, dot));
            if (!importedFirst.isEmpty()) {
                candidates.add(importedFirst.getFirst() + name.substring(dot));
            }
            else if (Character.isUpperCase(name.charAt(0))) {
                candidates.add(qualify(packageName, name));
                index.onDemandImports().forEach(onDemand -> candidates.add(onDemand + "." + name));
            }
            candidates.add(name);
            return List.copyOf(candidates);
        }
        List<String> imported = index.importedTypes(name);
        if (!imported.isEmpty()) {
            return List.of(imported.getFirst());
        }
        List<String> candidates = new ArrayList<>();
        candidates.add(qualify(packageName, name));
        index.onDemandImports().forEach(onDemand -> candidates.add(onDemand + "." + name));
        return List.copyOf(candidates);
    }

    /**
     * @return whether the file registers the security extension itself, e.g. with {@code @ExtendWith(JupiterSecurityExtension.class)}; a mere import does
     *         not count
     */
    private static boolean registersSecurityExtensionDirectly(String masked, JavaSourceIndex index, Set<String> packageTypes) {
        boolean simpleNameIsAres = index.simpleNameRefersTo(ARES_JUPITER_PACKAGE + "." + SECURITY_EXTENSION, packageTypes.contains(SECURITY_EXTENSION));
        boolean[] inExtendWith = extendWithArguments(masked, index, packageTypes.contains(EXTEND_WITH_NAME));
        Matcher uses = SECURITY_EXTENSION_USE.matcher(masked);
        while (uses.find()) {
            // Only an argument of @ExtendWith registers the extension; the class literal elsewhere, e.g. in a field, does not, and neither does another name.
            if (!inExtendWith[uses.start()] || continuesAName(masked, uses.start())) {
                continue;
            }
            if (uses.group(1) != null || (simpleNameIsAres && !index.isShadowedAt(SECURITY_EXTENSION, uses.start()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return whether the name at the offset continues another name, e.g. {@code JupiterSecurityExtension} in {@code MyJupiterSecurityExtension} or in
     *         {@code de.example . JupiterSecurityExtension}, whose dot may have whitespace or comments around it
     */
    private static boolean continuesAName(String masked, int offset) {
        // The name is an argument of @ExtendWith, so its opening parenthesis comes before it.
        return Character.isJavaIdentifierPart(masked.charAt(offset - 1)) || AresPolicyAnnotations.followsADot(masked, offset);
    }

    /**
     * @param packageName the package of the annotation
     * @param simpleName  the simple name of the annotation
     * @return the regular expression of the uses of the annotation, with or without its package, which is the first group
     */
    private static String annotationUse(String packageName, String simpleName) {
        return AresPolicyAnnotations.ANNOTATION_START + "(" + AresPolicyAnnotations.packagePrefix(packageName) + ")?" + simpleName + END_OF_IDENTIFIER;
    }

    /**
     * Reads the uses of JUnit's {@code @ExtendWith} once; an annotation of the same simple name that an import, the package or a declaration of the file
     * gives to another type does not count.
     *
     * @param packageDeclaresExtendWith whether the package of the file declares a type named {@code ExtendWith}, which without an import of JUnit's gives
     *                                      the name, so that the annotation registers no JUnit extension
     * @return for each offset whether it lies in the argument list of an {@code @ExtendWith}
     */
    private static boolean[] extendWithArguments(String masked, JavaSourceIndex index, boolean packageDeclaresExtendWith) {
        int[] change = new int[masked.length() + 1];
        Matcher extendWith = EXTEND_WITH.matcher(masked);
        while (extendWith.find()) {
            if (extendWith.group(1) == null
                    && !simpleNameMayReferTo(index, EXTEND_WITH_NAME, JUNIT_EXTENSION_PACKAGE + "." + EXTEND_WITH_NAME, packageDeclaresExtendWith, extendWith.start())) {
                continue;
            }
            int open = extendWith.end();
            while (open < masked.length() && Character.isWhitespace(masked.charAt(open))) {
                open++;
            }
            if (open < masked.length() && masked.charAt(open) == '(') {
                int close = index.closingBracket(open);
                change[open + 1]++;
                change[close < 0 ? masked.length() : close]--;
            }
        }
        boolean[] inArguments = new boolean[masked.length()];
        int depth = 0;
        for (int offset = 0; offset < masked.length(); offset++) {
            depth += change[offset];
            inArguments[offset] = depth > 0;
        }
        return inArguments;
    }

    /**
     * @return the index of the first declaration that starts after the offset and has no other declaration's body in between, i.e. the one an annotation
     *         at the offset belongs to; -1 if there is none
     */
    private static int followingDeclaration(List<Declaration> declarations, int offset) {
        // The top-level declarations follow each other, so the one before the following declaration is the last one whose body may contain the offset.
        int following = firstStartingAfter(declarations, offset);
        if (following > 0 && declarations.get(following - 1).bodyEnd() >= offset) {
            return -1;
        }
        return following < declarations.size() ? following : -1;
    }

    /**
     * @return the index of the first declaration that starts after the offset, or the number of declarations if none does; found by binary search, as the
     *         declarations are in the order of the file
     */
    private static int firstStartingAfter(List<Declaration> declarations, int offset) {
        int low = 0;
        int high = declarations.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (declarations.get(middle).start() > offset) {
                high = middle;
            }
            else {
                low = middle + 1;
            }
        }
        return low;
    }

    /**
     * @return the index of the top-level declaration whose body directly contains the offset, i.e. a member of that type and not of a nested type; -1 if
     *         there is none
     */
    private static int enclosingDeclaration(List<Declaration> declarations, int offset, int[] depth) {
        if (depth[offset] != 1) {
            return -1;
        }
        int candidate = firstStartingAfter(declarations, offset) - 1;
        if (candidate >= 0 && declarations.get(candidate).bodyStart() < offset && offset < declarations.get(candidate).bodyEnd()) {
            return candidate;
        }
        return -1;
    }

    /**
     * Finds the uses of an Ares 2 Jupiter annotation. The fully qualified name always refers to Ares; the simple name does if the file imports it, directly
     * or with a wildcard import of its package while no other type of that name is imported or declared in the package of the file. A member type of that
     * name inherited from a supertype is not considered here, see {@link #simpleNameMayReferTo}; the caller decides where it may shadow the simple name.
     *
     * @param packageTypes the simple names of the types the package of the file declares, as far as they are named like an Ares annotation
     * @return every use
     */
    private static List<MarkerUse> aresMarkerUses(String masked, JavaSourceIndex index, Set<String> packageTypes, String simpleName) {
        String qualifiedName = ARES_JUPITER_PACKAGE + "." + simpleName;
        boolean simpleNameIsAres = index.simpleNameRefersTo(qualifiedName, packageTypes.contains(simpleName));
        Matcher uses = MARKER_USES.get(simpleName).matcher(masked);
        List<MarkerUse> markerUses = new ArrayList<>();
        while (uses.find()) {
            boolean qualified = uses.group(1) != null;
            boolean simpleNameApplies = simpleNameIsAres && !AresPolicyAnnotations.followsADot(masked, uses.start());
            // A type of the same name that the file declares itself shadows the Ares one where it is in scope.
            if (qualified || (simpleNameApplies && !index.isShadowedAt(simpleName, uses.start()))) {
                markerUses.add(new MarkerUse(uses.start(), qualified));
            }
        }
        return markerUses;
    }

    private static void addOnce(List<UnsupportedReasonType> problems, UnsupportedReasonType problem) {
        if (!problems.contains(problem)) {
            problems.add(problem);
        }
    }

    /**
     * @return the top-level type of the summary that takes part in the sandbox decision, if there is exactly one
     */
    static Optional<TypeDeclaration> relevantType(Summary summary) {
        List<TypeDeclaration> relevant = summary.topLevelTypes().stream().filter(TypeDeclaration::isRelevant).toList();
        return relevant.size() == 1 ? Optional.of(relevant.getFirst()) : Optional.empty();
    }
}
