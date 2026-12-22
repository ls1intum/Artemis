package de.tum.cit.aet.artemis.sandbox.util;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

/**
 * Finds and rewrites the Ares {@code @Policy} annotations of a Java source file.
 * <p>
 * The source is first masked: comments and the contents of string, character and text block literals are replaced by spaces, keeping every offset. All
 * searches run on the masked source, so an annotation or import that only appears in a comment or a string is never touched, and the parentheses and commas
 * of a literal never end an annotation or split its arguments. Argument names are read from the masked source as well, so a comment before a name is no
 * obstacle. The rewritten text is taken from the original source, so every argument keeps its comments; the values that are evaluated, like the
 * {@code activated} flag and the policy path, are read from the source without its comments.
 * <p>
 * The fully qualified {@code @de.tum.cit.ase.ares.api.Policy} always refers to Ares. The simple {@code @Policy} refers to Ares if the file imports it, either
 * directly or with {@code import de.tum.cit.ase.ares.api.*;} while no other {@code Policy} type is imported by name.
 */
final class AresPolicyAnnotations {

    private static final String ARES_POLICY = "de.tum.cit.ase.ares.api.Policy";

    /** A single string literal, e.g. {@code "test"}, whose value is the same wherever it is written. */
    private static final Pattern STRING_LITERAL = Pattern.compile("\"(?:[^\"\\\\\\r\\n]|\\\\.)*+\"");

    /**
     * The end of a Java identifier: unlike {@code \b}, it also rejects {@code $} and non-ASCII letters, so {@code @Policy$Tag} or {@code @PolicyÜ} is no
     * {@code @Policy}.
     */
    static final String END_OF_IDENTIFIER = "(?!\\p{javaJavaIdentifierPart})";

    /** The {@code @} of an annotation; Java allows whitespace and comments, which the masked source shows as whitespace, before its name. */
    static final String ANNOTATION_START = "@\\s*+";

    private static final Pattern POLICY_ANNOTATION_NAME = Pattern.compile(ANNOTATION_START + "(" + packagePrefix("de.tum.cit.ase.ares.api") + ")?Policy" + END_OF_IDENTIFIER);

    /** A Java identifier; it may contain any Unicode letter, e.g. {@code SortingÜTest}, so it uses the identifier classes of {@link Character}. */
    private static final String JAVA_IDENTIFIER = "\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+";

    /** A qualified name; Java allows whitespace and comments, which the masked source shows as whitespace, around each dot, e.g. {@code java.util . List}. */
    static final String QUALIFIED_NAME = JAVA_IDENTIFIER + "(?:\\s*+\\.\\s*+" + JAVA_IDENTIFIER + ")*+";

    /**
     * A single-type import or a single-static import, whose first group is the imported name, see {@link #singleTypeImports(String)}. A single-static import
     * may import a member type, e.g. {@code import static example.Markers.Test;}, which binds the simple name like a single-type import.
     */
    private static final Pattern SINGLE_TYPE_IMPORT = Pattern.compile("(?<![\\p{javaJavaIdentifierPart}.])import\\s++(?:static\\s++)?(" + QUALIFIED_NAME + ")\\s*+;");

    /** A single-type import such as {@code import example.Test;}, whose first group is the type, see {@link #singleNonStaticImports(String)}. */
    private static final Pattern SINGLE_NON_STATIC_IMPORT = Pattern.compile("(?<![\\p{javaJavaIdentifierPart}.])import\\s++(" + QUALIFIED_NAME + ")\\s*+;");

    /** A single-static import such as {@code import static example.Markers.Test;}, whose first group is the imported member, see {@link #singleStaticImports(String)}. */
    private static final Pattern SINGLE_STATIC_IMPORT = Pattern.compile("(?<![\\p{javaJavaIdentifierPart}.])import\\s++static\\s++(" + QUALIFIED_NAME + ")\\s*+;");

    /** A type-import-on-demand such as {@code import java.util.*;}, whose first group is the package, see {@link #wildcardImports(String)}. */
    private static final Pattern WILDCARD_IMPORT = Pattern.compile("(?<![\\p{javaJavaIdentifierPart}.])import\\s++(" + QUALIFIED_NAME + ")\\s*+\\.\\s*+\\*\\s*+;");

    /** A declaration of a type named {@code de}, see {@link #namesTheAresPackage(String)}. */
    private static final Pattern TYPE_DECLARATION_NAMED_DE = Pattern
            .compile("(?<![\\p{javaJavaIdentifierPart}.])(?:class|interface|enum|record)\\s++de(?!\\p{javaJavaIdentifierPart})");

    /** A declaration of a type variable named {@code de}, or such a name as a type argument, see {@link #namesTheAresPackage(String)}. */
    private static final Pattern TYPE_VARIABLE_NAMED_DE = Pattern.compile("[<,&]\\s*+de(?:\\s++extends(?!\\p{javaJavaIdentifierPart})|\\s*+[,>&])");

    /** A static-import-on-demand such as {@code import static example.Markers.*;}, whose first group is the type, see {@link #staticWildcardImports(String)}. */
    private static final Pattern STATIC_WILDCARD_IMPORT = Pattern
            .compile("(?<![\\p{javaJavaIdentifierPart}.])import\\s++static\\s++(" + QUALIFIED_NAME + ")\\s*+\\.\\s*+\\*\\s*+;");

    private static final Pattern WHITESPACE = Pattern.compile("\\s++");

    /** A declaration of a type, of any kind and at any depth; the second group is its simple name. */
    static final Pattern TYPE_DECLARATION = Pattern.compile("(@\\s*interface|(?<![\\p{javaJavaIdentifierPart}.])(?:class|interface|enum|record))\\s+(" + JAVA_IDENTIFIER + ")");

