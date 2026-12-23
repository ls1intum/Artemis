package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Lists the test cases of the test classes of a tests repository, so instructors can assign single test cases to a security policy.
 * <p>
 * Like {@link AresTestSources}, it reads the sources without compiling them: comments and literals are masked first, then every method annotated with a
 * JUnit or Ares test annotation is a test case. The annotations between the test annotation and the method name, such as {@code @Timeout(5)} or
 * {@code @DisplayName("...")}, are skipped together with their arguments.
 */
final class AresTestCases {

    private static final String JUPITER_API = "org.junit.jupiter.api";

    private static final String ARES_JUPITER_API = "de.tum.cit.ase.ares.api.jupiter";

    private static final String JQWIK_API = "net.jqwik.api";

    /**
     * The annotations that make a method a test case: JUnit Jupiter, the Ares markers and jqwik, by their simple name, with the package each one is declared
     * in.
     */
    private static final Map<String, String> TEST_ANNOTATION_PACKAGES = Map.of("Test", JUPITER_API, "RepeatedTest", JUPITER_API, "TestFactory", JUPITER_API, "TestTemplate",
            JUPITER_API, "ParameterizedTest", "org.junit.jupiter.params", "PublicTest", ARES_JUPITER_API, "HiddenTest", ARES_JUPITER_API, "Property", JQWIK_API, "Example",
            JQWIK_API);

    /** The simple names of the test annotations as alternatives of a regular expression. */
    private static final String TEST_ANNOTATION_NAMES = String.join("|", TEST_ANNOTATION_PACKAGES.keySet());

    /**
     * A use of an annotation with the simple name of a test annotation, group 1 being its qualifier and group 2 its simple name. The qualifier repeats
     * possessively, so long qualified names do not grow the stack; giving back a qualifier part could only match a nested type such as {@code @Test.Inner},
     * which is no test annotation. The name must end after the test annotation, so {@code @Test$Tag} is no test annotation either.
     */
    private static final Pattern TEST_ANNOTATION = Pattern.compile("@\\s*((?:[\\w$]+\\s*\\.\\s*)*+)(" + TEST_ANNOTATION_NAMES + ")(?!\\p{javaJavaIdentifierPart})");

    /** The modifiers of a method that may precede its type parameters. Masked comments and literals cannot contain them. */
    private static final Pattern METHOD_MODIFIERS = Pattern
            .compile("(?:\\s*+(?:public|protected|private|static|final|abstract|synchronized|native|strictfp|default)(?!\\p{javaJavaIdentifierPart}))*+\\s*+");

    /** The erasure of a type variable without a bound. */
    private static final String OBJECT = "java.lang.Object";

    /** The name of any annotation, also a qualified one. Its parts repeat possessively, so long qualified names do not grow the stack. */
    private static final Pattern ANNOTATION_NAME = Pattern
            .compile("@\\s*+\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+(?:\\s*+\\.\\s*+\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+)*+");

    /** A complete Java identifier, also with letters outside ASCII, that is followed by an opening parenthesis. */
    private static final Pattern IDENTIFIER_BEFORE_PARENTHESIS = Pattern
            .compile("(?<!\\p{javaJavaIdentifierPart})(\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*)\\s*\\(");

    /** The start of a nested type declaration. A record names its components in parentheses after its name, which would otherwise look like a method. */
    private static final Pattern TYPE_DECLARATION = Pattern.compile("(?<!\\p{javaJavaIdentifierPart})(?:class|interface|enum|record)\\s+\\p{javaJavaIdentifierStart}");

    private static final Set<String> NOT_METHOD_NAMES = Set.of("if", "for", "while", "switch", "catch", "synchronized", "return", "new");

    /**
     * The words that precede a call or the header of a record rather than the name of a declared method, whose return type would stand there. A record
     * names its components in parentheses after its name, like a method its parameters.
     */
    private static final Set<String> NOT_A_RETURN_TYPE = Set.of("new", "return", "throw", "else", "case", "assert", "yield", "instanceof", "record");

    private static final String THROWS_KEYWORD = "throws";

    /** A modifier that lets a subclass in another package override a method. Masked comments and literals cannot contain it. */
    static final Pattern VISIBLE_IN_OTHER_PACKAGES = Pattern.compile("(?<!\\p{javaJavaIdentifierPart})(?:public|protected)(?!\\p{javaJavaIdentifierPart})");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private static final Set<String> PRIMITIVE_TYPES = Set.of("boolean", "byte", "char", "short", "int", "long", "float", "double");

    /** Marks a simple type name in a {@link TestSignature} that may refer to a type of the package, of {@code java.lang} or of a wildcard import. */
    static final char UNRESOLVED_TYPE = '?';

    /** Marks an unresolved bound of the header of a top-level type, e.g. {@code ?^Payload}, whose name no member type shadows, see {@link RestorationKeys}. */
    static final char HEADER_TYPE = '^';

    /** Marks a parameter type that a single-type import resolves in {@link TestSignature#importMarkedText()}. */
    static final char IMPORT_MARK = '!';

    /** Marks an import in {@link TestSignature#importMarkedText()} as a single-static one, which may import a field or a method instead of a type. */
    static final String STATIC_MARK = "static ";

    /** Separates the members in {@link TestSignature#importMarkedText()} that several single-static imports of the same simple name import. */
    static final String STATIC_SEPARATOR = "&";

    /** The name of an explicit receiver parameter, e.g. {@code runs(SortingTest this)}, which is no formal parameter and so no part of the signature. */
    private static final Pattern RECEIVER_PARAMETER = Pattern.compile("(?<!\\p{javaJavaIdentifierPart})this\\s*+$");

    /** The modifier {@code final} of a parameter. */
    private static final Pattern FINAL_MODIFIER = Pattern.compile("(?<!\\p{javaJavaIdentifierPart})final(?!\\p{javaJavaIdentifierPart})");

