package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import de.tum.cit.aet.artemis.hyperion.runtime.verification.JavaSourceText;

/**
 * Lexical Java inspection for the generated-test safety gates. Candidates may be incomplete, so malformed annotations fail closed rather than requiring a compiler parser.
 * Comments and literals never supply annotation or class-scope evidence; masking preserves offsets into the original source for trusted literal arguments.
 */
final class JavaSourceInspector {

    /**
     * The trusted {@code @StrictTimeout} range, in seconds. The gate exists to stop an unbounded test from hanging grading, not to pin one magic constant: Artemis's own seeded
     * structural test classes ({@code templates/java/test/testFiles/structural/}) carry {@code @StrictTimeout(10)} for {@link StructuralOracleSeeder}'s reflection-heavy
     * tests, so demanding exactly {@code 1} would falsely reject Artemis's own trusted output. Only an unset, shadowed, or unbounded timeout is rejected.
     */
    static final int MIN_STRICT_TIMEOUT_SECONDS = 1;

    static final int MAX_STRICT_TIMEOUT_SECONDS = 15;

    private static final Pattern JAVA_PACKAGE_DECLARATION = Pattern.compile("^\\s*package\\s+([A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*+)\\s*;");

    private static final Pattern JAVA_CLASS_DECLARATION = Pattern.compile("\\b(?:class|interface|enum|record)\\s+[\\w$]+");

    private static final Pattern JAVA_IMPORT = Pattern.compile("(?m)^\\s*import\\s+([\\w.]+)\\s*;");

    private static final Pattern LOCAL_TYPE = Pattern.compile("\\b(?:class|interface|enum|record|@interface)\\s+([A-Za-z_$][\\w$]*)");

    private static final Pattern UNICODE_ESCAPE = Pattern.compile("\\\\u+");

    private static final Pattern ANNOTATION_NAME = Pattern
            .compile("\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*(?:\\s*\\.\\s*\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*)*+");

    private static final Pattern POLICY_PATH_ARGUMENT = Pattern.compile("(?:value\\s*=\\s*)?\"SecurityPolicy\\.yaml\"");

    private static final Pattern SIMPLE_ANNOTATION_ARGUMENT = Pattern.compile("[0-9]+|\"(?:build|build/classes/java/test)\"");

    private static final Pattern COMPLEX_LEARNER_TEST = Pattern
            .compile("@(?:[\\w.]+\\.)?(?:TestFactory|TestTemplate|ParameterizedTest|RepeatedTest)\\b|\\bstatic\\s*\\{|\\b(?:extends|implements)\\b");

    private static final Pattern LIFECYCLE_ANNOTATION = Pattern.compile("@(?:[\\w.]+\\.)?(?:BeforeEach|BeforeAll|AfterEach|AfterAll)\\b");

    private static final Pattern WHITESPACE = Pattern.compile("\\s++");

    private static final String INTEGER_CALL = "[\\w$]++\\.[\\w$]++\\((?:-?\\d++|Integer\\.(?:MIN|MAX)_VALUE)\\)";

    private static final Pattern INTEGER_ASSERTION = Pattern.compile("(?:Assertions\\.)?(assertEquals\\(-?\\d++," + INTEGER_CALL + "|assertThrows\\([\\w$]++\\.class,\\(\\)->"
            + INTEGER_CALL + ")(?:,\"[^\"\\\\]*+\"(?:\\+\"[^\"\\\\]*+\")*+)?\\);");

    private static final Pattern VOID_TEST_DECLARATION = Pattern.compile("\\bvoid\\s+(\\w+)\\s*\\(\\s*\\)");

    private static final Pattern CONSTRUCTOR_NAME = Pattern.compile("(?:^|\\s)(?:(?:public|protected|private)\\s+)?([A-Za-z_$][\\w$]*)\\s*\\(");

    private JavaSourceInspector() {
    }

    private record JavaClassAnnotation(int depth, String annotations) {
    }

    private record JavaAnnotation(String text, int end) {
    }

