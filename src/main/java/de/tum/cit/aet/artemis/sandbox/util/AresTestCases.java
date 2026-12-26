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
    private static final Pattern VISIBLE_IN_OTHER_PACKAGES = Pattern.compile("(?<!\\p{javaJavaIdentifierPart})(?:public|protected)(?!\\p{javaJavaIdentifierPart})");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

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
     * What decides whether a method of a subclass overrides a test method: the name and the types of its parameters, and its visibility.
     *
     * @param name                   the name of the method
     * @param text                   the name with the parameter types as they are written, without annotations and type arguments, e.g.
     *                                   {@code check(int,List,String[])}
     * @param visibleInOtherPackages whether it is public or protected, so that a subclass in another package overrides it, too
     */
    record TestSignature(String name, String text, boolean visibleInOtherPackages) {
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
        for (MatchResult annotation : testAnnotations(masked, index, repositoryTypes)) {
            MatchResult method = methodAfter(masked, annotation.end());
            if (method != null && !signatures.containsKey(method.start(1))) {
                signatures.put(method.start(1), signature(masked, index, memberStart(masked, annotation.start()), method));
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
        Matcher method = IDENTIFIER_BEFORE_PARENTHESIS.matcher(masked);
        while (method.find()) {
            if (isMethodDeclaration(masked, index, method)) {
                signatures.put(method.start(1), signature(masked, index, memberStart(masked, method.start(1)), method.toMatchResult()));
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
        return !(header.startsWith("<") ? header.substring(typeParameterList(header).length()) : header).isBlank();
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
    private static TestSignature signature(String masked, JavaSourceIndex index, int memberStart, MatchResult method) {
        int close = index.closingBracket(method.end() - 1);
        String parameters = masked.substring(method.end(), close < 0 ? masked.length() : close);
        boolean visible = VISIBLE_IN_OTHER_PACKAGES.matcher(masked.substring(memberStart, method.start(1))).find();
        return new TestSignature(method.group(1), method.group(1) + "(" + parameterTypes(parameters) + ")", visible);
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
     * @param header the header of a method without its annotations and modifiers
     * @return the type parameters the header starts with, e.g. {@code <T extends Comparable<T>>}; empty if it declares none
     */
    private static String typeParameterList(String header) {
        String parameters = header.stripLeading();
        if (!parameters.startsWith("<")) {
            return "";
        }
        int nesting = 0;
        for (int index = 0; index < parameters.length(); index++) {
            char character = parameters.charAt(index);
            nesting += character == '<' ? 1 : 0;
            nesting -= character == '>' ? 1 : 0;
            if (nesting == 0) {
                return parameters.substring(0, index + 1);
            }
        }
        return parameters;
    }

    /**
     * @return the types of the parameters, separated by commas, see {@link TestSignature#text()}; a variable arity parameter is an array
     */
    private static String parameterTypes(String parameters) {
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
                addFormalParameter(types, parameter.toString());
                parameter.setLength(0);
            }
            else if (typeArguments == 0) {
                parameter.append(character);
            }
            position++;
        }
        if (!parameter.toString().isBlank()) {
            addFormalParameter(types, parameter.toString());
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
     * Adds the type of a parameter, unless it is an explicit receiver parameter.
     */
    private static void addFormalParameter(List<String> types, String parameter) {
        if (!RECEIVER_PARAMETER.matcher(parameter).find()) {
            types.add(typeAsWritten(parameter));
        }
    }

    /**
     * @param parameter the declaration of a parameter without its annotations and type arguments, e.g. {@code final java.util.List values}
     * @return its type as it is written, with the brackets of an array, e.g. {@code java.util.List}, {@code int} or {@code String[]}
     */
    private static String typeAsWritten(String parameter) {
        String declaration = FINAL_MODIFIER.matcher(parameter).replaceAll(" ").strip();
        Matcher name = PARAMETER_NAME.matcher(declaration);
        String dimensions = "";
        if (name.find()) {
            dimensions = WHITESPACE.matcher(name.group(1)).replaceAll("");
            declaration = declaration.substring(0, name.start());
        }
        return WHITESPACE.matcher(declaration).replaceAll("").replace("...", "[]") + dimensions;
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
        for (MatchResult annotation : testAnnotations(masked, index, repositoryTypes)) {
            MatchResult method = methodAfter(masked, annotation.end());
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
        int position = skipArguments(masked, skipWhitespace(masked, offset));
        while (position < masked.length()) {
            char character = masked.charAt(position);
            if (endsTheMember(character)) {
                return null;
            }
            if (character == '@') {
                Matcher name = ANNOTATION_NAME.matcher(masked).region(position, masked.length());
                if (!name.lookingAt()) {
                    return null;
                }
                position = skipArguments(masked, skipWhitespace(masked, name.end()));
                continue;
            }
            // The annotation is on a nested type, not on a method. Transparent bounds let the look-behinds see the character before the region, so no match
            // starts inside an identifier.
            if (TYPE_DECLARATION.matcher(masked).region(position, masked.length()).useTransparentBounds(true).lookingAt()) {
                return null;
            }
            Matcher method = IDENTIFIER_BEFORE_PARENTHESIS.matcher(masked).region(position, masked.length()).useTransparentBounds(true);
            if (method.lookingAt()) {
                return asMethodName(method);
            }
            position++;
        }
        return null;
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