    /**
     * The name of a parameter at the end of its declaration, with the brackets of an array declared after the name, e.g. {@code values[]} or
     * {@code values[] []}. It starts only at the start of a name and repeats possessively, so its search stays linear.
     */
    private static final Pattern PARAMETER_NAME = Pattern
            .compile("(?<!\\p{javaJavaIdentifierPart})\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+\\s*+((?:\\[\\s*+]\\s*+)*+)$");

    private AresTestCases() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * @param source   the content of a Java file
     * @param typeName the simple name of a top-level type of the file
     * @return the names of the test methods the type declares, in the order of the source, each once
     */
    static List<String> testCases(String source, String typeName) {
        return testCases(source, typeName, AresTestSources.RepositoryTypes.NONE);
    }

    /**
     * @param source          the content of a Java file
     * @param typeName        the simple name of a top-level type of the file
     * @param repositoryTypes the annotation types of the repository that make a method a test, see {@link ComposedTestAnnotations#find}, and the types that
     *                            shadow a test annotation in their package
     * @return the names of the test methods the type declares, in the order of the source, each once
     */
    static List<String> testCases(String source, String typeName, AresTestSources.RepositoryTypes repositoryTypes) {
        return new ArrayList<>(testAnnotationOffsets(source, typeName, repositoryTypes).keySet());
    }

    /**
     * @param source          the content of a Java file
     * @param typeName        the simple name of a top-level type of the file
     * @param repositoryTypes see {@link #testCases(String, String, AresTestSources.RepositoryTypes)}
     * @return whether a type nested in the type declares a test method, e.g. a jqwik group or a JUnit {@code @Nested} class; such tests follow the class
     *         annotation, since no {@code @Policy} may go on them
     */
    static boolean hasNestedTests(String source, String typeName, AresTestSources.RepositoryTypes repositoryTypes) {
        return testMethods(source, typeName, repositoryTypes).nested();
    }

    /**
     * @param source   the content of a Java file
     * @param typeName the simple name of a top-level type of the file
     * @return for each test method the type declares, in the order of the source, the offset of its first test annotation; a new annotation of the method
     *         goes before it
     */
    static Map<String, Integer> testAnnotationOffsets(String source, String typeName) {
        return testAnnotationOffsets(source, typeName, AresTestSources.RepositoryTypes.NONE);
    }

    /**
     * Like {@link #testAnnotationOffsets(String, String)}, also for the methods that an annotation type of the repository makes tests.
     *
     * @param repositoryTypes the annotation types of the repository that make a method a test, see {@link ComposedTestAnnotations#find}, and the types that
     *                            shadow a test annotation in their package
     */
    static Map<String, Integer> testAnnotationOffsets(String source, String typeName, AresTestSources.RepositoryTypes repositoryTypes) {
        return testMethods(source, typeName, repositoryTypes).offsets();
    }

    /**
     * @param source   the content of a Java file
     * @param typeName the simple name of a top-level type of the file
     * @return the names of the test cases that more than one test method of the type has, e.g. {@code @Test void check()} and
     *         {@code @ParameterizedTest void check(int)}: an entry {@code Class#check} cannot name one of them, so they cannot be assigned one by one
     */
    static Set<String> overloadedTestCases(String source, String typeName) {
        return overloadedTestCases(source, typeName, AresTestSources.RepositoryTypes.NONE);
    }

    /**
     * Like {@link #overloadedTestCases(String, String)}, also for the methods that an annotation type of the repository makes tests.
     *
     * @param repositoryTypes the annotation types of the repository that make a method a test, see {@link ComposedTestAnnotations#find}, and the types that
     *                            shadow a test annotation in their package
     */
    static Set<String> overloadedTestCases(String source, String typeName, AresTestSources.RepositoryTypes repositoryTypes) {
        return testMethods(source, typeName, repositoryTypes).overloaded();
    }

    /**
     * @param masked       the masked content of a Java file
     * @param declarations the declarations of its top-level types, see {@link AresTestSources#topLevelDeclarations(String, JavaSourceIndex, int[])}
     * @param depth        its brace depths, see {@link AresTestSources#braceDepths(String)}
     * @return the offsets of the names of the test method declarations of the top-level types whose name no other test method of the same type has, so that
     *         an annotation is matched to the declaration it is on: not to a name that a method that is no test may share with a test, and not to a name
     *         that several test methods of a type share, because an entry {@code Class#method} could not tell them apart
     */
    static Set<Integer> uniqueTestDeclarationOffsets(String masked, JavaSourceIndex index, List<AresTestSources.Declaration> declarations, int[] depth,
            AresTestSources.RepositoryTypes repositoryTypes) {
        // The bodies of the top-level types do not overlap, so only the last one that starts before an offset can contain it.
        TreeMap<Integer, AresTestSources.Declaration> typesByBodyStart = new TreeMap<>();
        declarations.forEach(declaration -> typesByBodyStart.put(declaration.bodyStart(), declaration));
        // A test method of another top-level type of the file with the same name is another test case, so the names are counted per type.
        Map<Integer, Map<String, List<Integer>>> offsetsByTypeAndName = new HashMap<>();
        testSignatures(masked, index, repositoryTypes).forEach((offset, signature) -> {
            Map.Entry<Integer, AresTestSources.Declaration> type = typesByBodyStart.floorEntry(offset);
            if (type != null && AresTestSources.isDeclaredInBody(type.getValue(), offset, depth)) {
                offsetsByTypeAndName.computeIfAbsent(type.getKey(), _ -> new HashMap<>()).computeIfAbsent(signature.name(), _ -> new ArrayList<>()).add(offset);
            }
        });
        Set<Integer> offsets = new HashSet<>();
        offsetsByTypeAndName.values().forEach(offsetsByName -> offsetsByName.values().stream().filter(sameName -> sameName.size() == 1).forEach(offsets::addAll));
        return offsets;
    }