    /**
     * What the Ares convention gate needs to know about one Java test source.
     *
     * @param hasTestMethods                  whether the file declares any JUnit test method at all (a file without one is not held to the class-level conventions)
     * @param classWithMissingAresAnnotations whether some test method's enclosing class lacks trusted {@code @Public} and explicit {@code @Policy} annotations
     * @param testMethodWithoutStrictTimeout  whether some test method has no bounded {@code @StrictTimeout}, on the method or on its class
     * @param unsupportedAnnotationSyntax     whether malformed or composed annotations prevent safe identification of executable tests
     */
    record JavaTestAnnotationSummary(boolean hasTestMethods, boolean classWithMissingAresAnnotations, boolean testMethodWithoutStrictTimeout, boolean unsupportedAnnotationSyntax) {
    }

    private record JUnitTestBody(String name, int start, int end) {
    }

    /** One learner-owned method with only its body changed; other methods cannot mask its grading weakness. */
    record JUnitTestVariant(String method, String empty, String nonFailing) {
    }

    /**
     * Rewrites one changed test body at a time. Supplied examples remain intact. Non-empty lifecycle hooks, inheritance, constructors, initializers and unsupported tests
     * make this conservative probe inapplicable because assertions may execute outside the rewritten body.
     */
    static List<JUnitTestVariant> studentTestVariants(String source, String template) {
        return changedJUnitTestBodies(source, template).stream()
                .map(body -> new JUnitTestVariant(body.name(), rewriteJUnitBodies(source, List.of(body), false), rewriteJUnitBodies(source, List.of(body), true))).toList();
    }

    /** Replaces every assigned test body by an unconditional failure, leaving supplied examples and declarations intact. */
    static Optional<String> alwaysFailingStudentTests(String source, String template) {
        List<JUnitTestBody> bodies = changedJUnitTestBodies(source, template);
        String unchangedSource = rewriteJUnitBodies(source, junitTestBodies(source).orElse(List.of()), false);
        String unchangedTemplate = rewriteJUnitBodies(template, junitTestBodies(template).orElse(List.of()), false);
        return bodies.isEmpty() || !unchangedSource.equals(unchangedTemplate) ? Optional.empty()
                : Optional.of(rewriteJUnitBodies(source, bodies, _ -> "org.junit.jupiter.api.Assertions.fail(\"Learner test always fails\");"));
    }

    /** Only compare tests made entirely of direct integer checks. Setup, loops and calls that depend on earlier results stay independent. */
    static List<String> integerAssertions(String source, boolean firstOnly) {
        // A disabled method or enclosing class is not evidence that an assertion executed. Keep proposals when in doubt.
        if (hasAnnotation(maskCommentsAndLiterals(source), "Disabled")) {
            return List.of();
        }
        String code = stripJavaComments(source);
        List<String> assertions = new ArrayList<>();
        for (JUnitTestBody body : junitTestBodies(source).orElse(List.of())) {
            String statements = WHITESPACE.matcher(code.substring(body.start(), body.end())).replaceAll("");
            Matcher assertion = INTEGER_ASSERTION.matcher(statements);
            int offset = 0;
            List<String> checks = new ArrayList<>();
            while (offset < statements.length() && assertion.region(offset, statements.length()).lookingAt()) {
                checks.add(assertion.group(1));
                offset = assertion.end();
            }
            if (offset == statements.length()) {
                // Later calls may observe mutations made by the first call.
                if (firstOnly && !checks.isEmpty()) {
                    assertions.add(checks.getFirst());
                }
                else {
                    assertions.addAll(checks);
                }
            }
        }
        return assertions;
    }

    private static List<JUnitTestBody> changedJUnitTestBodies(String source, String template) {
        Map<String, String> suppliedBodies = new LinkedHashMap<>();
        junitTestBodies(template).ifPresent(bodies -> bodies.forEach(body -> suppliedBodies.put(body.name(), template.substring(body.start(), body.end()))));
        return junitTestBodies(source).orElse(List.of()).stream().filter(body -> !source.substring(body.start(), body.end()).equals(suppliedBodies.get(body.name()))).toList();
    }

    private static String rewriteJUnitBodies(String source, List<JUnitTestBody> bodies, boolean suppressAssertionFailures) {
        return rewriteJUnitBodies(source, bodies, body -> suppressAssertionFailures ? "try {" + body + "} catch (java.lang.AssertionError hyperionSuppressedAssertion) {}" : "");
    }

