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
import java.util.stream.Collectors;
import java.util.stream.Stream;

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

    /** The name of a type variable, group 1, followed by its bound or by the separator, which stays unconsumed. */
    private static final String TYPE_VARIABLE_NAME = "(\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*)\\s*(?=extends(?!\\p{javaJavaIdentifierPart})|[,>&])";

    /**
     * A name in angle brackets that may declare a type variable, e.g. {@code Date} in {@code <X, @Marker Date extends java.sql.Date>}, group 1 being the
     * name. It is matched once the annotations are removed, and the separator after the name stays unconsumed, so the next name after a comma is found as
     * well. It is only searched in the headers of types and methods, where it also matches a type argument such as {@code String} in a return type
     * {@code List<String>}, which only makes the check more cautious.
     */
    private static final Pattern TYPE_VARIABLE = Pattern.compile("[<,]\\s*" + TYPE_VARIABLE_NAME);

    /** A type parameter of a parameter list without annotations: its name, group 1, and its bounds after {@code extends}, group 2. */
    private static final Pattern TYPE_PARAMETER = Pattern
            .compile("\\s*+(\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+)(?:\\s++extends(?!\\p{javaJavaIdentifierPart})(.*))?", Pattern.DOTALL);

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
    private static final char UNRESOLVED_TYPE = '?';

    /**
     * A name in the text of a signature that the file does not resolve, see {@link #UNRESOLVED_TYPE}: the first group is its first name, the second the rest
     * of a qualified name, e.g. {@code .Inner} in {@code ?a.Inner}, whose first name may name a type or a package.
     */
    private static final Pattern UNRESOLVED_SIMPLE_NAME = Pattern
            .compile("\\?(\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+)((?:\\.\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+)++)?");

    /** The package {@code java.lang} before a type name in the text of a signature, which every file imports implicitly. */
    private static final Pattern JAVA_LANG_QUALIFIER = Pattern.compile("(?<![\\p{javaJavaIdentifierPart}.])java\\.lang\\.(?=\\p{javaJavaIdentifierStart})");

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
        return testCases(source, typeName, Set.of());
    }

    /**
     * @param source        the content of a Java file
     * @param typeName      the simple name of a top-level type of the file
     * @param composedTests the annotation types of the repository that make a method a test, see {@link ComposedTestAnnotations#find}
     * @return the names of the test methods the type declares, in the order of the source, each once
     */
    static List<String> testCases(String source, String typeName, Set<String> composedTests) {
        return new ArrayList<>(testAnnotationOffsets(source, typeName, composedTests).keySet());
    }

    /**
     * @param source   the content of a Java file
     * @param typeName the simple name of a top-level type of the file
     * @return for each test method the type declares, in the order of the source, the offset of its first test annotation; a new annotation of the method
     *         goes before it
     */
    static Map<String, Integer> testAnnotationOffsets(String source, String typeName) {
        return testAnnotationOffsets(source, typeName, Set.of());
    }

    /**
     * Like {@link #testAnnotationOffsets(String, String)}, also for the methods that an annotation type of the repository makes tests.
     *
     * @param composedTests the annotation types of the repository that make a method a test, see {@link ComposedTestAnnotations#find}
     */
    static Map<String, Integer> testAnnotationOffsets(String source, String typeName, Set<String> composedTests) {
        return testMethods(source, typeName, composedTests).offsets();
    }

    /**
     * @param source   the content of a Java file
     * @param typeName the simple name of a top-level type of the file
     * @return the names of the test cases that more than one test method of the type has, e.g. {@code @Test void check()} and
     *         {@code @ParameterizedTest void check(int)}: an entry {@code Class#check} cannot name one of them, so they cannot be assigned one by one
     */
    static Set<String> overloadedTestCases(String source, String typeName) {
        return overloadedTestCases(source, typeName, Set.of());
    }

    /**
     * Like {@link #overloadedTestCases(String, String)}, also for the methods that an annotation type of the repository makes tests.
     *
     * @param composedTests the annotation types of the repository that make a method a test, see {@link ComposedTestAnnotations#find}
     */
    static Set<String> overloadedTestCases(String source, String typeName, Set<String> composedTests) {
        return testMethods(source, typeName, composedTests).overloaded();
    }

    /**
     * @param masked       the masked content of a Java file
     * @param declarations the declarations of its top-level types, see {@link AresTestSources#topLevelDeclarations(String, JavaSourceIndex, int[])}
     * @param depth        its brace depths, see {@link AresTestSources#braceDepths(String)}
     * @return the offsets of the names of the test method declarations of the top-level types whose name no other test method of the same type has, so that
     *         an annotation is matched to the declaration it is on: not to a name that a method that is no test may share with a test, and not to a name
     *         that several test methods of a type share, because an entry {@code Class#method} could not tell them apart
     */
    static Set<Integer> uniqueTestDeclarationOffsets(String masked, JavaSourceIndex index, List<AresTestSources.Declaration> declarations, int[] depth, Set<String> composedTests) {
        // The bodies of the top-level types do not overlap, so only the last one that starts before an offset can contain it.
        TreeMap<Integer, AresTestSources.Declaration> typesByBodyStart = new TreeMap<>();
        declarations.forEach(declaration -> typesByBodyStart.put(declaration.bodyStart(), declaration));
        // A test method of another top-level type of the file with the same name is another test case, so the names are counted per type.
        Map<Integer, Map<String, List<Integer>>> offsetsByTypeAndName = new HashMap<>();
        testSignatures(masked, index, composedTests).forEach((offset, signature) -> {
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
     */
    record TestSignature(String name, String text, boolean visibleInOtherPackages, Set<String> importedNames, List<String> wildcardImports) {

        TestSignature(String name, String text, boolean visibleInOtherPackages, Set<String> importedNames) {
            this(name, text, visibleInOtherPackages, importedNames, List.of());
        }

        /**
         * @return whether a parameter type is a simple name that the file does not resolve itself, so the same text in another file, also of the same
         *         package, may name another type, e.g. through another wildcard import
         */
        boolean dependsOnPackage() {
            return text.indexOf(UNRESOLVED_TYPE) >= 0;
        }

        /**
         * @return the text in a canonical form, by which a method is identified across spellings of its parameter types, without the package
         *         {@code java.lang}: a simple name the file does not resolve itself is qualified where a top-level type of the package of the file, or else
         *         {@code java.lang} or a wildcard import of a JDK package, provides it, e.g. {@code check(String)} for {@code check(?String)} and
         *         {@code check(java.lang.String)}, {@code sorts(java.util.Date)} for {@code sorts(?Date)} with {@code import java.util.*;} and
         *         {@code sorts(java.util.Date)}, and {@code sorts(de.example.Payload)} for {@code sorts(?Payload)} with a type {@code de.example.Payload}.
         *         Types of other packages keep their package, e.g. {@code java.sql.Date}. A simple name that a member type in scope may have keeps its
         *         mark, e.g. {@code ?Date}, so it stays apart from the type it shadows. If such a name may name a type of a wildcard import, whose types are
         *         unknown, the text ends with the wildcard imports, e.g. {@code sorts(?Date) with example.*}, so the same text with {@code import other.*;}
         *         is another method. A name that an import resolves, but that a member type in scope may shadow, makes the text end with that name, e.g.
         *         {@code sorts(java.util.Date) shadowing Date}, since the parameter may take the member type instead.
         *
         * @param names how the repository resolves simple names where the method is declared
         */
        String simpleText(RepositoryNames names) {
            boolean unknown = false;
            StringBuilder canonical = new StringBuilder();
            Matcher unresolved = UNRESOLVED_SIMPLE_NAME.matcher(text);
            while (unresolved.find()) {
                String simpleName = unresolved.group(1);
                Optional<String> resolved = Optional.empty();
                if (unresolved.group(2) == null && !names.isMemberType(simpleName)) {
                    resolved = names.packageType(simpleName).or(() -> JdkTypes.resolve(simpleName, wildcardImports));
                }
                unknown |= resolved.isEmpty();
                unresolved.appendReplacement(canonical, Matcher.quoteReplacement(resolved.orElse(UNRESOLVED_TYPE + simpleName) + Objects.toString(unresolved.group(2), "")));
            }
            unresolved.appendTail(canonical);
            String simpleText = JAVA_LANG_QUALIFIER.matcher(canonical).replaceAll("");
            if (unknown && !wildcardImports.isEmpty()) {
                simpleText += " with " + wildcardImports.stream().map(imported -> imported + ".*").collect(Collectors.joining(", "));
            }
            List<String> shadowedImports = importedNames.stream().filter(names::isMemberType).sorted().toList();
            return shadowedImports.isEmpty() ? simpleText : simpleText + " shadowing " + String.join(", ", shadowedImports);
        }
    }

    /**
     * How the repository resolves a simple type name in the body of a test class, beyond what its file says, see {@link TestSignature#simpleText}.
     */
    interface RepositoryNames {

        /**
         * @return whether a member type in scope of the class may have the name: its own, also a private one, or one it inherits, also an unknown one of a
         *         supertype outside the repository
         */
        boolean isMemberType(String simpleName);

        /** @return the qualified name of the top-level type of the package of the class with the name; empty if there is none */
        Optional<String> packageType(String simpleName);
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
     * The type variables a generic type declares, which are in scope between the braces of its body.
     */
    private record TypeVariableScope(int bodyStart, int bodyEnd, Set<String> names, Map<String, String> bounds) {
    }

    /**
     * @param masked the masked content of a Java file
     * @return the signatures of its test method declarations, by the offset of their names
     */
    static Map<Integer, TestSignature> testSignatures(String masked, JavaSourceIndex index) {
        return testSignatures(masked, index, Set.of());
    }

    /**
     * @param masked        the masked content of a Java file
     * @param composedTests the annotation types of the repository that make a method a test, see {@link ComposedTestAnnotations#find}
     * @return the signatures of its test method declarations, by the offset of their names
     */
    static Map<Integer, TestSignature> testSignatures(String masked, JavaSourceIndex index, Set<String> composedTests) {
        Map<Integer, TestSignature> signatures = new HashMap<>();
        Map<String, String> imported = importedTypes(masked);
        List<String> wildcardImports = wildcardImports(masked);
        List<TypeVariableScope> typeVariableScopes = typeVariableScopes(masked, index);
        for (MatchResult annotation : testAnnotations(masked, index, composedTests)) {
            MatchResult method = methodAfter(masked, annotation.end());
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
        Map<String, String> imported = importedTypes(masked);
        List<String> wildcardImports = wildcardImports(masked);
        List<TypeVariableScope> typeVariableScopes = typeVariableScopes(masked, index);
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
            depth += character == '>' ? 1 : character == '<' ? -1 : 0;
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
     * The type variables of a type the file declares are in scope in its body only, e.g. not in the methods of the class that declares a generic member type;
     * a type argument elsewhere, e.g. of a field, declares none.
     */
    private static List<TypeVariableScope> typeVariableScopes(String masked, JavaSourceIndex index) {
        List<TypeVariableScope> typeVariableScopes = new ArrayList<>();
        List<MatchResult> types = AresPolicyAnnotations.TYPE_DECLARATION.matcher(masked).results().toList();
        for (int type = 0; type < types.size(); type++) {
            // The body opens before the next declaration, which a header never contains, so the source is searched once for all bodies.
            int next = type + 1 < types.size() ? types.get(type + 1).start() : masked.length();
            int body = index.typeBodyBrace(masked, types.get(type).end(), next);
            String typeParameters = body < 0 ? "" : typeParameterList(masked.substring(types.get(type).end(), body));
            Set<String> names = typeVariables(typeParameters);
            if (!names.isEmpty()) {
                int bodyEnd = index.closingBracket(body);
                typeVariableScopes.add(new TypeVariableScope(body, bodyEnd < 0 ? masked.length() : bodyEnd, names, typeParameterBounds(typeParameters)));
            }
        }
        return typeVariableScopes;
    }

    /**
     * @param memberStart the offset where the declaration of the method starts, before its annotations and modifiers, see {@link #memberStart(String, int)}
     * @param method      the name of the method and its opening parenthesis, see {@link #methodAfter(String, int)}
     */
    private static TestSignature signature(String masked, JavaSourceIndex index, int memberStart, MatchResult method, Map<String, String> imported, List<String> wildcardImports,
            List<TypeVariableScope> typeVariableScopes) {
        int close = index.closingBracket(method.end() - 1);
        String parameters = masked.substring(method.end(), close < 0 ? masked.length() : close);
        boolean visible = VISIBLE_IN_OTHER_PACKAGES.matcher(masked.substring(memberStart, method.start(1))).find();
        int declaration = method.start(1);
        // The type parameters of the method itself precede its return type.
        String header = masked.substring(memberStart, declaration);
        Set<String> typeVariables = typeVariables(header);
        Map<String, String> bounds = new HashMap<>();
        // The scopes are in the order of the file, so a type variable of a member type shadows one of the type around it, and one of the method both.
        typeVariableScopes.stream().filter(scope -> scope.bodyStart() < declaration && declaration < scope.bodyEnd()).forEach(scope -> {
            typeVariables.addAll(scope.names());
            bounds.putAll(scope.bounds());
        });
        bounds.putAll(methodTypeParameterBounds(header));
        Set<String> importedNames = new HashSet<>();
        UnaryOperator<String> resolve = simpleName -> {
            if (typeVariables.contains(simpleName)) {
                // A type variable erases to its leftmost bound; a name that only may be a type variable stays unresolved.
                return bounds.containsKey(simpleName) ? erasure(index, bounds.get(simpleName), declaration, imported, typeVariables, importedNames) : null;
            }
            String resolved = importedType(index, simpleName, declaration, imported, typeVariables);
            if (resolved != null) {
                importedNames.add(simpleName);
            }
            return resolved;
        };
        TypeNames names = new TypeNames(resolve, name -> isPackageName(index, name, declaration, typeVariables, importedNames));
        String text = method.group(1) + "(" + parameterTypes(parameters, names) + ")";
        return new TestSignature(method.group(1), text, visible, Set.copyOf(importedNames), wildcardImports);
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
     * @param masked        the masked content of a Java file
     * @param composedTests the annotation types of the repository that make a method a test, see {@link ComposedTestAnnotations#find}; they are read by
     *                          their simple name, whatever package declares them
     * @return the matches of {@link #TEST_ANNOTATION} that are test annotations, and the uses of the composed ones, in the order of the source
     */
    private static List<MatchResult> testAnnotations(String masked, JavaSourceIndex index, Set<String> composedTests) {
        Map<String, String> imported = importedTypes(masked);
        List<MatchResult> annotations = new ArrayList<>();
        Matcher annotation = TEST_ANNOTATION.matcher(masked);
        while (annotation.find()) {
            String name = annotation.group(2);
            String qualifier = WHITESPACE.matcher(annotation.group(1)).replaceAll("");
            String expected = TEST_ANNOTATION_PACKAGES.get(name) + "." + name;
            boolean resolves;
            if (qualifier.isEmpty()) {
                resolves = !index.isShadowedAt(name, annotation.start()) && imported.getOrDefault(name, expected).equals(expected);
            }
            else {
                resolves = (qualifier + name).equals(expected);
            }
            if (resolves) {
                annotations.add(annotation.toMatchResult());
            }
        }
        if (!composedTests.isEmpty()) {
            Matcher composed = ComposedTestAnnotations.ANNOTATION_USE.matcher(masked);
            while (composed.find()) {
                if (composedTests.contains(composed.group(2))) {
                    annotations.add(composed.toMatchResult());
                }
            }
            annotations.sort(Comparator.comparingInt(MatchResult::start));
        }
        return annotations;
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
     * @param header the masked header of a type or a method, up to its body or its name
     * @return the names it may declare as type variables, see {@link #TYPE_VARIABLE}
     */
    private static Set<String> typeVariables(String header) {
        Set<String> names = new HashSet<>();
        Matcher typeVariable = TYPE_VARIABLE.matcher(withoutAnnotations(header));
        while (typeVariable.find()) {
            names.add(typeVariable.group(1));
        }
        return names;
    }

    /**
     * @param list a type parameter list without annotations, e.g. {@code <T extends java.util.Date & Comparable<T>, U>}, see {@link #typeParameterList(String)}
     * @return the leftmost bound of each type variable the list declares, e.g. {@code java.util.Date} for {@code T}, without its type arguments; empty for
     *         a type variable without a bound, e.g. {@code U}
     */
    private static Map<String, String> typeParameterBounds(String list) {
        Map<String, String> bounds = new HashMap<>();
        int nesting = 0;
        int start = 1;
        for (int index = 1; index < list.length(); index++) {
            char character = list.charAt(index);
            if (character == '<') {
                nesting++;
            }
            else if (character == '>' && nesting > 0) {
                nesting--;
            }
            else if (nesting == 0 && (character == ',' || character == '>')) {
                // Whitespace may surround a parameter, e.g. <T >, also one without a bound.
                Matcher parameter = TYPE_PARAMETER.matcher(list.substring(start, index).strip());
                if (parameter.matches()) {
                    bounds.put(parameter.group(1), parameter.group(2) == null ? "" : leftmostBound(parameter.group(2)));
                }
                start = index + 1;
            }
        }
        return bounds;
    }

    /**
     * @param bounds the bounds of a type variable, e.g. {@code java.util.Date & Comparable<T>}
     * @return the first of them without its type arguments and whitespace, e.g. {@code java.util.Date}
     */
    private static String leftmostBound(String bounds) {
        StringBuilder bound = new StringBuilder();
        int nesting = 0;
        for (char character : bounds.toCharArray()) {
            if (character == '&' && nesting == 0) {
                break;
            }
            nesting += character == '<' ? 1 : 0;
            if (nesting == 0 && !Character.isWhitespace(character)) {
                bound.append(character);
            }
            nesting -= character == '>' ? 1 : 0;
        }
        return bound.toString();
    }

    /**
     * @param header the masked header of a method up to its name, with its annotations, modifiers, type parameters and return type
     * @return the bounds of the type variables the method declares, see {@link #typeParameterBounds(String)}
     */
    private static Map<String, String> methodTypeParameterBounds(String header) {
        String withoutModifiers = METHOD_MODIFIERS.matcher(withoutAnnotations(header)).replaceFirst("");
        return withoutModifiers.startsWith("<") ? typeParameterBounds(typeParameterList(withoutModifiers)) : Map.of();
    }

    /**
     * The erasure of a type variable where the method at the offset is declared: its leftmost bound, qualified like a parameter type, or
     * {@code java.lang.Object} without a bound.
     *
     * @return the qualified erasure; null if the bound is a simple name the file does not resolve, e.g. another type variable or a type of the package
     */
    private static @Nullable String erasure(JavaSourceIndex index, String bound, int offset, Map<String, String> imported, Set<String> typeVariables, Set<String> importedNames) {
        if (bound.isEmpty()) {
            return OBJECT;
        }
        int dot = bound.indexOf('.');
        String firstName = dot < 0 ? bound : bound.substring(0, dot);
        if (typeVariables.contains(firstName)) {
            return null;
        }
        String resolved = importedType(index, firstName, offset, imported, typeVariables);
        if (resolved != null) {
            importedNames.add(firstName);
            return resolved + bound.substring(firstName.length());
        }
        return dot >= 0 && isPackageName(index, firstName, offset, typeVariables, importedNames) ? bound : null;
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
    private static @Nullable String importedType(JavaSourceIndex index, String simpleName, int offset, Map<String, String> imported, Set<String> typeVariables) {
        if (typeVariables.contains(simpleName) || index.isShadowedAt(simpleName, offset)) {
            return null;
        }
        return imported.get(simpleName);
    }

    /**
     * @return the packages and types whose members the wildcard imports of the masked source import, sorted, each once: a static one with {@code static}
     *         before it, e.g. {@code static example.Markers}, since it may import member types as well
     */
    private static List<String> wildcardImports(String masked) {
        return Stream.concat(AresPolicyAnnotations.wildcardImports(masked).stream(), AresPolicyAnnotations.staticWildcardImports(masked).stream().map(type -> "static " + type))
                .distinct().sorted().toList();
    }

    /**
     * @return the types the single-type imports and the single-static imports of the masked source name, by their simple names
     */
    private static Map<String, String> importedTypes(String masked) {
        Map<String, String> imported = new HashMap<>();
        // A single-static import may import a member type, e.g. import static example.Markers.Test, which binds the simple name as well.
        for (String type : AresPolicyAnnotations.singleTypeImports(masked)) {
            imported.putIfAbsent(type.substring(type.lastIndexOf('.') + 1), type);
        }
        return imported;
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
     * @param header the part of a type declaration between its name and its body
     * @return the type parameters the type declares, e.g. {@code <T extends Comparable<T>>}, without the type arguments of the types it extends or implements,
     *         such as {@code Date} in {@code implements Marker<Date>}; empty if it declares none
     */
    private static String typeParameterList(String header) {
        // An annotation of a type parameter may have arguments with a >, e.g. @Flag(1 > 0), which is no end of the list.
        String parameters = withoutAnnotations(header).stripLeading();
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
     */
    private record TestMethods(Map<String, Integer> offsets, Set<String> overloaded) {
    }

    private static TestMethods testMethods(String source, String typeName, Set<String> composedTests) {
        String masked = AresPolicyAnnotations.mask(source);
        JavaSourceIndex index = JavaSourceIndex.of(masked);
        int[] depth = AresTestSources.braceDepths(masked);
        Map<String, Integer> offsets = new LinkedHashMap<>();
        Map<String, Integer> declarations = new HashMap<>();
        Set<String> overloaded = new LinkedHashSet<>();
        List<AresTestSources.Declaration> types = AresTestSources.topLevelDeclarations(masked, index, depth);
        Optional<AresTestSources.Declaration> type = types.stream().filter(declaration -> declaration.simpleName().equals(typeName)).findFirst();
        if (type.isEmpty()) {
            return new TestMethods(offsets, overloaded);
        }
        for (MatchResult annotation : testAnnotations(masked, index, composedTests)) {
            MatchResult method = methodAfter(masked, annotation.end());
            // Only a method the type declares itself is a test case of its own: not one of a nested type such as a jqwik group, where no @Policy may go, and
            // not one of another top-level type of the file, e.g. a helper with jqwik examples.
            if (method != null && AresTestSources.isDeclaredInBody(type.get(), method.start(1), depth)) {
                String name = method.group(1);
                offsets.putIfAbsent(name, annotation.start());
                // Two test annotations of one method find the same declaration; another declaration with the name is an overload.
                Integer declaration = declarations.putIfAbsent(name, method.start(1));
                if (declaration != null && declaration != method.start(1)) {
                    overloaded.add(name);
                }
            }
        }
        return new TestMethods(offsets, overloaded);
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