    /**
     * What decides whether a method of a subclass overrides a test method: the name and the erased types of its parameters, and its visibility.
     *
     * @param name                   the name of the method
     * @param text                   the name with the erased parameter types, e.g. {@code check(int,java.util.List,?String[])}: qualified where the
     *                                   source writes or imports them qualified, and marked with {@code ?} where the simple name may refer to a type of
     *                                   the package, of {@code java.lang}, of a wildcard import or of the file itself
     * @param visibleInOtherPackages whether it is public or protected, so that a subclass in another package overrides it, too
     * @param importedNames          the first names of the type names whose meaning a member type in scope of the class would change: the simple names
     *                                   that only a single-type import resolves, and the packages that start a qualified name, e.g. {@code a} in
     *                                   {@code a.Inner}
     * @param wildcardImports        the packages and types whose members the file imports on demand, sorted, e.g. {@code java.util} or
     *                                   {@code static example.Markers}; a simple name marked with {@code ?} may name a type of one of them
     * @param importMarkedText       the text with each parameter type that a single-type import resolves written as its simple name and the import, e.g.
     *                                   {@code sorts(!Date=java.util.Date!)}, so that a member type in scope that shadows the import can take its place, see
     *                                   {@link RestorationKeys}
     */
    record TestSignature(String name, String text, boolean visibleInOtherPackages, Set<String> importedNames, List<String> wildcardImports, String importMarkedText) {

        TestSignature(String name, String text, boolean visibleInOtherPackages, Set<String> importedNames) {
            this(name, text, visibleInOtherPackages, importedNames, List.of(), text);
        }

        /**
         * @return whether a parameter type is a simple name that the file does not resolve itself, so the same text in another file, also of the same
         *         package, may name another type, e.g. through another wildcard import
         */
        boolean dependsOnPackage() {
            return text.indexOf(UNRESOLVED_TYPE) >= 0;
        }
    }

    /**
     * How the file names the types of the parameters where a method is declared.
     *
     * @param resolve   the qualified name of a simple type name: the type of a single-type import unless a type of the file shadows it; null if it is unknown
     * @param isPackage whether the first name of a qualified type name names a package, see {@link #isPackageName}
     */
    private record TypeNames(UnaryOperator<String> resolve, Predicate<String> isPackage) {
    }

    /**
     * @param masked the masked content of a Java file
     * @return the signatures of its test method declarations, by the offset of their names
     */
    static Map<Integer, TestSignature> testSignatures(String masked, JavaSourceIndex index) {
        return testSignatures(masked, index, AresTestSources.RepositoryTypes.NONE);
    }

    /**
     * @param masked          the masked content of a Java file
     * @param repositoryTypes the annotation types of the repository that make a method a test, see {@link ComposedTestAnnotations#find}, and the types that
     *                            shadow a test annotation in their package
     * @return the signatures of its test method declarations, by the offset of their names
     */
    static Map<Integer, TestSignature> testSignatures(String masked, JavaSourceIndex index, AresTestSources.RepositoryTypes repositoryTypes) {
        Map<Integer, TestSignature> signatures = new HashMap<>();
        ImportedTypes imported = ImportedTypes.of(masked);
        List<String> wildcardImports = AresPolicyAnnotations.allWildcardImports(masked);
        TypeVariableScopes typeVariableScopes = TypeVariableScopes.in(masked, index);
        MethodsAfterAnnotations methods = new MethodsAfterAnnotations(masked);
        for (MatchResult annotation : testAnnotations(masked, index, repositoryTypes)) {
            MatchResult method = methods.after(annotation);
            if (method != null && !signatures.containsKey(method.start(1))) {
                signatures.put(method.start(1), signature(masked, index, memberStart(masked, annotation.start()), method, imported, wildcardImports, typeVariableScopes));
            }
        }
        return signatures;
    }

    /**
     * The signatures of all method declarations, also of those without a test annotation: JUnit runs no test method that a subclass overrides, whether or not
     * the override is a test itself. A name followed by a parenthesis declares a method if a return type precedes it and a body, a {@code throws} clause or,
     * for an abstract method, a semicolon follows the parameters; a call has none of these, e.g. after {@code new}, {@code return}, a dot or an arrow. A
     * constructor has no return type and overrides nothing, so it is no method, also if a test method of a superclass has its name. The dimensions of an
     * array that the method returns may follow the parameters, e.g. {@code DynamicTest checks()[]}.
     *
     * @param masked the masked content of a Java file
     * @return the signatures of its method declarations, by the offset of their names
     */
    static Map<Integer, TestSignature> methodSignatures(String masked, JavaSourceIndex index) {
        Map<Integer, TestSignature> signatures = new HashMap<>();
        ImportedTypes imported = ImportedTypes.of(masked);
        List<String> wildcardImports = AresPolicyAnnotations.allWildcardImports(masked);
        TypeVariableScopes typeVariableScopes = TypeVariableScopes.in(masked, index);
        Matcher method = IDENTIFIER_BEFORE_PARENTHESIS.matcher(masked);
        while (method.find()) {
            if (isMethodDeclaration(masked, index, method)) {
                signatures.put(method.start(1),
                        signature(masked, index, memberStart(masked, method.start(1)), method.toMatchResult(), imported, wildcardImports, typeVariableScopes));
            }
        }
        return signatures;
    }

    /**
     * @param method a name followed by a parenthesis, see {@link #IDENTIFIER_BEFORE_PARENTHESIS}
     * @return whether the name is declared as a method there, see {@link #methodSignatures(String, JavaSourceIndex)}
     */
    private static boolean isMethodDeclaration(String masked, JavaSourceIndex index, Matcher method) {
        if (NOT_METHOD_NAMES.contains(method.group(1)) || NOT_A_RETURN_TYPE.contains(wordBefore(masked, method.start(1)))) {
            return false;
        }
        int before = method.start(1) - 1;
        while (before >= 0 && Character.isWhitespace(masked.charAt(before))) {
            before--;
        }
        boolean typeBefore = before >= 0 && (Character.isJavaIdentifierPart(masked.charAt(before)) || masked.charAt(before) == ']'
                || (masked.charAt(before) == '>' && (before == 0 || masked.charAt(before - 1) != '-')));
        int close = index.closingBracket(method.end() - 1);
        if (!typeBefore || close < 0) {
            return false;
        }
        int after = skipDimensions(masked, index, close + 1);
        boolean declares = after < masked.length() && (masked.charAt(after) == '{' || masked.charAt(after) == ';' || masked.startsWith(THROWS_KEYWORD, after));
        return declares && hasReturnType(masked, method.start(1));
    }