    private static String rewriteJUnitBodies(String source, List<JUnitTestBody> bodies, UnaryOperator<String> replacement) {
        StringBuilder variant = new StringBuilder();
        int copiedThrough = 0;
        for (JUnitTestBody body : bodies) {
            variant.append(source, copiedThrough, body.start());
            variant.append(replacement.apply(source.substring(body.start(), body.end())));
            copiedThrough = body.end();
        }
        return variant.append(source, copiedThrough, source.length()).toString();
    }

    private static Optional<List<JUnitTestBody>> junitTestBodies(String source) {
        if (UNICODE_ESCAPE.matcher(source).find() || javaTestAnnotationSummary(source).unsupportedAnnotationSyntax()) {
            return Optional.empty();
        }
        String structural = JavaSourceText.maskCommentsAndLiterals(source);
        if (COMPLEX_LEARNER_TEST.matcher(structural).find()) {
            return Optional.empty();
        }
        String withoutComments = stripJavaComments(source);
        StringBuilder annotations = new StringBuilder();
        StringBuilder declaration = new StringBuilder();
        List<JUnitTestBody> bodies = new ArrayList<>();
        Set<String> names = new HashSet<>();
        int depth = 0;
        var classDepths = new ArrayDeque<Integer>();
        Set<String> classNames = LOCAL_TYPE.matcher(structural).results().map(match -> match.group(1)).collect(Collectors.toSet());
        for (int offset = 0; offset < structural.length(); offset++) {
            char current = structural.charAt(offset);
            if (current == '@') {
                JavaAnnotation annotation = readAnnotation(withoutComments, structural, offset);
                if (annotation == null) {
                    return Optional.empty();
                }
                if (COMPLEX_LEARNER_TEST.matcher(annotation.text()).find()) {
                    return Optional.empty();
                }
                annotations.append(annotation.text()).append('\n');
                offset = annotation.end() - 1;
            }
            else if (current == '{' || current == ';' || current == '}') {
                boolean classDeclaration = JAVA_CLASS_DECLARATION.matcher(declaration).find();
                boolean classMember = !classDepths.isEmpty() && classDepths.peek() == depth;
                if (classMember && !classDeclaration && current != '}' && (declaration.toString().contains("=") || (current == '{'
                        && (declaration.toString().isBlank() || CONSTRUCTOR_NAME.matcher(declaration).results().anyMatch(match -> classNames.contains(match.group(1))))))) {
                    // Initializers and constructors can legitimately perform assertions before any test method runs.
                    return Optional.empty();
                }
                boolean lifecycle = LIFECYCLE_ANNOTATION.matcher(annotations).find();
                if (current == '{' && lifecycle && !VOID_TEST_DECLARATION.matcher(declaration).find()) {
                    return Optional.empty();
                }
                if (current == '{' && (hasJUnitTestAnnotation(annotations.toString()) || lifecycle) && VOID_TEST_DECLARATION.matcher(declaration).find()) {
                    int bodyDepth = 1;
                    int close = offset + 1;
                    while (close < structural.length() && bodyDepth > 0) {
                        char nested = structural.charAt(close++);
                        if (nested == '{') {
                            bodyDepth++;
                        }
                        else if (nested == '}') {
                            bodyDepth--;
                        }
                    }
                    if (bodyDepth != 0) {
                        return Optional.empty();
                    }
                    if (lifecycle) {
                        // Empty hooks cannot hide assertions or state changes outside the rewritten test body.
                        if (!structural.substring(offset + 1, close - 1).isBlank() || hasJUnitTestAnnotation(annotations.toString())) {
                            return Optional.empty();
                        }
                        offset = close - 1;
                        annotations.setLength(0);
                        declaration.setLength(0);
                        continue;
                    }
                    Matcher method = VOID_TEST_DECLARATION.matcher(declaration);
                    if (!method.find() || !names.add(method.group(1))) {
                        return Optional.empty();
                    }
                    bodies.add(new JUnitTestBody(method.group(1), offset + 1, close - 1));
                    offset = close - 1;
                }
                else if (current == '{') {
                    depth++;
                    if (classDeclaration) {
                        classDepths.push(depth);
                    }
                }
                else if (current == '}') {
                    if (!classDepths.isEmpty() && classDepths.peek() == depth) {
                        classDepths.pop();
                    }
                    depth--;
                }
                annotations.setLength(0);
                declaration.setLength(0);
            }
            else {
                declaration.append(current);
            }
        }
        return bodies.isEmpty() ? Optional.empty() : Optional.of(List.copyOf(bodies));
    }