    /**
     * A named annotation argument such as {@code activated = false}, matched as a whole on the masked source. Its expression runs to the end of the argument and is
     * stripped afterwards: a lazy expression followed by trailing whitespace would try every offset of a masked literal as its end.
     */
    private static final Pattern NAMED_ARGUMENT = Pattern.compile("\\s*+([A-Za-z_]\\w*+)\\s*+=(?!=)(.*)", Pattern.DOTALL);

    static final String ACTIVATED_ARGUMENT = "activated";

    /** The name of a named argument after the comments and whitespace before it, group 1, on the masked text of the argument. */
    private static final Pattern NAMED_ARGUMENT_START = Pattern.compile("\\s*+(\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+)\\s*+=");

    private static final String VALUE_ARGUMENT = "value";

    private static final String WITHIN_PATH_ARGUMENT = "withinPath";

    static final String FALSE_LITERAL = "false";

    private static final String TEXT_BLOCK_DELIMITER = "\"\"\"";

    private static final Set<String> BOOLEAN_LITERALS = Set.of("true", FALSE_LITERAL);

    /**
     * One argument of an annotation.
     *
     * @param named       whether the argument is written with its name; a single unnamed argument is the {@code value}
     * @param text        the argument as written, including its comments, except a line comment at its end, see {@code lineComment}
     * @param expression  the value expression without comments, for evaluating it
     * @param lineComment the line comment at the end of the argument, e.g. {@code // course-specific policy}; null if it has none
     */
    record Argument(boolean named, String text, String expression, @Nullable String lineComment) {

        private String render() {
            return named ? text : VALUE_ARGUMENT + " = " + text;
        }
    }

    /**
     * One Ares {@code @Policy} annotation in a source file.
     *
     * @param start           offset of the {@code @}
     * @param end             offset after the annotation, including its argument list
     * @param name            the annotation as written, e.g. {@code @Policy}
     * @param beforeArguments the text between the name and the argument list as written, e.g. a comment; empty if there is no argument list
     * @param arguments       the arguments by name, in their order
     */
    record Annotation(int start, int end, String name, String beforeArguments, Map<String, Argument> arguments) {

        /**
         * Whether the arguments that decide the enforcement are written in a form this class evaluates. Only then do {@link #isActivated()} and
         * {@link #policyPath()} describe what Ares does: {@code value} must be absent or a plain string literal, and {@code activated} must be absent or the
         * literal {@code true} or {@code false}, each optionally in parentheses and with comments. Any other expression, such as
         * {@code "Security" + "Policy.yaml"}, {@code !true} or a constant, is valid Java that this class does not evaluate.
         *
         * @return whether the annotation can be evaluated
         */
        boolean isEvaluable() {
            Argument value = arguments.get(VALUE_ARGUMENT);
            Argument activated = arguments.get(ACTIVATED_ARGUMENT);
            return (value == null || plainStringContent(value).isPresent()) && (activated == null || BOOLEAN_LITERALS.contains(withoutOuterParentheses(activated.expression())));
        }

        /**
         * Requires {@link #isEvaluable()}.
         *
         * @return whether the annotation enforces its policy, i.e. its {@code activated} argument is absent or {@code true}
         */
        boolean isActivated() {
            Argument activated = arguments.get(ACTIVATED_ARGUMENT);
            return activated == null || !FALSE_LITERAL.equals(withoutOuterParentheses(activated.expression()));
        }

        /**
         * Requires {@link #isEvaluable()}. Ares resolves the policy path relative to the root of the tests repository, so the path is returned in its
         * normalized form relative to that root: {@code ./SecurityPolicy.yaml} and {@code test/../SecurityPolicy.yaml} both are {@code SecurityPolicy.yaml}.
         *
         * @return the policy file the annotation points to; empty if it has no {@code value}, in which case Ares applies its strict default policy
         */
        Optional<String> policyPath() {
            Argument value = arguments.get(VALUE_ARGUMENT);
            return value == null ? Optional.empty() : plainStringContent(value).map(AresPolicyAnnotations::normalizePath);
        }

        /**
         * @return the content of the argument if it is a plain string literal, i.e. one without escape sequences and not a text block, optionally in
         *         parentheses; empty for any other expression
         */
        private static Optional<String> plainStringContent(Argument argument) {
            String literal = withoutOuterParentheses(argument.expression());
            boolean plainString = literal.length() >= 2 && literal.startsWith("\"") && literal.endsWith("\"") && !literal.startsWith(TEXT_BLOCK_DELIMITER)
                    && literal.indexOf('\\') < 0 && literal.indexOf('"', 1) == literal.length() - 1;
            return plainString ? Optional.of(literal.substring(1, literal.length() - 1)) : Optional.empty();
        }

        /**
         * Removes the parentheses that enclose a whole expression, like {@code ((false))}, but not those of {@code (a) + (b)}. The expression is masked and its
         * parentheses are matched once, so that deeply nested parentheses are still read in linear time.
         */
        private static String withoutOuterParentheses(String expression) {
            String masked = mask(expression);
            int[] closing = closingParentheses(masked);
            int start = 0;
            int end = expression.length();
            boolean enclosed = true;
            while (enclosed) {
                while (start < end && Character.isWhitespace(expression.charAt(start))) {
                    start++;
                }
                while (end > start && Character.isWhitespace(expression.charAt(end - 1))) {
                    end--;
                }
                enclosed = start < end && masked.charAt(start) == '(' && closing[start] == end - 1;
                if (enclosed) {
                    start++;
                    end--;
                }
            }
            return expression.substring(start, end);
        }