    /**
     * @param declaration the offset of the name of a declaration with parameters
     * @return whether a return type precedes the name, after the annotations, the modifiers and the type parameters of the declaration: a method has one,
     *         also if it has the name of its class, a constructor has none
     */
    private static boolean hasReturnType(String masked, int declaration) {
        String header = METHOD_MODIFIERS.matcher(withoutAnnotations(masked.substring(memberStart(masked, declaration), declaration))).replaceFirst("");
        // A call is no declaration: one in the initializer of a field, e.g. the checks() of Stream<DynamicTest> all = this.<String>checks(), whose header
        // holds an assignment, or one with explicit type arguments, e.g. this.<String>checks(), whose header ends with them after a dot.
        if (header.indexOf('=') >= 0 || endsWithTypeArgumentsOfACall(header)) {
            return false;
        }
        return !(header.startsWith("<") ? header.substring(TypeVariableScopes.typeParameterList(header).length()) : header).isBlank();
    }

    /** Whether a header ends with type arguments after a dot, e.g. {@code this.<String>} of {@code this.<String>checks()}, also nested ones. */
    private static boolean endsWithTypeArgumentsOfACall(String header) {
        int end = header.stripTrailing().length() - 1;
        if (end < 0 || header.charAt(end) != '>') {
            return false;
        }
        int depth = 0;
        for (int index = end; index >= 0; index--) {
            char character = header.charAt(index);
            if (character == '>') {
                depth++;
            }
            else if (character == '<') {
                depth--;
            }
            if (depth == 0) {
                String before = header.substring(0, index).stripTrailing();
                return before.endsWith(".");
            }
        }
        return false;
    }

    /**
     * @return the offset after the array dimensions that may follow the parameters of a method, e.g. in {@code DynamicTest checks()[]}, with the type
     *         annotations of the dimensions, e.g. in {@code DynamicTest checks() @Checked []}, and the whitespace around them
     */
    private static int skipDimensions(String masked, JavaSourceIndex index, int offset) {
        int position = offset;
        while (position < masked.length()) {
            char character = masked.charAt(position);
            if (Character.isWhitespace(character) || character == '[' || character == ']') {
                position++;
            }
            else if (character == '@') {
                int afterAnnotation = skipAnnotation(masked, index, position);
                // Only a dimension follows a type annotation there; anything else is no method declaration this reads.
                int next = skipWhitespace(masked, afterAnnotation);
                if (afterAnnotation == position || next >= masked.length() || (masked.charAt(next) != '[' && masked.charAt(next) != '@')) {
                    return position;
                }
                position = afterAnnotation;
            }
            else {
                break;
            }
        }
        return position;
    }

    /**
     * @param at the offset of the {@code @} of an annotation
     * @return the offset after its name, which may be qualified, and its arguments; the offset itself if no name follows or its arguments are not closed
     */
    private static int skipAnnotation(String masked, JavaSourceIndex index, int at) {
        int position = at + 1;
        while (true) {
            int nameStart = skipWhitespace(masked, position);
            int nameEnd = nameStart;
            while (nameEnd < masked.length() && Character.isJavaIdentifierPart(masked.charAt(nameEnd))) {
                nameEnd++;
            }
            if (nameEnd == nameStart) {
                return at;
            }
            position = nameEnd;
            int next = skipWhitespace(masked, position);
            if (next < masked.length() && masked.charAt(next) == '.') {
                position = next + 1;
                continue;
            }
            if (next < masked.length() && masked.charAt(next) == '(') {
                int close = index.closingBracket(next);
                return close < 0 ? at : close + 1;
            }
            return position;
        }
    }

    /**
     * @return the word that ends right before the offset, after any whitespace; empty if another character precedes it
     */
    private static String wordBefore(String masked, int offset) {
        int end = offset;
        while (end > 0 && Character.isWhitespace(masked.charAt(end - 1))) {
            end--;
        }
        int start = end;
        while (start > 0 && Character.isJavaIdentifierPart(masked.charAt(start - 1))) {
            start--;
        }
        return masked.substring(start, end);
    }

    /**
     * @param memberStart the offset where the declaration of the method starts, before its annotations and modifiers, see {@link #memberStart(String, int)}
     * @param method      the name of the method and its opening parenthesis, see {@link #methodAfter(String, int)}
     */
    private static TestSignature signature(String masked, JavaSourceIndex index, int memberStart, MatchResult method, ImportedTypes imported, List<String> wildcardImports,
            TypeVariableScopes typeVariableScopes) {
        int close = index.closingBracket(method.end() - 1);
        String parameters = masked.substring(method.end(), close < 0 ? masked.length() : close);
        boolean visible = VISIBLE_IN_OTHER_PACKAGES.matcher(masked.substring(memberStart, method.start(1))).find();
        int declaration = method.start(1);
        // The type parameters of the method itself precede its return type.
        String header = masked.substring(memberStart, declaration);
        // Only the declared type parameters are type variables, not a type their bounds or the return type refer to, e.g. Payload in List<Payload>.
        Map<String, String> methodBounds = methodTypeParameterBounds(header);
        Set<String> typeVariables = new HashSet<>(methodBounds.keySet());
        // The bounds of each scope, outermost first, so a type variable of a member type shadows one of the type around it, and one of the method both. A
        // bound is resolved in the scope that declares its type variable, so a method type variable does not shadow the one a class bound refers to.
        List<Map<String, String>> bounds = new ArrayList<>();
        Set<Integer> headers = new HashSet<>();
        typeVariableScopes.around(declaration).forEach(scope -> {
            typeVariables.addAll(scope.names());
            if (scope.topLevel()) {
                headers.add(bounds.size());
            }
            bounds.add(scope.bounds());
        });
        bounds.add(methodBounds);
        Erasures erasures = new Erasures(index, bounds, headers, declaration, imported, typeVariables);
        Set<String> importedNames = new HashSet<>();
        UnaryOperator<String> resolve = simpleName -> {
            if (typeVariables.contains(simpleName)) {
                // A type variable erases to its leftmost bound; a name that only may be a type variable stays unresolved.
                return erasures.of(simpleName, importedNames, false);
            }
            String resolved = importedType(index, simpleName, declaration, imported, typeVariables);
            if (resolved != null) {
                importedNames.add(simpleName);
            }
            return resolved;
        };
        TypeNames names = new TypeNames(resolve, name -> isPackageName(index, name, declaration, typeVariables, importedNames));
        String text = method.group(1) + "(" + parameterTypes(parameters, names) + ")";
        UnaryOperator<String> markImports = simpleName -> {
            if (typeVariables.contains(simpleName)) {
                return erasures.of(simpleName, importedNames, true);
            }
            String resolved = resolve.apply(simpleName);
            return resolved != null ? IMPORT_MARK + simpleName + "=" + imported.marked(simpleName) + IMPORT_MARK : null;
        };
        String importMarkedText = method.group(1) + "(" + parameterTypes(parameters, new TypeNames(markImports, names.isPackage())) + ")";
        return new TestSignature(method.group(1), text, visible, Set.copyOf(importedNames), wildcardImports, importMarkedText);
    }