    /**
     * Applies JLS 3.3 before comment/literal masking. Eligibility uses the translated backslash parity, but output is never recursively decoded.
     * Returns null for a malformed eligible escape, which the annotation gate must reject even in an unchanged declaration.
     */
    private static String translateUnicodeEscapes(String source) {
        StringBuilder translated = new StringBuilder(source.length());
        int backslashes = 0;
        boolean previousWasEscape = false;
        for (int offset = 0; offset < source.length(); offset++) {
            char current = source.charAt(offset);
            boolean escaped = false;
            if (current == '\\' && (previousWasEscape || backslashes % 2 == 0) && offset + 1 < source.length() && source.charAt(offset + 1) == 'u') {
                int digits = offset + 2;
                while (digits < source.length() && source.charAt(digits) == 'u') {
                    digits++;
                }
                if (source.length() - digits < 4) {
                    return null;
                }
                int value = 0;
                for (int index = digits; index < digits + 4; index++) {
                    char digit = source.charAt(index);
                    // JLS HexDigit is ASCII only; Character.digit also accepts non-ASCII numerals.
                    int hex = digit <= 'f' ? Character.digit(digit, 16) : -1;
                    if (hex < 0) {
                        return null;
                    }
                    value = value * 16 + hex;
                }
                current = (char) value;
                offset = digits + 3;
                escaped = true;
            }
            translated.append(current);
            backslashes = current == '\\' ? backslashes + 1 : 0;
            previousWasEscape = escaped;
        }
        return translated.toString();
    }

    /**
     * Resolves simple annotation names against the file's imports, so a package-local look-alike (a self-declared {@code Public}) cannot pass for the trusted annotation.
     */
    static JavaTestAnnotationSummary javaTestAnnotationSummary(String content) {
        content = translateUnicodeEscapes(content);
        if (content == null) {
            return new JavaTestAnnotationSummary(true, true, true, true);
        }
        String withoutComments = stripJavaComments(content);
        String structural = JavaSourceText.maskCommentsAndLiterals(content);
        Set<String> imports = new HashSet<>();
        Matcher importMatcher = JAVA_IMPORT.matcher(structural);
        while (importMatcher.find()) {
            imports.add(importMatcher.group(1));
        }
        Matcher localTypeMatcher = LOCAL_TYPE.matcher(structural);
        while (localTypeMatcher.find()) {
            String localType = localTypeMatcher.group(1);
            imports.removeIf(importedType -> importedType.endsWith("." + localType));
        }
        var classes = new ArrayDeque<JavaClassAnnotation>();
        boolean hasTestMethods = false;
        boolean missingClassAnnotations = false;
        boolean missingTimeouts = false;
        int depth = 0;
        StringBuilder annotations = new StringBuilder();
        StringBuilder declaration = new StringBuilder();
        for (int offset = 0; offset < structural.length(); offset++) {
            char current = structural.charAt(offset);
            if (current == '@') {
                JavaAnnotation annotation = readAnnotation(withoutComments, structural, offset);
                if (annotation == null) {
                    return new JavaTestAnnotationSummary(true, true, true, true);
                }
                if (hasAnnotation(annotation.text(), "Policy")
                        && !hasTrustedAnnotation(annotation.text(), imports, "de.tum.cit.ase.ares.api.Policy", "Policy", "value = \"SecurityPolicy.yaml\"")) {
                    return new JavaTestAnnotationSummary(true, true, true, true);
                }
                if (annotation.text().equals("@interface")) {
                    // A meta-annotation can make methods in other files executable. Require direct JUnit annotations instead of guessing a transitive type graph.
                    if (hasJUnitTestAnnotation(annotations.toString())) {
                        return new JavaTestAnnotationSummary(true, true, true, true);
                    }
                    declaration.append(" interface ");
                }
                else {
                    annotations.append(annotation.text()).append('\n');
                }
                offset = annotation.end() - 1;
            }
            else if (current == '{' || current == ';') {
                String annotationBlock = annotations.toString();
                if (current == '{' && JAVA_CLASS_DECLARATION.matcher(declaration).find()) {
                    classes.push(new JavaClassAnnotation(depth + 1, annotationBlock));
                }
                else if (hasJUnitTestAnnotation(annotationBlock)) {
                    hasTestMethods = true;
                    String classAnnotations = classes.isEmpty() ? "" : classes.peek().annotations();
                    missingClassAnnotations |= !hasAresClassAnnotations(classAnnotations, imports);
                    missingTimeouts |= !hasStrictTimeout(annotationBlock, imports) && !hasStrictTimeout(classAnnotations, imports);
                }
                if (current == '{') {
                    depth++;
                }
                annotations.setLength(0);
                declaration.setLength(0);
            }
            else if (current == '}') {
                if (!classes.isEmpty() && classes.peek().depth() == depth) {
                    classes.pop();
                }
                depth--;
                annotations.setLength(0);
                declaration.setLength(0);
            }
            else {
                declaration.append(current);
            }
        }
        return new JavaTestAnnotationSummary(hasTestMethods, missingClassAnnotations, missingTimeouts, false);
    }