        /**
         * @param masked a masked expression
         * @return for each opening parenthesis the offset of the one that closes it, and -1 for every other offset and an opening parenthesis without one
         */
        private static int[] closingParentheses(String masked) {
            int[] closing = new int[masked.length()];
            Arrays.fill(closing, -1);
            int[] open = new int[masked.length()];
            int depth = 0;
            for (int index = 0; index < masked.length(); index++) {
                char character = masked.charAt(index);
                if (character == '(') {
                    open[depth++] = index;
                }
                else if (character == ')' && depth > 0) {
                    closing[open[--depth]] = index;
                }
            }
            return closing;
        }
    }

    /**
     * @param packageName a package name
     * @return a pattern of the package and the dot after it as Java allows them to be written in the masked source: whitespace may surround each dot
     */
    static String packagePrefix(String packageName) {
        StringJoiner pattern = new StringJoiner("\\s*+\\.\\s*+", "", "\\s*+\\.\\s*+");
        for (String segment : packageName.split("\\.")) {
            pattern.add(Pattern.quote(segment));
        }
        return pattern.toString();
    }

    /**
     * @return the path in normalized form with forward slashes, e.g. {@code SecurityPolicy.yaml} for {@code ./SecurityPolicy.yaml}; the path as written
     *         if it is not a valid path
     */
    private static String normalizePath(String path) {
        try {
            String normalized = Path.of(path).normalize().toString().replace('\\', '/');
            return normalized.isEmpty() ? path : normalized;
        }
        catch (InvalidPathException _) {
            return path;
        }
    }