    /**
     * @return the offset after the semicolon or brace that ends the member before the offset; a brace within the arguments of an annotation, e.g.
     *         {@code @ValueSource(ints = { 1 })}, ends no member
     */
    static int memberStart(String masked, int offset) {
        int parentheses = 0;
        for (int position = offset - 1; position >= 0; position--) {
            char character = masked.charAt(position);
            if (character == ')') {
                parentheses++;
            }
            else if (character == '(') {
                parentheses--;
            }
            else if (parentheses <= 0 && (character == ';' || character == '{' || character == '}')) {
                return position + 1;
            }
        }
        return 0;
    }

    /**
     * The uses of test annotations in a source. A qualified name must name the package of the annotation, e.g. {@code @org.junit.jupiter.api.Test}, so a
     * marker such as {@code @example.Test} is no test annotation. A simple name refers to the test annotation unless the file declares a type of that name
     * where it is used or imports one from another package; which types a wildcard import provides is unknown, so it is assumed to be the test annotation.
     *
     * @param masked          the masked content of a Java file
     * @param repositoryTypes the annotation types of the repository that make a method a test, see {@link ComposedTestAnnotations#find}, and the types that
     *                            shadow a test annotation in their package; the former are read by
     *                            their simple name, whatever package declares them
     * @return the matches of {@link #TEST_ANNOTATION} that are test annotations, and the uses of the composed ones, in the order of the source
     */
    private static List<MatchResult> testAnnotations(String masked, JavaSourceIndex index, AresTestSources.RepositoryTypes repositoryTypes) {
        ImportedTypes imported = ImportedTypes.of(masked);
        Set<String> composedTests = repositoryTypes.composedTests();
        // A type of the package of the file shadows a test annotation that only a wildcard import provides, e.g. a de.example.Test (JLS 6.4.1).
        String packagePrefix = Objects.toString(AresTestSources.packageName(masked), "");
        Predicate<String> declaredInPackage = name -> repositoryTypes.shadowing().contains(packagePrefix.isEmpty() ? name : packagePrefix + "." + name);
        List<MatchResult> annotations = new ArrayList<>(
                TEST_ANNOTATION.matcher(masked).results().filter(annotation -> namesTestAnnotation(annotation, index, imported, declaredInPackage)).toList());
        if (!composedTests.isEmpty()) {
            ComposedTestAnnotations.ANNOTATION_USE.matcher(masked).results().filter(composed -> composedTests.contains(composed.group(2))).forEach(annotations::add);
            annotations.sort(Comparator.comparingInt(MatchResult::start));
        }
        return annotations;
    }

    /**
     * @param annotation        a match of {@link #TEST_ANNOTATION}
     * @param imported          the types that the single-type imports of the file name, by simple name
     * @param declaredInPackage whether the package of the file declares a type of a simple name
     * @return whether the annotation names the test annotation of its name, see {@link #testAnnotations}
     */
    private static boolean namesTestAnnotation(MatchResult annotation, JavaSourceIndex index, ImportedTypes imported, Predicate<String> declaredInPackage) {
        String name = annotation.group(2);
        String qualifier = WHITESPACE.matcher(annotation.group(1)).replaceAll("");
        String expected = TEST_ANNOTATION_PACKAGES.get(name) + "." + name;
        if (!qualifier.isEmpty()) {
            return (qualifier + name).equals(expected);
        }
        if (index.isShadowedAt(name, annotation.start())) {
            return false;
        }
        String importedType = imported.get(name);
        return importedType != null ? importedType.equals(expected) : !declaredInPackage.test(name);
    }

    /**
     * @return the masked text without its annotations and their arguments, also nested ones such as {@code @Wrap(@Flag(true))}, each replaced by a space
     */
    static String withoutAnnotations(String masked) {
        StringBuilder text = new StringBuilder();
        int position = 0;
        while (position < masked.length()) {
            Matcher name = ANNOTATION_NAME.matcher(masked).region(position, masked.length());
            if (masked.charAt(position) == '@' && name.lookingAt()) {
                position = skipArguments(masked, skipWhitespace(masked, name.end()));
                text.append(' ');
            }
            else {
                text.append(masked.charAt(position));
                position++;
            }
        }
        return text.toString();
    }