    /** Reads actual annotation tokens from masked source, never annotation-shaped text from their literal arguments. */
    private static JavaAnnotation readAnnotation(String source, String structural, int start) {
        int offset = start + 1;
        while (offset < structural.length() && Character.isWhitespace(structural.charAt(offset))) {
            offset++;
        }
        Matcher name = ANNOTATION_NAME.matcher(structural).region(offset, structural.length());
        if (!name.lookingAt()) {
            return null;
        }
        String annotation = "@" + name.group().replace(" ", "").replace("\n", "").replace("\r", "").replace("\t", "");
        offset = name.end();
        while (offset < structural.length() && Character.isWhitespace(structural.charAt(offset))) {
            offset++;
        }
        if (offset >= structural.length() || structural.charAt(offset) != '(') {
            return new JavaAnnotation(annotation, offset);
        }
        int argumentStart = ++offset;
        int parentheses = 1;
        while (offset < structural.length() && parentheses > 0) {
            char current = structural.charAt(offset++);
            if (current == '(') {
                parentheses++;
            }
            else if (current == ')') {
                parentheses--;
            }
        }
        if (parentheses != 0) {
            return null;
        }
        String argument = source.substring(argumentStart, offset - 1).trim();
        // Only the literal path and integer arguments used by the safety contract can supply evidence.
        String trustedArgument = POLICY_PATH_ARGUMENT.matcher(argument).matches() ? "value = \"SecurityPolicy.yaml\""
                : SIMPLE_ANNOTATION_ARGUMENT.matcher(argument).matches() ? argument : "?";
        return new JavaAnnotation(annotation + "(" + trustedArgument + ")", offset);
    }

    private static boolean hasAresClassAnnotations(String annotations, Set<String> imports) {
        return hasTrustedAnnotation(annotations, imports, "de.tum.cit.ase.ares.api.jupiter.Public", "Public", null)
                && hasTrustedAnnotation(annotations, imports, "de.tum.cit.ase.ares.api.Policy", "Policy", "value = \"SecurityPolicy.yaml\"");
    }

    private static boolean hasStrictTimeout(String annotations, Set<String> imports) {
        String type = "de.tum.cit.ase.ares.api.StrictTimeout";
        return hasBoundedStrictTimeout(annotations, type) || (imports.contains(type) && hasBoundedStrictTimeout(annotations, "StrictTimeout"));
    }

    private static boolean hasBoundedStrictTimeout(String annotations, String name) {
        Matcher matcher = Pattern.compile("@" + Pattern.quote(name) + "\\s*\\(\\s*(\\d+)\\s*\\)").matcher(annotations);
        while (matcher.find()) {
            try {
                long seconds = Long.parseLong(matcher.group(1));
                if (seconds >= MIN_STRICT_TIMEOUT_SECONDS && seconds <= MAX_STRICT_TIMEOUT_SECONDS) {
                    return true;
                }
            }
            catch (NumberFormatException e) {
                // An unrepresentably large literal is out of the trusted range; keep scanning further matches on the same element.
            }
        }
        return false;
    }

    /** An annotation counts as trusted only when it is written fully qualified or its simple name resolves through an import that is not shadowed by a local declaration. */
    private static boolean hasTrustedAnnotation(String annotations, Set<String> imports, String qualifiedName, String simpleName, String argument) {
        String suffix = argument == null ? "\\b" : "\\s*\\(\\s*" + Pattern.quote(argument) + "\\s*\\)";
        boolean fullyQualified = Pattern.compile("@" + Pattern.quote(qualifiedName) + suffix).matcher(annotations).find();
        boolean imported = imports.contains(qualifiedName) && Pattern.compile("@" + Pattern.quote(simpleName) + suffix).matcher(annotations).find();
        return fullyQualified || imported;
    }