    private AresPolicyAnnotations() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Switches every Ares {@code @Policy} annotation of the source on or off, see {@link #setActive(String, Predicate)}.
     *
     * @param source the content of a Java file
     * @param active whether the annotations should enforce their policy
     * @return the rewritten source
     */
    static String setActive(String source, boolean active) {
        return setActive(source, _ -> active);
    }

    /**
     * Switches every Ares {@code @Policy} annotation of the source on or off, as if its package declared no other type named {@code Policy}, see
     * {@link #setActive(String, Predicate, boolean)}.
     *
     * @param source the content of a Java file
     * @param active whether each annotation should enforce its policy
     * @return the rewritten source
     */
    static String setActive(String source, Predicate<Annotation> active) {
        return setActive(source, active, false);
    }

    /**
     * Switches every Ares {@code @Policy} annotation of the source on or off. Only the {@code activated} argument changes; the policy path and every other
     * argument are kept, so switching an annotation off and on again restores its policy and its activation. Its spelling may change: an implicit
     * {@code value} becomes a named one, e.g. {@code @Policy(value = "custom.yaml")} for {@code @Policy("custom.yaml")}, and an explicit
     * {@code activated = true} is left out. An annotation that already has the requested state is not touched. The simple name {@code Policy} is resolved
     * like the evaluation resolves it, see {@link #find(String, boolean)}.
     *
     * @param source                the content of a Java file
     * @param active                whether each annotation should enforce its policy
     * @param packageDeclaresPolicy whether the package of the source declares a top-level type named {@code Policy} in any file of the repository
     * @return the rewritten source
     */
    static String setActive(String source, Predicate<Annotation> active, boolean packageDeclaresPolicy) {
        StringBuilder result = new StringBuilder(source);
        List<Annotation> annotations = find(source, packageDeclaresPolicy);
        // Replace from the end, so the offsets of the annotations before stay valid.
        for (int i = annotations.size() - 1; i >= 0; i--) {
            Annotation annotation = annotations.get(i);
            boolean activate = active.test(annotation);
            if (annotation.isActivated() != activate) {
                String rendered = render(annotation, activate);
                // Without its argument list, the name would run into a token that follows directly, e.g. @Policy(activated = false)class becomes
                // @Policyclass, so a space separates them.
                boolean runsIntoNext = annotation.end() < source.length() && Character.isJavaIdentifierPart(source.charAt(annotation.end()))
                        && Character.isJavaIdentifierPart(rendered.charAt(rendered.length() - 1));
                result.replace(annotation.start(), annotation.end(), runsIntoNext ? rendered + " " : rendered);
            }
        }
        return result.toString();
    }

    /**
     * Renders an annotation that points to another policy file, or to none. Only the {@code value} argument changes; an unnamed value stays unnamed if it
     * remains the only argument, and the {@code activated} argument and every other argument are kept. Without a policy file the annotation makes Ares apply
     * its strict default policy.
     *
     * @param annotation an evaluable annotation, see {@link Annotation#isEvaluable()}
     * @param policyPath the validated path of the policy file relative to the repository root, without quotes and backslashes; null for none
     * @return the annotation as it should be written
     */
    static String withPolicyPath(Annotation annotation, @Nullable String policyPath) {
        Map<String, Argument> arguments = new LinkedHashMap<>();
        if (policyPath != null) {
            String literal = quote(policyPath);
            Argument previous = annotation.arguments().get(VALUE_ARGUMENT);
            // A value that was written without its name stays so while it is the only argument; a new one is written with its name, like the templates do.
            boolean named = previous == null || previous.named() || annotation.arguments().keySet().stream().anyMatch(name -> !VALUE_ARGUMENT.equals(name));
            // A line comment after the previous value stays after the new one.
            arguments.put(VALUE_ARGUMENT, new Argument(named, named ? VALUE_ARGUMENT + " = " + literal : literal, literal, previous == null ? null : previous.lineComment()));
        }
        annotation.arguments().forEach((name, argument) -> {
            if (!VALUE_ARGUMENT.equals(name)) {
                arguments.put(name, argument);
            }
        });
        // A comment between the name and the argument list stays; without arguments the empty list stays as well, so a line comment cannot swallow the code after it.
        if (arguments.isEmpty()) {
            return annotation.beforeArguments().isBlank() ? annotation.name() : annotation.name() + annotation.beforeArguments() + "()";
        }
        return renderArguments(annotation, List.copyOf(arguments.values()), true);
    }

    /**
     * @return whether the arguments of the method annotation other than {@code value} and {@code activated} differ from those of the class annotation, also
     *         when the method annotation leaves out one the class annotation sets, e.g. {@code withinPath}, so Ares applies its default for the method
     */
    private static boolean hasOwnArguments(Annotation methodAnnotation, Annotation classAnnotation) {
        Map<String, String> own = otherArguments(methodAnnotation);
        // The same expression can name another constant in the method than in the class, e.g. a field the class declares instead of a static import, so only
        // equal literals make the method annotation redundant.
        return !own.equals(otherArguments(classAnnotation)) || own.values().stream().anyMatch(expression -> !STRING_LITERAL.matcher(expression.strip()).matches());
    }

    /**
     * @param annotation an annotation
     * @return the expressions of its arguments other than {@code value} and {@code activated}, e.g. {@code withinPath}, by their name
     */
    static Map<String, String> otherArguments(Annotation annotation) {
        Map<String, String> arguments = new LinkedHashMap<>();
        annotation.arguments().forEach((name, argument) -> {
            if (!VALUE_ARGUMENT.equals(name) && !ACTIVATED_ARGUMENT.equals(name)) {
                arguments.put(name, argument.expression());
            }
        });
        return arguments;
    }

    /**
     * @param source the content of a Java file
     * @return whether the source declares or imports a type or declares a type variable named {@code de}, which shadows the first package of the fully
     *         qualified Ares annotations where it is in scope; a use as a type argument counts too, since the name then refers to such a type
     */
    static boolean namesTheAresPackage(String source) {
        if (!source.contains("de")) {
            return false;
        }
        String masked = mask(source);
        // A single-type import of a type named de, e.g. import example.de;, shadows the package in the whole file (JLS 6.4.1), like a single-static import of
        // such a member type. Annotations are read as whitespace, so an annotated type variable, e.g. <@Marker de>, counts too.
        // The source is also read with its annotations, since removing them as uses would remove an annotation type declared as @interface de, too.
        return singleTypeImports(masked).stream().anyMatch(imported -> imported.equals("de") || imported.endsWith(".de")) || namesATypeDe(masked)
                || namesATypeDe(AresTestCases.withoutAnnotations(masked));
    }

    /** @return whether the masked source declares a type or a type variable named {@code de}, or uses such a name as a type argument */
    private static boolean namesATypeDe(String masked) {
        return TYPE_DECLARATION_NAMED_DE.matcher(masked).find() || TYPE_VARIABLE_NAMED_DE.matcher(masked).find();
    }

    /**
     * Renders the annotation for a test method, with the same {@code withinPath} argument as the annotation of its class, so Ares resolves the policy file the
     * same way. It is always written with the fully qualified name: a simple name could refer to another type at the method, e.g. an annotation type that the
     * class declares or inherits from a superclass in another file, which the analysis of one file cannot see.
     *
     * @param classAnnotation the evaluable annotation of the test class
     * @param policyPath      the validated path of the policy file relative to the repository root, without quotes and backslashes
     * @return the annotation as it should be written
     */
    static String methodAnnotation(Annotation classAnnotation, String policyPath) {
        StringJoiner rendered = new StringJoiner(", ", "@" + ARES_POLICY + "(", ")");
        rendered.add(VALUE_ARGUMENT + " = " + quote(policyPath));
        Argument withinPath = classAnnotation.arguments().get(WITHIN_PATH_ARGUMENT);
        // Another expression, e.g. a constant, could mean something else inside the class than at the class annotation, e.g. a field of the class instead of
        // a static import, so only a literal is copied.
        if (withinPath != null && !STRING_LITERAL.matcher(withinPath.expression().strip()).matches()) {
            throw new UncopyableWithinPathException();
        }
        if (withinPath != null) {
            rendered.add(withinPath.render());
        }
        return rendered.toString();
    }

    /**
     * Rewrites the {@code @Policy} annotations of a test class so that its test cases use the given policy files: the annotation of the class points to
     * {@code classPolicyPath}, every test method in {@code methodPolicyPaths} gets an annotation that points to its file, the annotations of the methods in
     * {@code keptMethods} stay as they are, and the annotations of the other methods are removed, except one whose other arguments differ from those of the
     * class annotation, e.g. another or no {@code withinPath}, which keeps them and points to {@code classPolicyPath}, or to no policy file if the class has none.
     * Annotations that already point to the right file are not touched, and new method annotations go on their own line above the method's first test annotation,
     * indented like it.
     *
     * @param path              the path of the file relative to the repository root
     * @param source            the content of a Java file with exactly one test class, whose annotation is evaluable
     * @param classPolicyPath   the validated policy path for the class annotation; null for the strict default policy
     * @param methodPolicyPaths the validated policy path for each test method that uses another policy than the class
     * @param keptMethods       the test methods whose annotation overrides the class without a policy file and stays, such as a switched-off one
     * @return the rewritten source
     */
    static String assign(String path, String source, @Nullable String classPolicyPath, Map<String, String> methodPolicyPaths, Set<String> keptMethods) {
        return assign(path, source, classPolicyPath, methodPolicyPaths, keptMethods, AresTestSources.RepositoryTypes.NONE);
    }

    /**
     * Like {@link #assign(String, String, String, Map, Set)}, resolving the simple names of annotations across the repository like the evaluation does.
     *
     * @param repositoryTypes the types of the repository that change how the annotations of the file are read, see {@link AresTestSources.RepositoryTypes}
     */
    static String assign(String path, String source, @Nullable String classPolicyPath, Map<String, String> methodPolicyPaths, Set<String> keptMethods,
            AresTestSources.RepositoryTypes repositoryTypes) {
        AresTestSources.TypeDeclaration type = AresTestSources.relevantType(AresTestSources.analyze(path, source, repositoryTypes))
                .filter(declaration -> declaration.policies().size() == 1)
                .orElseThrow(() -> new IllegalArgumentException("The file " + path + " has no test class with one @Policy annotation"));
        Annotation classAnnotation = type.policies().getFirst();
        Edits edits = new Edits();
        if (!classAnnotation.policyPath().equals(Optional.ofNullable(classPolicyPath))) {
            edits.replace(classAnnotation.start(), classAnnotation.end(), withPolicyPath(classAnnotation, classPolicyPath));
        }
        type.methodPolicies().forEach((method, annotation) -> {
            boolean kept = keptMethods.contains(method);
            // A method annotation with arguments of its own, e.g. another withinPath, is not redundant under a class annotation with a policy file: it points
            // to that policy instead of being removed, so its arguments stay.
            String target = methodPolicyPaths.getOrDefault(method, classPolicyPath != null && !kept && hasOwnArguments(annotation, classAnnotation) ? classPolicyPath : null);
            rewriteMethodAnnotation(edits, source, classAnnotation, annotation, target, kept);
        });
        addMethodAnnotations(edits, path, source, type, classAnnotation, methodPolicyPaths, repositoryTypes);
        return edits.applyTo(source);
    }

    /**
     * Edits of a source, each replacing the range [start, end) of the original source. They are applied from the end, so the offsets of the others stay
     * valid.
     */
    private static final class Edits {

        private final List<int[]> ranges = new ArrayList<>();

        private final List<String> replacements = new ArrayList<>();

        void replace(int start, int end, String replacement) {
            ranges.add(new int[] { start, end });
            replacements.add(replacement);
        }

        String applyTo(String source) {
            List<Integer> order = new ArrayList<>();
            for (int index = 0; index < ranges.size(); index++) {
                order.add(index);
            }
            order.sort((first, second) -> Integer.compare(ranges.get(second)[0], ranges.get(first)[0]));
            StringBuilder result = new StringBuilder(source);
            for (int index : order) {
                int start = ranges.get(index)[0];
                int end = ranges.get(index)[1];
                String replacement = replacements.get(index);
                // A shorter annotation, or none, must not join the tokens around it, e.g. @Policy("P.yaml")class to @Policyclass, or
                // @Test@Policy("P.yaml")void to @Testvoid.
                // By code points, since a character outside the Basic Multilingual Plane, e.g. of an identifier, takes two UTF-16 units.
                boolean identifierBefore = replacement.isEmpty() ? start > 0 && Character.isJavaIdentifierPart(source.codePointBefore(start))
                        : Character.isJavaIdentifierPart(replacement.codePointBefore(replacement.length()));
                boolean identifierAfter = end < source.length() && Character.isJavaIdentifierPart(source.codePointAt(end));
                result.replace(start, end, identifierBefore && identifierAfter ? replacement + " " : replacement);
            }
            return result.toString();
        }
    }

    /**
     * Points an existing method annotation to its target, keeps it, or removes it.
     *
     * @param target the policy path the annotation points to after the change; null if it uses no policy file of its own
     * @param kept   whether the annotation overrides the class without a policy file and stays, such as a switched-off one
     */
    private static void rewriteMethodAnnotation(Edits edits, String source, Annotation classAnnotation, Annotation annotation, @Nullable String target, boolean kept) {
        if (target == null && kept) {
            return;
        }
        if (target == null && hasOwnArguments(annotation, classAnnotation)) {
            // Released to the strict default policy, the annotation keeps its own arguments, e.g. another withinPath, but no longer names a policy file.
            if (annotation.policyPath().isPresent()) {
                edits.replace(annotation.start(), annotation.end(), withPolicyPath(annotation, null));
            }
            return;
        }
        if (target == null) {
            int[] line = lineRange(source, annotation.start(), annotation.end());
            edits.replace(line[0], line[1], "");
        }
        else if (!annotation.policyPath().equals(Optional.of(target))) {
            edits.replace(annotation.start(), annotation.end(), withPolicyPath(annotation, target));
        }
    }

    /**
     * Adds an annotation to every test method that uses another policy than the class and has none yet, on its own line above the method's first test
     * annotation, indented like it.
     */
    private static void addMethodAnnotations(Edits edits, String path, String source, AresTestSources.TypeDeclaration type, Annotation classAnnotation,
            Map<String, String> methodPolicyPaths, AresTestSources.RepositoryTypes repositoryTypes) {
        Map<String, Integer> testAnnotations = AresTestCases.testAnnotationOffsets(source, type.simpleName(), repositoryTypes);
        String lineSeparator = lineSeparatorOf(source);
        // The fully qualified name of a new annotation starts with de, which a type named de shadows where it is in scope (JLS 6.5.4.1), e.g. a member type of
        // the class or of a superclass in another file. Such a name cannot refer to Ares there, so the rewrite is refused.
        boolean aresShadowed = repositoryTypes.shadowsAres() || namesTheAresPackage(source);
        methodPolicyPaths.forEach((method, target) -> {
            if (type.methodPolicies().containsKey(method)) {
                return;
            }
            if (aresShadowed) {
                throw new ShadowedAresPackageException();
            }
            Integer offset = testAnnotations.get(method);
            if (offset == null) {
                throw new IllegalArgumentException("The test class in " + path + " has no test case " + method);
            }
            int lineStart = lineStart(source, offset);
            String indentation = source.substring(lineStart, offset);
            String annotation = methodAnnotation(classAnnotation, target);
            if (indentation.isBlank()) {
                edits.replace(lineStart, lineStart, indentation + annotation + lineSeparator);
            }
            else {
                edits.replace(offset, offset, annotation + " ");
            }
        });
    }

    /**
     * @return the offset where the line of the offset starts; a line ends at a carriage return, a line feed or both (JLS 3.4)
     */
    private static int lineStart(String source, int offset) {
        return Math.max(source.lastIndexOf('\n', offset - 1), source.lastIndexOf('\r', offset - 1)) + 1;
    }

    /**
     * @return the line terminator the source uses, so that a new line matches the lines around it
     */
    private static String lineSeparatorOf(String source) {
        if (source.contains("\r\n")) {
            return "\r\n";
        }
        return source.indexOf('\r') >= 0 && source.indexOf('\n') < 0 ? "\r" : "\n";
    }

    /**
     * @return the range to remove for an annotation: its whole line if nothing else is on it, otherwise the annotation and the whitespace after it
     */
    private static int[] lineRange(String source, int start, int end) {
        int lineStart = lineStart(source, start);
        int after = end;
        while (after < source.length() && (source.charAt(after) == ' ' || source.charAt(after) == '\t')) {
            after++;
        }
        boolean aloneOnLine = source.substring(lineStart, start).isBlank() && (after == source.length() || source.charAt(after) == '\n' || source.charAt(after) == '\r');
        if (!aloneOnLine) {
            return new int[] { start, after };
        }
        int lineEnd = after;
        if (lineEnd < source.length() && source.charAt(lineEnd) == '\r') {
            lineEnd++;
        }
        if (lineEnd < source.length() && source.charAt(lineEnd) == '\n') {
            lineEnd++;
        }
        return new int[] { lineStart, lineEnd };
    }

    private static String quote(String policyPath) {
        if (policyPath.indexOf('"') >= 0 || policyPath.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("A policy path must not contain quotes or backslashes: " + policyPath);
        }
        return "\"" + policyPath + "\"";
    }

    private static String render(Annotation annotation, boolean active) {
        Map<String, Argument> arguments = new LinkedHashMap<>(annotation.arguments());
        Argument removed = active ? arguments.get(ACTIVATED_ARGUMENT) : null;
        String keptComment = removed == null ? "" : commentBeforeName(removed.text()).strip();
        arguments = active ? ActivationFlag.removed(arguments, keptComment) : ActivationFlag.deactivated(arguments);
        if (arguments.isEmpty()) {
            // A comment before the argument list stays, and so do its parentheses, because a line comment would otherwise swallow the code after them.
            if (!keptComment.isEmpty()) {
                // Inside the empty argument list, the comment would be lost on the next change, so it stands before the list.
                String before = annotation.beforeArguments().isBlank() ? "" : annotation.beforeArguments();
                return annotation.name() + before + " " + keptComment + "\n()";
            }
            return annotation.beforeArguments().isBlank() ? annotation.name() : annotation.name() + annotation.beforeArguments() + "()";
        }
        return renderArguments(annotation, List.copyOf(arguments.values()), false);
    }

    /**
     * Renders an annotation with the arguments. The separator of an argument with a line comment at its end stands before the comment, which ends its line,
     * so the code after it stays code.
     *
     * @param unnamedSingle whether a single argument keeps the form it is written in, e.g. an unnamed value
     */
    private static String renderArguments(Annotation annotation, List<Argument> values, boolean unnamedSingle) {
        StringBuilder rendered = new StringBuilder(annotation.name()).append(annotation.beforeArguments()).append('(');
        for (int index = 0; index < values.size(); index++) {
            Argument argument = values.get(index);
            boolean last = index == values.size() - 1;
            rendered.append(unnamedSingle && values.size() == 1 ? argument.text() : argument.render()).append(last ? "" : ", ");
            if (argument.lineComment() != null) {
                rendered.append(last ? " " : "").append(argument.lineComment()).append('\n');
            }
        }
        return rendered.append(')').toString();
    }

    /** @return the comments and whitespace before the name of a named argument as written, e.g. {@code // why\n} of {@code // why\nactivated = true} */
    static String commentBeforeName(String argumentText) {
        Matcher name = NAMED_ARGUMENT_START.matcher(mask(argumentText));
        return name.lookingAt() ? argumentText.substring(0, name.start(1)) : "";
    }

    /**
     * @param source the content of a Java file
     * @return the Ares {@code @Policy} annotations of the source, in their order, as if its package declared no other type named {@code Policy}
     */
    static List<Annotation> find(String source) {
        return find(source, false);
    }

    /**
     * @param source                the content of a Java file
     * @param packageDeclaresPolicy whether the package of the source declares a top-level type named {@code Policy}, which shadows the Ares one that a
     *                                  wildcard import provides
     * @return the Ares {@code @Policy} annotations of the source, in their order
     */
    static List<Annotation> find(String source, boolean packageDeclaresPolicy) {
        String masked = mask(source);
        String withoutComments = maskComments(source);
        JavaSourceIndex index = JavaSourceIndex.of(masked);
        boolean simpleNameIsAres = index.simpleNameRefersTo(ARES_POLICY, packageDeclaresPolicy);
        Sources sources = new Sources(source, withoutComments, masked, index);
        List<Annotation> annotations = new ArrayList<>();
        Matcher names = POLICY_ANNOTATION_NAME.matcher(masked);
        int from = 0;
        while (from < masked.length() && names.find(from)) {
            from = names.end();
            boolean qualified = names.group(1) != null;
            if (qualified || (simpleNameIsAres && !followsADot(masked, names.start()) && !index.isShadowedAt("Policy", names.start()))) {
                Optional<Annotation> annotation = annotation(sources, names.start(), names.end());
                if (annotation.isPresent()) {
                    annotations.add(annotation.get());
                    // An annotation in the arguments of this one annotates no type, so the arguments are not read again for it.
                    from = Math.max(from, annotation.get().end());
                }
            }
        }
        return annotations;
    }

    /**
     * @param nameStart the offset of the {@code @} of an Ares {@code @Policy} annotation
     * @param nameEnd   the offset after its name
     * @return the annotation with its arguments; empty if it is incomplete, e.g. in a file that does not compile, so that it is left alone
     */
    private static Optional<Annotation> annotation(Sources sources, int nameStart, int nameEnd) {
        String masked = sources.masked();
        int end = nameEnd;
        int open = skipWhitespace(masked, end);
        Map<String, Argument> arguments = new LinkedHashMap<>();
        String beforeArguments = "";
        if (open < masked.length() && masked.charAt(open) == '(') {
            int close = sources.index().closingBracket(open);
            if (close < 0) {
                return Optional.empty();
            }
            arguments = parseArguments(sources, open + 1, close);
            beforeArguments = sources.original().substring(nameEnd, open);
            end = close + 1;
        }
        return Optional.of(new Annotation(nameStart, end, sources.original().substring(nameStart, nameEnd), beforeArguments, arguments));
    }

    /**
     * An {@code @} starts a new token, so a modifier or another annotation right before it, e.g. {@code public@Policy} or {@code @Public@Policy}, does not
     * make it part of a longer name. Only a dot before it does, as in the qualified type {@code Outer. @Policy Inner}, whose annotation is no Ares marker.
     *
     * @return whether the last character before the {@code @}, apart from whitespace, is a dot
     */
    static boolean followsADot(String masked, int at) {
        int before = at - 1;
        while (before >= 0 && Character.isWhitespace(masked.charAt(before))) {
            before--;
        }
        return before >= 0 && masked.charAt(before) == '.';
    }

    /**
     * @param masked the masked content of a Java file
     * @return the types its single-type imports import and the members its single-static imports import, which may be member types, without the
     *         whitespace Java allows around their dots
     */
    static List<String> singleTypeImports(String masked) {
        return SINGLE_TYPE_IMPORT.matcher(masked).results().map(imported -> WHITESPACE.matcher(imported.group(1)).replaceAll("")).toList();
    }

    /**
     * @param masked the masked content of a Java file
     * @return the types its single-type imports import, without those of single-static imports and without the whitespace Java allows around their dots
     */
    static List<String> singleNonStaticImports(String masked) {
        return SINGLE_NON_STATIC_IMPORT.matcher(masked).results().map(imported -> WHITESPACE.matcher(imported.group(1)).replaceAll("")).toList();
    }

    /**
     * @param masked the masked content of a Java file
     * @return the members its single-static imports import, each a member type, a field or a method, without the whitespace Java allows around their dots
     */
    static List<String> singleStaticImports(String masked) {
        return SINGLE_STATIC_IMPORT.matcher(masked).results().map(imported -> WHITESPACE.matcher(imported.group(1)).replaceAll("")).toList();
    }

    /**
     * @param masked the masked content of a Java file
     * @return the packages and types whose members its type-imports-on-demand import, without the whitespace Java allows around their dots
     */
    static List<String> wildcardImports(String masked) {
        return WILDCARD_IMPORT.matcher(masked).results().map(imported -> WHITESPACE.matcher(imported.group(1)).replaceAll("")).toList();
    }

    /**
     * @param masked the masked content of a Java file
     * @return the types whose static members, member types included, its static-imports-on-demand import, without the whitespace Java allows around their
     *         dots
     */
    static List<String> staticWildcardImports(String masked) {
        return STATIC_WILDCARD_IMPORT.matcher(masked).results().map(imported -> WHITESPACE.matcher(imported.group(1)).replaceAll("")).toList();
    }

    /**
     * @return the packages and types whose members the wildcard imports of the masked source import, sorted, each once: a static one with {@code static}
     *         before it, e.g. {@code static example.Markers}, since it may import member types as well
     */
    static List<String> allWildcardImports(String masked) {
        return Stream.concat(wildcardImports(masked).stream(), staticWildcardImports(masked).stream().map(type -> "static " + type)).distinct().sorted().toList();
    }

    private static int skipWhitespace(String text, int from) {
        int index = from;
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        return index;
    }

    /**
     * The same source three times, with equal offsets: as written, without comments, and with comments and literal contents masked.
     */
    private record Sources(String original, String withoutComments, String masked, JavaSourceIndex index) {
    }

    /**
     * Splits the argument list between {@code from} and {@code to} at its top-level commas and returns each argument by name. A single unnamed argument is
     * the {@code value}, as in Java.
     */
    private static Map<String, Argument> parseArguments(Sources sources, int from, int to) {
        String masked = sources.masked();
        Map<String, Argument> arguments = new LinkedHashMap<>();
        int depth = 0;
        int argumentStart = from;
        for (int index = from; index <= to; index++) {
            char character = index < to ? masked.charAt(index) : ',';
            if (character == '(' || character == '{' || character == '[') {
                depth++;
            }
            else if (character == ')' || character == '}' || character == ']') {
                depth--;
            }
            else if (character == ',' && depth == 0) {
                addArgument(arguments, sources, argumentStart, index);
                argumentStart = index + 1;
            }
        }
        return arguments;
    }

    /**
     * Adds the argument between {@code from} and {@code to}. Its name is read from the masked source, so a comment before it does not hide it. Its text
     * keeps every comment, except a line comment at its end, which is kept apart, so that the argument separator can stand before it, and what follows it.
     */
    private static void addArgument(Map<String, Argument> arguments, Sources sources, int from, int to) {
        String original = sources.original();
        String withoutComments = sources.withoutComments();
        int codeEnd = lastNonWhitespace(withoutComments, from, to);
        if (codeEnd == from) {
            // Only whitespace and comments, e.g. after a trailing comma; the comments stay behind the argument before them.
            ActivationFlag.keepBehindLastArgument(arguments, original.substring(from, to).strip());
            return;
        }
        int textEnd = lastNonWhitespace(original, from, to);
        int lineComment = lineCommentStart(original.substring(codeEnd, textEnd));
        String trailingComment = null;
        if (lineComment >= 0) {
            // The line comment and every comment after it on later lines, which only a line break may follow.
            int commentStart = codeEnd + lineComment;
            trailingComment = original.substring(commentStart, textEnd).stripTrailing();
            textEnd = lastNonWhitespace(original, from, commentStart);
        }
        String text = original.substring(skipWhitespace(original, from), textEnd);
        Matcher named = NAMED_ARGUMENT.matcher(sources.masked().substring(from, to));
        if (named.matches()) {
            String expression = withoutComments.substring(from + named.start(2), from + named.end(2)).strip();
            arguments.put(named.group(1), new Argument(true, text, expression, trailingComment));
        }
        else {
            arguments.put(VALUE_ARGUMENT, new Argument(false, text, withoutComments.substring(from, to).strip(), trailingComment));
        }
    }

    /**
     * @param commentsOnly text that consists of whitespace and comments only, e.g. the end of an argument after its code
     * @return the offset of its first line comment, or -1 if it has none; a {@code //} inside a block comment, e.g. in a URL, starts no line comment
     */
    private static int lineCommentStart(String commentsOnly) {
        int index = 0;
        while (index < commentsOnly.length() - 1) {
            if (commentsOnly.startsWith("//", index)) {
                return index;
            }
            if (commentsOnly.startsWith("/*", index)) {
                int end = commentsOnly.indexOf("*/", index + 2);
                if (end < 0) {
                    return -1;
                }
                index = end + 2;
            }
            else {
                index++;
            }
        }
        return -1;
    }

    /**
     * @return the offset after the last character between {@code from} and {@code to} that is not whitespace, or {@code from} if there is none
     */
    private static int lastNonWhitespace(String text, int from, int to) {
        int end = to;
        while (end > from && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        return end;
    }

    /**
     * Replaces comments and the contents of string, character and text block literals by spaces. Line breaks and the quotes of literals are kept, so
     * every offset and line of the result matches the source.
     *
     * @param source the content of a Java file
     * @return the masked source
     */
    static String mask(String source) {
        return mask(source, true);
    }

    /**
     * Replaces only the comments by spaces, keeping every offset, so the values of literals can still be read.
     */
    static String maskComments(String source) {
        return mask(source, false);
    }

    private static String mask(String source, boolean maskLiterals) {
        StringBuilder masked = new StringBuilder(source.length());
        int index = 0;
        while (index < source.length()) {
            char character = source.charAt(index);
            if (source.startsWith("//", index)) {
                index = maskUntil(source, masked, index, lineEnd(source, index), 0);
            }
            else if (source.startsWith("/*", index)) {
                int close = source.indexOf("*/", index + 2);
                index = maskUntil(source, masked, index, close < 0 ? -1 : close + 2, 0);
            }
            else if (source.startsWith(TEXT_BLOCK_DELIMITER, index)) {
                masked.append(TEXT_BLOCK_DELIMITER);
                index = maskLiteral(source, masked, index + 3, TEXT_BLOCK_DELIMITER, maskLiterals);
            }
            else if (character == '"' || character == '\'') {
                masked.append(character);
                index = maskLiteral(source, masked, index + 1, String.valueOf(character), maskLiterals);
            }
            else {
                masked.append(character);
                index++;
            }
        }
        return masked.toString();
    }

    /**
     * @return the offset of the line terminator that ends the line at the offset, a carriage return or a line feed (JLS 3.4); -1 if it is the last line
     */
    private static int lineEnd(String source, int from) {
        for (int index = from; index < source.length(); index++) {
            if (isLineTerminator(source.charAt(index))) {
                return index;
            }
        }
        return -1;
    }

    private static boolean isLineTerminator(char character) {
        return character == '\n' || character == '\r';
    }

    /**
     * Masks the source from {@code from} up to {@code to} (exclusive, or the end of the source if negative) and appends {@code keep} characters unmasked.
     */
    private static int maskUntil(String source, StringBuilder masked, int from, int to, int keep) {
        int end = to < 0 ? source.length() : to;
        for (int index = from; index < end; index++) {
            char character = source.charAt(index);
            masked.append(isLineTerminator(character) ? character : ' ');
        }
        return end + keep;
    }

    /**
     * Appends the content of a literal that started before {@code from}, masked or as written, and its closing delimiter.
     *
     * @return the offset after the closing delimiter
     */
    private static int maskLiteral(String source, StringBuilder masked, int from, String delimiter, boolean maskContent) {
        int index = from;
        while (index < source.length()) {
            if (source.charAt(index) == '\\' && index + 1 < source.length()) {
                appendLiteralCharacter(masked, source.charAt(index), maskContent);
                appendLiteralCharacter(masked, source.charAt(index + 1), maskContent);
                index += 2;
            }
            else if (source.startsWith(delimiter, index)) {
                masked.append(delimiter);
                return index + delimiter.length();
            }
            else {
                appendLiteralCharacter(masked, source.charAt(index), maskContent);
                index++;
            }
        }
        return index;
    }

    private static void appendLiteralCharacter(StringBuilder masked, char character, boolean maskContent) {
        masked.append(!maskContent || isLineTerminator(character) ? character : ' ');
    }

    /**
     * A type named like the first package of Ares, which shadows that package in the fully qualified name of a method annotation, see
     * {@link #methodAnnotation(Annotation, String)}.
     */
    static final class ShadowedAresPackageException extends RuntimeException {

        private ShadowedAresPackageException() {
            super("A type named de shadows the package of the Ares annotations");
        }
    }

    /**
     * The {@code withinPath} of a class annotation that is no string literal, which a method annotation cannot copy, see
     * {@link #methodAnnotation(Annotation, String)}.
     */
    static final class UncopyableWithinPathException extends RuntimeException {

        private UncopyableWithinPathException() {
            super("The withinPath of the class annotation is no string literal");
        }
    }

}