    /**
     * @param header the masked header of a method up to its name, with its annotations, modifiers, type parameters and return type
     * @return the bounds of the type variables the method declares, see {@link TypeVariableScopes#typeParameterBounds(String)}
     */
    private static Map<String, String> methodTypeParameterBounds(String header) {
        String withoutModifiers = METHOD_MODIFIERS.matcher(withoutAnnotations(header)).replaceFirst("");
        return withoutModifiers.startsWith("<") ? TypeVariableScopes.typeParameterBounds(TypeVariableScopes.typeParameterList(withoutModifiers)) : Map.of();
    }

    /**
     * The scopes of the type variables where a method is declared.
     *
     * @param bounds        the bounds of the type variables of each scope around the method, the outermost first and the method last
     * @param headers       the scopes that the header of a top-level type declares, see {@link TypeVariableScopes.TypeVariableScope#topLevel()}
     * @param offset        where the method is declared
     * @param typeVariables the type variables in scope at the method
     */
    private record Erasures(JavaSourceIndex index, List<Map<String, String>> bounds, Set<Integer> headers, int offset, ImportedTypes imported, Set<String> typeVariables) {

        /**
         * The erasure of a type variable where the method is declared: its leftmost bound, qualified like a parameter type, or {@code java.lang.Object}
         * without a bound. A bound that is another type variable is followed to its own bound in the scope that declares the bound, e.g. {@code Number} for
         * {@code T} with {@code <U extends Number, T extends U>}, also if a method declares another {@code U}. A bound in the header of a top-level type is read
         * without member types, which are not in scope there: it names the type of its import unmarked, or else is marked with {@link #HEADER_TYPE} in the marked text.
         *
         * @param markImports whether a bound that a single-type import resolves is marked like in {@link TestSignature#importMarkedText()}
         * @return the qualified erasure; a bound the file does not resolve, e.g. a type of the package, marked with {@link #UNRESOLVED_TYPE}; null for a name
         *         that only may be a type variable, or for bounds that refer to each other
         */
        @Nullable
        String of(String typeVariable, Set<String> importedNames, boolean markImports) {
            Set<String> followed = new HashSet<>();
            String variable = typeVariable;
            int scope = declaringScope(bounds, variable, bounds.size() - 1);
            while (scope >= 0 && followed.add(scope + ":" + variable)) {
                String bound = bounds.get(scope).get(variable);
                if (bound.isEmpty()) {
                    return OBJECT;
                }
                String firstName = firstNameOf(bound);
                int boundScope = declaringScope(bounds, firstName, scope);
                if (boundScope < 0) {
                    return erasureOf(bound, scope, importedNames, markImports);
                }
                variable = firstName;
                scope = boundScope;
            }
            return null;
        }

        /**
         * @param bound a bound that is no type variable of the scopes up to the one that declares it
         * @param scope the scope that declares the bound, where it is read: a type variable of an inner scope, e.g. of the method, does not shadow an import
         *                  there
         * @return the erasure of the bound, see {@link #of}
         */
        private String erasureOf(String bound, int scope, Set<String> importedNames, boolean markImports) {
            String firstName = firstNameOf(bound);
            String rest = bound.substring(firstName.length());
            Set<String> inScope = scope == bounds.size() - 1 ? typeVariables : variablesUpTo(bounds, scope);
            if (headers.contains(scope)) {
                return headerErasureOf(bound, firstName, inScope, markImports);
            }
            String resolved = importedType(index, firstName, offset, imported, inScope);
            if (resolved != null) {
                importedNames.add(firstName);
                return markImports ? IMPORT_MARK + firstName + "=" + imported.marked(firstName) + IMPORT_MARK + rest : resolved + rest;
            }
            // A bound the file does not resolve, e.g. Number of java.lang or a type of the package, stays marked as such, so the erasure still names it.
            boolean qualified = bound.length() > firstName.length();
            return qualified && isPackageName(index, firstName, offset, inScope, importedNames) ? bound : UNRESOLVED_TYPE + bound;
        }

        /**
         * No type the file declares is in scope in the header of a top-level type, so an import holds there and its name is no member type.
         *
         * @return the erasure of a bound in the header of a top-level type, see {@link #of}
         */
        private String headerErasureOf(String bound, String firstName, Set<String> inScope, boolean markImports) {
            String resolved = inScope.contains(firstName) ? null : imported.get(firstName);
            if (resolved != null) {
                String rest = bound.substring(firstName.length());
                // A static import may import a field or a method, which only the repository tells, so it is marked, with the mark of the header.
                return markImports && imported.isStatic(firstName) ? "" + IMPORT_MARK + HEADER_TYPE + firstName + "=" + imported.marked(firstName) + IMPORT_MARK + rest
                        : resolved + rest;
            }
            // A package name stays as it is written; another name, e.g. Number of java.lang or a type of the package, is resolved without member types.
            boolean qualified = bound.length() > firstName.length();
            if (qualified && Character.isLowerCase(firstName.charAt(0)) && !inScope.contains(firstName)) {
                return bound;
            }
            return UNRESOLVED_TYPE + (markImports ? String.valueOf(HEADER_TYPE) : "") + bound;
        }

        /** @return the first name of a type name, e.g. {@code java} of {@code java.util.Date} */
        private static String firstNameOf(String bound) {
            int dot = bound.indexOf('.');
            return dot < 0 ? bound : bound.substring(0, dot);
        }

        /** @return the type variables that the scopes up to the given one declare */
        private static Set<String> variablesUpTo(List<Map<String, String>> bounds, int innermost) {
            Set<String> variables = new HashSet<>();
            bounds.subList(0, innermost + 1).forEach(scope -> variables.addAll(scope.keySet()));
            return variables;
        }

        /** @return the innermost scope up to the given one that declares the type variable; -1 if none does */
        private static int declaringScope(List<Map<String, String>> bounds, String variable, int innermost) {
            for (int scope = innermost; scope >= 0; scope--) {
                if (bounds.get(scope).containsKey(variable)) {
                    return scope;
                }
            }
            return -1;
        }
    }