    private static boolean hasJUnitTestAnnotation(String annotations) {
        return hasAnnotation(annotations, "Test") || hasAnnotation(annotations, "ParameterizedTest") || hasAnnotation(annotations, "RepeatedTest")
                || hasAnnotation(annotations, "TestFactory") || hasAnnotation(annotations, "TestTemplate");
    }

    private static boolean hasAnnotation(String annotations, String simpleName) {
        return Pattern.compile("@(?:[\\w.]+\\.)?" + Pattern.quote(simpleName) + "\\b").matcher(annotations).find();
    }

    static String maskCommentsAndLiterals(String content) {
        return JavaSourceText.maskCommentsAndLiterals(content);
    }

    /**
     * Blanks out comments while leaving string, character, and text block literals intact, so a {@code //} inside a URL literal is not mistaken for a comment and a commented-out
     * annotation cannot spoof a gate. Every removed character becomes a space and every line terminator is kept, so offsets and line numbers still line up with the original
     * source.
     */
    static String stripJavaComments(String content) {
        return JavaSourceText.stripComments(content);
    }

    static String normalizeBody(String content) {
        return content == null ? "" : content.replace("\r\n", "\n").strip();
    }

    /** Compiler output under {@code target/} or {@code build/} is not a shipping source. */
    static boolean isJavaSource(String path) {
        if (path == null) {
            return false;
        }
        String normalized = path.replace('\\', '/');
        return normalized.endsWith(".java") && !normalized.startsWith("target/") && !normalized.contains("/target/") && !normalized.startsWith("build/")
                && !normalized.contains("/build/");
    }

    /**
     * Matches a top-level, nested, or secondary declaration, and covers the non-Java declaration keywords too so the same check serves the language-agnostic ownership gates.
     */
    static boolean sourceDeclaresType(String content, String type) {
        if (content == null || type == null) {
            return false;
        }
        String structural = JavaSourceText.maskCommentsAndLiterals(content);
        StringBuilder declarations = new StringBuilder(structural);
        for (int offset = 0; offset < structural.length(); offset++) {
            if (structural.charAt(offset) != '@') {
                continue;
            }
            JavaAnnotation annotation = readAnnotation(structural, structural, offset);
            if (annotation == null) {
                return false;
            }
            if (!annotation.text().equals("@interface")) {
                for (int index = offset; index < annotation.end(); index++) {
                    char current = structural.charAt(index);
                    declarations.setCharAt(index, current == '\n' || current == '\r' ? current : ' ');
                }
            }
            offset = annotation.end() - 1;
        }
        String declarationStart = "(?:^|[;{}])\\s*";
        String modifiers = "(?:(?:public|protected|private|static|abstract|final|sealed|non-sealed)\\s+)*";
        return Pattern.compile(declarationStart + modifiers + "(?:class|interface|enum|record|trait|struct|protocol)\\s+" + Pattern.quote(type) + "\\b", Pattern.MULTILINE)
                .matcher(declarations).find();
    }

    /**
     * Whether a Java source's declared package matches the directory it sits in, relative to one of {@code sourceRoots}. A Unicode escape anywhere before the end of the package
     * declaration is rejected outright: escapes are translated before parsing, so a source spelling part of its package with them declares one package to the compiler while
     * showing a different one to a reader.
     */
    static boolean declaresPackageMatchingPath(String path, String content, List<String> sourceRoots) {
        String sourceRoot = sourceRoots.stream().filter(path::startsWith).findFirst().orElse(null);
        int filenameSeparator = path.lastIndexOf('/');
        if (sourceRoot == null || filenameSeparator < sourceRoot.length() || content == null) {
            return false;
        }
        Matcher matcher = JAVA_PACKAGE_DECLARATION.matcher(stripJavaComments(content));
        if (!matcher.find() || UNICODE_ESCAPE.matcher(content.substring(0, matcher.end())).find()) {
            return false;
        }
        String expectedPackage = path.substring(sourceRoot.length(), filenameSeparator).replace('/', '.');
        return matcher.group(1).equals(expectedPackage);
    }

}
