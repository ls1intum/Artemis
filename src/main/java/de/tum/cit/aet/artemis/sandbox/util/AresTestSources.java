package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
     * again from each of them.
     */
    private static final Pattern PACKAGE_DECLARATION = Pattern.compile("^[ \\t\\f]*+package\\s++([\\p{javaJavaIdentifierPart}.]++)\\s*+;", Pattern.MULTILINE);

    /** A type declaration; the keyword must not follow a dot, so {@code Foo.class} is no declaration. */
    private static final Pattern TYPE_DECLARATION = AresPolicyAnnotations.TYPE_DECLARATION;

    private static final String END_OF_IDENTIFIER = AresPolicyAnnotations.END_OF_IDENTIFIER;

    /** The type after {@code extends} in a header; its name may be qualified with whitespace or comments around each dot, e.g. {@code de.example . Base}. */
    private static final Pattern SUPERCLASS = Pattern.compile("^\\s*+(?:<[^{]*?>\\s*+)?extends\\s++(" + AresPolicyAnnotations.QUALIFIED_NAME + ")");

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

    /** An Ares annotation that registers the sandbox, but that the Security Framework does not manage. */
    private static final String UNSUPPORTED_ARES_MARKER = "JupiterAresTest";

    private static final String SECURITY_EXTENSION = "JupiterSecurityExtension";

    private static final String POLICY = "Policy";

    /** The simple names of the Ares annotations and the extension that a type of the same name in the package of a source may shadow. */
    private static final Set<String> ARES_SIMPLE_NAMES = Stream
            .of(Stream.of(POLICY, UNSUPPORTED_ARES_MARKER, SECURITY_EXTENSION), ARES_CLASS_MARKERS.stream(), ARES_METHOD_MARKERS.stream()).flatMap(Function.identity())
            .collect(Collectors.toUnmodifiableSet());

    /** The {@code .class} after a type name. */
    private static final String CLASS_LITERAL = "\\s*\\.\\s*class" + END_OF_IDENTIFIER;

    /**
     * The security extension registered directly, e.g. in {@code @ExtendWith(JupiterSecurityExtension.class)}, with or without its package, which may have
     * whitespace or comments around each dot.
     */
    private static final Pattern SECURITY_EXTENSION_USE = Pattern
            .compile("(" + AresPolicyAnnotations.packagePrefix(ARES_JUPITER_PACKAGE) + ")?" + SECURITY_EXTENSION + CLASS_LITERAL);

    private static final Pattern WHITESPACE = Pattern.compile("\\s");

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
     * @param policies         its own Ares {@code @Policy} annotations
     * @param registersSandbox whether it registers the Ares sandbox through {@code @Public} or {@code @Hidden} on the type or {@code @PublicTest} or
     *                             {@code @HiddenTest} on a method
     * @param containsTests    whether one of its methods is a JUnit or Ares test
     */
    record TypeDeclaration(String simpleName, String qualifiedName, List<String> superclass, List<AresPolicyAnnotations.Annotation> policies, boolean registersSandbox,
            boolean containsTests) {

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

    private record Declaration(int start, int bodyStart, int bodyEnd, boolean annotationType, String simpleName, @Nullable String superclass) {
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
        return analyze(path, source, Set.of());
    }

    /**
     * @param path            the path of the file relative to the repository root
     * @param source          the content of the file
     * @param repositoryTypes the qualified names of the top-level types of the repository that are named like an Ares annotation, see
     *                            {@link #aresNamedTopLevelTypes(String)}
     * @return how the file uses Ares
     */
    static Summary analyze(String path, String source, Set<String> repositoryTypes) {
        String masked = AresPolicyAnnotations.mask(source);
        JavaSourceIndex index = JavaSourceIndex.of(masked);
        int[] depth = braceDepths(masked);
        String packageName = packageName(masked);
        // A type of the file's own package shadows an Ares annotation of the same simple name that only a wildcard import provides (JLS 6.4.1).
        Set<String> packageTypes = ARES_SIMPLE_NAMES.stream().filter(name -> repositoryTypes.contains(qualify(packageName, name))).collect(Collectors.toSet());
        List<Declaration> declarations = topLevelDeclarations(masked, index, depth);
        List<UnsupportedReasonType> problems = new ArrayList<>();
        List<AresPolicyAnnotations.Annotation> annotations = AresPolicyAnnotations.find(source, packageTypes.contains(POLICY));

        List<List<AresPolicyAnnotations.Annotation>> policiesByType = policiesByType(annotations, declarations, depth, problems);
        boolean[] registers = new boolean[declarations.size()];
        boolean[] tests = new boolean[declarations.size()];
        markAresClassMarkers(masked, index, packageTypes, declarations, depth, registers, problems);
        markAresMethodMarkers(masked, index, packageTypes, declarations, depth, registers, tests, problems);
        if (!aresMarkerOffsets(masked, index, packageTypes, UNSUPPORTED_ARES_MARKER).isEmpty() || registersSecurityExtensionDirectly(masked, index, packageTypes)) {
            // Ares also registers its sandbox through these, but the Security Framework only manages tests that use @Public, @Hidden, @PublicTest or @HiddenTest.
            addOnce(problems, UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES);
        }
        markJUnitTests(masked, index, declarations, depth, tests, problems);

        List<TypeDeclaration> types = typeDeclarations(index, packageName, declarations, policiesByType, registers, tests);
        if (types.stream().filter(TypeDeclaration::isRelevant).count() > 1) {
            addOnce(problems, UnsupportedReasonType.MULTIPLE_TOP_LEVEL_TYPES);
        }
        return new Summary(path, List.copyOf(types), List.copyOf(problems), masked.contains(ARES_1_PACKAGE), aresApis(masked));
    }

    /**
     * @param source the content of a Java file
     * @return the qualified names of the top-level types of the file that have the simple name of an Ares annotation, e.g. {@code de.example.Policy}; with
     *         a wildcard import of Ares such a type shadows the Ares annotation in its whole package, not only in its own file
     */
    static List<String> aresNamedTopLevelTypes(String source) {
        if (ARES_SIMPLE_NAMES.stream().noneMatch(source::contains)) {
            return List.of();
        }
        String masked = AresPolicyAnnotations.mask(source);
        int[] depth = braceDepths(masked);
        String packageName = packageName(masked);
        return TYPE_DECLARATION.matcher(masked).results().filter(declaration -> depth[declaration.start()] == 0 && ARES_SIMPLE_NAMES.contains(declaration.group(2)))
                .map(declaration -> qualify(packageName, declaration.group(2))).toList();
    }

    /**
     * Assigns every {@code @Policy} annotation to the top-level type it annotates and records the annotations that annotate no such type.
     *
     * @return the annotations of each declaration, by its index
     */
    private static List<List<AresPolicyAnnotations.Annotation>> policiesByType(List<AresPolicyAnnotations.Annotation> annotations, List<Declaration> declarations, int[] depth,
            List<UnsupportedReasonType> problems) {
        List<List<AresPolicyAnnotations.Annotation>> policiesByType = new ArrayList<>();
        declarations.forEach(_ -> policiesByType.add(new ArrayList<>()));
        for (AresPolicyAnnotations.Annotation annotation : annotations) {
            if (!annotation.isEvaluable()) {
                addOnce(problems, UnsupportedReasonType.UNEVALUABLE_ARGUMENTS);
            }
            int owner = depth[annotation.start()] == 0 ? followingDeclaration(declarations, annotation.start()) : -1;
            if (owner < 0) {
                addOnce(problems, UnsupportedReasonType.POLICY_NOT_ON_TOP_LEVEL_TYPE);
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
     * Marks the declarations that register the sandbox through an Ares class marker.
     */
    private static void markAresClassMarkers(String masked, JavaSourceIndex index, Set<String> packageTypes, List<Declaration> declarations, int[] depth, boolean[] registers,
            List<UnsupportedReasonType> problems) {
        for (String marker : ARES_CLASS_MARKERS) {
            for (int offset : aresMarkerOffsets(masked, index, packageTypes, marker)) {
                int owner = depth[offset] == 0 ? followingDeclaration(declarations, offset) : -1;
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
    private static void markAresMethodMarkers(String masked, JavaSourceIndex index, Set<String> packageTypes, List<Declaration> declarations, int[] depth, boolean[] registers,
            boolean[] tests, List<UnsupportedReasonType> problems) {
        for (String marker : ARES_METHOD_MARKERS) {
            for (int offset : aresMarkerOffsets(masked, index, packageTypes, marker)) {
                int owner = enclosingDeclaration(declarations, offset, depth);
                if (owner >= 0) {
                    registers[owner] = true;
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
    private static void markJUnitTests(String masked, JavaSourceIndex index, List<Declaration> declarations, int[] depth, boolean[] tests, List<UnsupportedReasonType> problems) {
        JUNIT_TEST_MARKER_USES.forEach((simpleName, uses) -> {
            String qualifiedName = JUNIT_TEST_MARKERS.get(simpleName) + "." + simpleName;
            Matcher junitMarkers = uses.matcher(masked);
            while (junitMarkers.find()) {
                // A simple name that an import or a declaration of the file gives to another annotation does not make a test.
                if (junitMarkers.group(1) == null && !simpleNameMayReferTo(index, simpleName, qualifiedName, junitMarkers.start())) {
                    continue;
                }
                int owner = enclosingDeclaration(declarations, junitMarkers.start(), depth);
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
     * Java resolves a simple type name first to a type the file declares, then to a single-type import, and only then to a type of the package or of a
     * wildcard import (JLS 6.4.1, 7.5). Which types the package and the wildcard imports provide is not known here, so only the first two can rule a name out.
     * A member type that a class inherits from its supertype shadows the name in the body of the class as well (JLS 8.5), but the supertypes are not
     * known here either; such a name is read as the imported type, so a method is taken for a test, which can only make a test class unsupported.
     *
     * @return whether the simple name used at the offset may refer to the type with the qualified name
     */
    private static boolean simpleNameMayReferTo(JavaSourceIndex index, String simpleName, String qualifiedName, int offset) {
        for (String imported : index.importedTypes(simpleName)) {
            if (!imported.equals(qualifiedName)) {
                return false;
            }
        }
        return !index.isShadowedAt(simpleName, offset);
    }

    /**
     * @return the top-level types of the file, in the order of their declarations
     */
    private static List<TypeDeclaration> typeDeclarations(JavaSourceIndex sourceIndex, @Nullable String packageName, List<Declaration> declarations,
            List<List<AresPolicyAnnotations.Annotation>> policiesByType, boolean[] registers, boolean[] tests) {
        List<TypeDeclaration> types = new ArrayList<>();
        for (int index = 0; index < declarations.size(); index++) {
            Declaration declaration = declarations.get(index);
            String qualifiedName = qualify(packageName, declaration.simpleName());
            List<String> superclass = declaration.superclass() == null ? List.of() : resolveTypeName(sourceIndex, packageName, declaration.superclass());
            types.add(new TypeDeclaration(declaration.simpleName(), qualifiedName, superclass, List.copyOf(policiesByType.get(index)), registers[index], tests[index]));
        }
        return types;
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
    private static int[] braceDepths(String masked) {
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

    private static @Nullable String packageName(String masked) {
        Matcher matcher = PACKAGE_DECLARATION.matcher(masked);
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * The body of a top-level type opens before the next top-level declaration; otherwise its header would contain that declaration, which no type that
     * compiles has. Searching each body only up to the next declaration reads the source once, also one with very many declarations without a body.
     */
    private static List<Declaration> topLevelDeclarations(String masked, JavaSourceIndex index, int[] depth) {
        List<MatchResult> candidates = TYPE_DECLARATION.matcher(masked).results().filter(candidate -> depth[candidate.start()] == 0).toList();
        List<Declaration> declarations = new ArrayList<>();
        for (int candidate = 0; candidate < candidates.size(); candidate++) {
            MatchResult match = candidates.get(candidate);
            int next = candidate + 1 < candidates.size() ? candidates.get(candidate + 1).start() : masked.length();
            int bodyStart = bodyStart(masked, index, match.end(), next);
            if (bodyStart >= 0) {
                declarations.add(declaration(masked, index, match, bodyStart));
            }
        }
        return declarations;
    }

    /**
     * In a type header a brace only occurs within parentheses, as in the annotation argument of {@code implements @A({"note"}) Runnable} or a record
     * component, so the body opens at the first brace outside of them.
     *
     * @return the offset of the brace that opens the body of a type whose header lies between the offsets, or -1 if none does there
     */
    private static int bodyStart(String masked, JavaSourceIndex index, int from, int to) {
        for (int offset = from; offset < to; offset++) {
            char character = masked.charAt(offset);
            if (character == '{') {
                return offset;
            }
            if (character == '(') {
                int closing = index.closingBracket(offset);
                if (closing < 0 || closing >= to) {
                    return -1;
                }
                offset = closing;
            }
        }
        return -1;
    }

    /**
     * @param match     a match of {@link #TYPE_DECLARATION}
     * @param bodyStart the offset of the brace that opens the body of the matched type
     */
    private static Declaration declaration(String masked, JavaSourceIndex index, MatchResult match, int bodyStart) {
        int bodyEnd = index.closingBracket(bodyStart);
        String header = masked.substring(match.end(), bodyStart);
        Matcher superclass = SUPERCLASS.matcher(header);
        String superclassName = superclass.find() ? WHITESPACE.matcher(superclass.group(1)).replaceAll("") : null;
        return new Declaration(match.start(), bodyStart, bodyEnd < 0 ? masked.length() : bodyEnd, match.group(1).startsWith("@"), match.group(2), superclassName);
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
        if (name.contains(".")) {
            return List.of(name);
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
        boolean simpleNameIsAres = simpleNameRefersTo(index, packageTypes, SECURITY_EXTENSION, ARES_JUPITER_PACKAGE + "." + SECURITY_EXTENSION);
        boolean[] inExtendWith = extendWithArguments(masked, index);
        Matcher uses = SECURITY_EXTENSION_USE.matcher(masked);
        while (uses.find()) {
            // Only an argument of @ExtendWith registers the extension; the class literal elsewhere, e.g. in a field, does not.
            if (!inExtendWith[uses.start()]) {
                continue;
            }
            if (continuesAName(masked, uses.start())) {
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
        if (offset > 0 && Character.isJavaIdentifierPart(masked.charAt(offset - 1))) {
            return true;
        }
        int before = offset - 1;
        while (before >= 0 && Character.isWhitespace(masked.charAt(before))) {
            before--;
        }
        return before >= 0 && masked.charAt(before) == '.';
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
     * Reads the uses of JUnit's {@code @ExtendWith} once; an annotation of the same simple name that an import or a declaration of the file gives to another
     * type does not count.
     *
     * @return for each offset whether it lies in the argument list of an {@code @ExtendWith}
     */
    private static boolean[] extendWithArguments(String masked, JavaSourceIndex index) {
        int[] change = new int[masked.length() + 1];
        Matcher extendWith = EXTEND_WITH.matcher(masked);
        while (extendWith.find()) {
            if (extendWith.group(1) == null && !simpleNameMayReferTo(index, EXTEND_WITH_NAME, JUNIT_EXTENSION_PACKAGE + "." + EXTEND_WITH_NAME, extendWith.start())) {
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
     * name inherited from a supertype is not considered, see {@link #simpleNameMayReferTo}; for {@code @PublicTest} and {@code @HiddenTest} in the body
     * of a class this would take a method for an Ares test, but only if a supertype declares its own annotation of that name.
     *
     * @param packageTypes the simple names of the types the package of the file declares, as far as they are named like an Ares annotation
     * @return the offsets of the {@code @} of every use
     */
    private static List<Integer> aresMarkerOffsets(String masked, JavaSourceIndex index, Set<String> packageTypes, String simpleName) {
        String qualifiedName = ARES_JUPITER_PACKAGE + "." + simpleName;
        boolean simpleNameIsAres = simpleNameRefersTo(index, packageTypes, simpleName, qualifiedName);
        Matcher uses = MARKER_USES.get(simpleName).matcher(masked);
        List<Integer> offsets = new ArrayList<>();
        while (uses.find()) {
            boolean qualified = uses.group(1) != null;
            boolean simpleNameApplies = simpleNameIsAres && !AresPolicyAnnotations.followsADot(masked, uses.start());
            // A type of the same name that the file declares itself shadows the Ares one where it is in scope.
            if (qualified || (simpleNameApplies && !index.isShadowedAt(simpleName, uses.start()))) {
                offsets.add(uses.start());
            }
        }
        return offsets;
    }

    private static boolean simpleNameRefersTo(JavaSourceIndex index, Set<String> packageTypes, String simpleName, String qualifiedName) {
        List<String> imported = index.importedTypes(simpleName);
        boolean importsIt = imported.contains(qualifiedName);
        boolean importsOther = imported.stream().anyMatch(type -> !qualifiedName.equals(type));
        return importsIt || (!importsOther && !packageTypes.contains(simpleName) && index.importsOnDemand(ARES_JUPITER_PACKAGE));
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