    /**
     * Whether the first name of a qualified type name that no import resolves names a package, e.g. {@code a} in {@code a.Inner}: by the Java naming
     * conventions, a package is in lower case, and no type variable and no type that the file declares in scope has the name, e.g. no member type
     * {@code a}. A member type that the class inherits from another file would change the meaning as well, so the name is recorded with the names that only
     * an import resolves, see {@link TestSignature#importedNames()}.
     *
     * @param offset where the type name is used
     */
    private static boolean isPackageName(JavaSourceIndex index, String firstName, int offset, Set<String> typeVariables, Set<String> importedNames) {
        if (!Character.isLowerCase(firstName.charAt(0)) || typeVariables.contains(firstName) || index.isShadowedAt(firstName, offset)) {
            return false;
        }
        importedNames.add(firstName);
        return true;
    }

    /**
     * @return the type a single-type import gives the simple name where the method at the offset is declared; null if a type the file declares there, e.g. a
     *         member type, or a type variable shadows the import, or if there is no import
     */
    private static @Nullable String importedType(JavaSourceIndex index, String simpleName, int offset, ImportedTypes imported, Set<String> typeVariables) {
        if (typeVariables.contains(simpleName) || index.isShadowedAt(simpleName, offset)) {
            return null;
        }
        return imported.get(simpleName);
    }

    /**
     * @param names how the file names types where the method is declared
     * @return the erased types of the parameters, separated by commas, see {@link TestSignature#text()}; a variable arity parameter is an array
     */
    private static String parameterTypes(String parameters, TypeNames names) {
        List<String> types = new ArrayList<>();
        StringBuilder parameter = new StringBuilder();
        int typeArguments = 0;
        int position = 0;
        while (position < parameters.length()) {
            char character = parameters.charAt(position);
            if (character == '@') {
                position = afterAnnotation(parameters, position);
                continue;
            }
            if (character == '<') {
                typeArguments++;
            }
            else if (character == '>') {
                typeArguments--;
                // The name may follow the type arguments directly, e.g. List<String>values, so they are replaced by a separator, not dropped.
                if (typeArguments == 0) {
                    parameter.append(' ');
                }
            }
            else if (character == ',' && typeArguments == 0) {
                addFormalParameter(types, parameter.toString(), names);
                parameter.setLength(0);
            }
            else if (typeArguments == 0) {
                parameter.append(character);
            }
            position++;
        }
        if (!parameter.toString().isBlank()) {
            addFormalParameter(types, parameter.toString(), names);
        }
        return String.join(",", types);
    }

    /**
     * @param position the position of the {@code @} of an annotation of a parameter
     * @return the position after the annotation with its arguments, which may contain commas; the next position if no annotation name follows
     */
    private static int afterAnnotation(String parameters, int position) {
        Matcher name = ANNOTATION_NAME.matcher(parameters).region(position, parameters.length());
        return name.lookingAt() ? skipArguments(parameters, skipWhitespace(parameters, name.end())) : position + 1;
    }

    /**
     * Adds the erased type of a parameter, unless it is an explicit receiver parameter.
     */
    private static void addFormalParameter(List<String> types, String parameter, TypeNames names) {
        if (!RECEIVER_PARAMETER.matcher(parameter).find()) {
            types.add(erasedType(parameter, names));
        }
    }

    /**
     * @param parameter the declaration of a parameter without its annotations and type arguments, e.g. {@code final java.util.List values}
     * @param names     how the file names types where the method is declared, see {@link TypeNames}
     * @return its type, with the brackets of an array, e.g. {@code java.util.List}, {@code int} or {@code ?String[]}, see {@link TestSignature#text()}
     */
    private static String erasedType(String parameter, TypeNames names) {
        String declaration = FINAL_MODIFIER.matcher(parameter).replaceAll(" ").strip();
        Matcher name = PARAMETER_NAME.matcher(declaration);
        String dimensions = "";
        if (name.find()) {
            dimensions = WHITESPACE.matcher(name.group(1)).replaceAll("");
            declaration = declaration.substring(0, name.start());
        }
        String type = WHITESPACE.matcher(declaration).replaceAll("").replace("...", "[]") + dimensions;
        int arrayStart = type.indexOf('[');
        String baseType = arrayStart < 0 ? type : type.substring(0, arrayStart);
        String arrayDimensions = arrayStart < 0 ? "" : type.substring(arrayStart);
        int dot = baseType.indexOf('.');
        String firstName = dot < 0 ? baseType : baseType.substring(0, dot);
        if (PRIMITIVE_TYPES.contains(baseType)) {
            return baseType + arrayDimensions;
        }
        // A name that starts with a type, e.g. Outer.Inner, depends on what that type resolves to in the file, also a type in lower case that an import names,
        // e.g. outer.Inner with import models.outer, or that the file declares, e.g. a member type a. Otherwise a name that starts with a package, by the Java
        // naming conventions in lower case, is fully qualified.
        String resolvedType = names.resolve().apply(firstName);
        if (resolvedType == null && dot >= 0 && names.isPackage().test(firstName)) {
            return baseType + arrayDimensions;
        }
        return (resolvedType != null ? resolvedType + baseType.substring(firstName.length()) : UNRESOLVED_TYPE + baseType) + arrayDimensions;
    }

    /**
     * @return the offset of the name of the method that the annotation ending at the offset annotates; -1 if none follows before the next body or statement
     */
    static int methodNameOffsetAfter(String masked, int offset) {
        MatchResult method = methodAfter(masked, offset);
        return method == null ? -1 : method.start(1);
    }

    /**
     * The test methods of a top-level type.
     *
     * @param offsets    for each name, the offset of the first test annotation of the first method with it
     * @param overloaded the names that more than one test method has
     * @param nested     whether a type nested in it, e.g. a jqwik group, declares a test method
     */
    private record TestMethods(Map<String, Integer> offsets, Set<String> overloaded, boolean nested) {
    }

    private static TestMethods testMethods(String source, String typeName, AresTestSources.RepositoryTypes repositoryTypes) {
        String masked = AresPolicyAnnotations.mask(source);
        JavaSourceIndex index = JavaSourceIndex.of(masked);
        int[] depth = AresTestSources.braceDepths(masked);
        Map<String, Integer> offsets = new LinkedHashMap<>();
        Map<String, Integer> declarations = new HashMap<>();
        Set<String> overloaded = new LinkedHashSet<>();
        List<AresTestSources.Declaration> types = AresTestSources.topLevelDeclarations(masked, index, depth);
        Optional<AresTestSources.Declaration> type = types.stream().filter(declaration -> declaration.simpleName().equals(typeName)).findFirst();
        if (type.isEmpty()) {
            return new TestMethods(offsets, overloaded, false);
        }
        boolean nested = false;
        MethodsAfterAnnotations methods = new MethodsAfterAnnotations(masked);
        for (MatchResult annotation : testAnnotations(masked, index, repositoryTypes)) {
            MatchResult method = methods.after(annotation);
            // Only a method the type declares itself is a test case of its own: not one of a nested type such as a jqwik group, where no @Policy may go, and
            // not one of another top-level type of the file, e.g. a helper with jqwik examples.
            if (method != null && !AresTestSources.isDeclaredInBody(type.get(), method.start(1), depth)) {
                // A local or anonymous type in a method or an initializer, e.g. a fixture of a helper, is no group whose tests run with the class.
                nested |= type.get().bodyStart() < method.start(1) && method.start(1) < type.get().bodyEnd() && EnclosingTypes.inMemberTypes(masked, index, depth, method.start(1));
            }
            else if (method != null) {
                String name = method.group(1);
                offsets.putIfAbsent(name, annotation.start());
                // Two test annotations of one method find the same declaration; another declaration with the name is an overload.
                Integer declaration = declarations.putIfAbsent(name, method.start(1));
                if (declaration != null && declaration != method.start(1)) {
                    overloaded.add(name);
                }
            }
        }
        return new TestMethods(offsets, overloaded, nested);
    }

    /**
     * @return the name of the method that the annotation ending at the offset annotates; null if none follows before the next body or statement
     */
    static @Nullable String methodNameAfter(String masked, int offset) {
        MatchResult method = methodAfter(masked, offset);
        return method == null ? null : method.group(1);
    }

    /**
     * @return the match of the name of the method that the annotation ending at the offset annotates, its group 1 being the name; null if none follows
     */
    private static @Nullable MatchResult methodAfter(String masked, int offset) {
        return scanForMethod(masked, offset).method();
    }

    /**
     * Where the scan for the method after an annotation ended.
     *
     * @param method    the match of the name of the method, see {@link #methodAfter}; null if none follows
     * @param stoppedAt the offset where the scan stopped: the name of the method, or what ends the member
     */
    private record MethodScan(@Nullable MatchResult method, int stoppedAt) {
    }

    /**
     * The methods that the test annotations of a source annotate, in the order of the annotations. All annotations of a run before one declaration lead to
     * the same declaration, so the run is scanned once for its first annotation rather than again for every further one, e.g. thousands of uses of a
     * repeatable composed annotation before one method.
     */
    private static final class MethodsAfterAnnotations {

        private final String masked;

        private int lastAnnotationStart = -1;

        private MethodScan last = new MethodScan(null, -1);

        MethodsAfterAnnotations(String masked) {
            this.masked = masked;
        }

        @Nullable
        MatchResult after(MatchResult annotation) {
            // The scan for an earlier annotation passed over this one, which therefore annotates what that scan found.
            if (annotation.start() <= lastAnnotationStart || annotation.start() >= last.stoppedAt()) {
                last = scanForMethod(masked, annotation.end());
            }
            lastAnnotationStart = annotation.start();
            return last.method();
        }
    }

    private static MethodScan scanForMethod(String masked, int offset) {
        int position = skipArguments(masked, skipWhitespace(masked, offset));
        while (position < masked.length()) {
            char character = masked.charAt(position);
            if (endsTheMember(character)) {
                return new MethodScan(null, position);
            }
            if (character == '@') {
                Matcher name = ANNOTATION_NAME.matcher(masked).region(position, masked.length());
                if (!name.lookingAt()) {
                    return new MethodScan(null, position);
                }
                position = skipArguments(masked, skipWhitespace(masked, name.end()));
                continue;
            }
            // The annotation is on a nested type, not on a method. Transparent bounds let the look-behinds see the character before the region, so no match
            // starts inside an identifier.
            if (TYPE_DECLARATION.matcher(masked).region(position, masked.length()).useTransparentBounds(true).lookingAt()) {
                return new MethodScan(null, position);
            }
            Matcher method = IDENTIFIER_BEFORE_PARENTHESIS.matcher(masked).region(position, masked.length()).useTransparentBounds(true);
            if (method.lookingAt()) {
                return new MethodScan(asMethodName(method), position);
            }
            position++;
        }
        return new MethodScan(null, position);
    }

    private static boolean endsTheMember(char character) {
        return character == '{' || character == ';' || character == '}' || character == '=';
    }

    /**
     * @param identifier an identifier before a parenthesis
     * @return its match, unless it is a keyword such as {@code if} or {@code new} that precedes a parenthesis without naming a method
     */
    private static @Nullable MatchResult asMethodName(Matcher identifier) {
        return NOT_METHOD_NAMES.contains(identifier.group(1)) ? null : identifier.toMatchResult();
    }

    /**
     * @return the offset after the argument list that starts at the offset, or the offset itself if none starts there
     */
    private static int skipArguments(String masked, int offset) {
        if (offset >= masked.length() || masked.charAt(offset) != '(') {
            return offset;
        }
        int depth = 0;
        for (int position = offset; position < masked.length(); position++) {
            char character = masked.charAt(position);
            if (character == '(') {
                depth++;
            }
            else if (character == ')' && --depth == 0) {
                return position + 1;
            }
        }
        return masked.length();
    }

    private static int skipWhitespace(String text, int offset) {
        int position = offset;
        while (position < text.length() && Character.isWhitespace(text.charAt(position))) {
            position++;
        }
        return position;
    }
}
