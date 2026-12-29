package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

/**
 * Pure (sandbox-free) gates that hold the final candidate to the approved specification's ownership decisions, which the differential build oracle cannot see: it proves
 * the tests distinguish solution from template, not that students still perform the work the approved specification assigned them. The final candidate maps are checked
 * against the immutable approved Design table and Public API before persistence:
 * <ul>
 * <li><b>Ownership.</b> Student-created types exist only in the reference solution, stubbed types ship in the template, and given types ship byte-identical in both.</li>
 * <li><b>Given-type dependencies.</b> Given code never references a student-created type, which does not exist in the template it ships in.</li>
 * <li><b>To-do anchors.</b> Every stubbed seam owner carries a to-do comment, and neither given types nor graded tests carry one.</li>
 * <li><b>Diagram requirement.</b> Whether the approved design needs a class diagram in the statement.</li>
 * </ul>
 * Static and side-effect-free like {@link ExerciseIntegrityGate}, so the gates are unit-testable without Docker; the lexical machinery lives in {@link JavaSourceInspector}.
 */
public final class ApprovedOwnershipGate {

    private static final Pattern JAVA_IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");

    private static final Pattern MISSING_METHOD = Pattern.compile("(?m)^([^\\r\\n]*?/([\\w$]+)\\.java):(?:\\[\\d+,\\d+]|\\d+):?[^\\n]*cannot find symbol\\R"
            + "(?:[^\\n]*\\R){0,2}?[^\\n]*symbol:\\s*method\\s+([\\w$]+)\\(([^\\r\\n]*)\\)\\R" + "[^\\n]*location:\\s*(?:variable\\s+[\\w$]+\\s+of\\s+type|class)\\s+([\\w.$]+)");

    private static final Pattern MISSING_CONSTRUCTOR = Pattern.compile(
            "(?m)^([^\\r\\n]*?/([\\w$]+)\\.java):(?:\\[\\d+,\\d+]|\\d+):?[^\\r\\n]*constructor\\s+([\\w$]+)\\s+in\\s+class\\s+([\\w.$]+)\\s+cannot be applied to given types;\\R"
                    + "(?:[^\\n]*\\R){0,4}?[^\\n]*required:[^\\r\\n]*\\R[^\\n]*found:\\s*([^\\r\\n]*)");

    /** A to-do comment: a line comment, a block or doc comment opening, or a continuation line of one, whose text starts with the to-do marker. */
    private static final Pattern TODO_COMMENT = Pattern.compile("(?m)(?://|/\\*+|^\\s*\\*)\\s*TODO\\b");

    /** A type declaration header on masked source. */
    private static final Pattern TYPE_DECLARATION = Pattern.compile("(?<![\\w$])(?:class|interface|enum|record)\\s+([A-Za-z_$][\\w$]*)");

    /** A to-do marker labelled with an internal seam ID, such as the marker followed by {@code S1:} or {@code (S1)}. Possessive, so a long blank run cannot backtrack. */
    private static final Pattern TODO_SEAM_LABEL = Pattern.compile("\\bTODO\\s*+(?:[-\\[(:]\\s*+)?S[1-9]\\d*+\\b");

    private static final String STUBBED = "stubbed";

    private static final String GIVEN = "given";

    private static final String JAVA_SUFFIX = ".java";

    private static final Set<String> NON_SOURCE_TYPE_FILE_SUFFIXES = Set.of(".class", ".md", ".orig", ".txt");

    private ApprovedOwnershipGate() {
    }

    /**
     * Whether the statement must show a class diagram, decided from the approved design rather than by the specification author, for whom declining is always cheaper: the
     * exercise's own Design-table types extend or implement one another, or at least two of them are student-owned (stubbed or student-created). A single student-owned type
     * without relations among the exercise's types needs no overview.
     *
     * @param approvedSpec the approved specification
     * @return whether the final statement must contain a PlantUML class diagram
     */
    public static boolean diagramRequired(@Nullable String approvedSpec) {
        if (approvedSpec == null || approvedSpec.isBlank()) {
            return false;
        }
        List<StageChecks.DesignRow> rows = StageChecks.designTableRows(approvedSpec);
        long studentOwned = rows.stream().filter(row -> STUBBED.equals(row.status()) || "student-creates".equals(row.status())).map(StageChecks.DesignRow::type).distinct().count();
        if (studentOwned >= 2) {
            return true;
        }
        Set<String> designTypes = rows.stream().map(StageChecks.DesignRow::type).collect(Collectors.toSet());
        ApprovedStructuralContract.ParseResult contract = ApprovedStructuralContract.parse(approvedSpec, designTypes,
                Set.copyOf(StageChecks.specStudentCreatedTypes(approvedSpec)));
        return contract.valid() && contract.contract().relatesAnyOf(designTypes);
    }

    /**
     * Whether the reference solution declares exactly the approved Java Public API, each type in the exercise package, and would pass the structural oracle written from that
     * contract. The server derives its structural checks from that oracle and looks the types up in the exercise package, so a structural check that fails on such a solution
     * exposes a server seeding defect rather than an authoring error.
     *
     * @param exercisePackage the package the structural checks expect every Design type in
     */
    static boolean solutionMatchesApprovedApi(String approvedSpec, Map<String, String> producedSolutionFiles, @Nullable String exercisePackage) {
        if (approvedSpec == null || !approvedSpec.contains("## Public API")) {
            return false;
        }
        Set<String> designTypes = StageChecks.designTableRows(approvedSpec).stream().map(StageChecks.DesignRow::type).collect(Collectors.toSet());
        ApprovedStructuralContract.ParseResult structuralContract = ApprovedStructuralContract.parse(approvedSpec, designTypes,
                Set.copyOf(StageChecks.specStudentCreatedTypes(approvedSpec)));
        String expectedPackage = Objects.requireNonNullElse(exercisePackage, "");
        // The seeded checks compare what the oracle lists, annotations and modifiers included, so the solution is judged against that oracle rather than signatures alone.
        return structuralContract.valid() && structuralContract.contract().solutionSurfaceReasons(producedSolutionFiles).isEmpty()
                && structuralContract.contract().solutionOracleMismatches(producedSolutionFiles, expectedPackage).isEmpty()
                && designTypes.stream().allMatch(type -> declaredInPackage(producedSolutionFiles, type, expectedPackage));
    }

    /**
     * Whether a source of the package declares the type at its top level, where the structural checks load it by package and simple name; a nested type has another binary
     * name. A generic Design cell such as {@code Stack<T>} names the type {@code Stack}.
     */
    private static boolean declaredInPackage(Map<String, String> files, String designType, String expectedPackage) {
        String type = designType.contains("<") ? designType.substring(0, designType.indexOf('<')).strip() : designType.strip();
        return !JAVA_IDENTIFIER.matcher(type).matches() || files.values().stream().filter(Objects::nonNull).map(JavaSourceInspector::maskCommentsAndLiterals)
                .anyMatch(masked -> expectedPackage.equals(javaPackage(masked)) && declaresTopLevelType(masked, type));
    }

    private static boolean declaresTopLevelType(String masked, String type) {
        Matcher declaration = TYPE_DECLARATION.matcher(masked);
        while (declaration.find()) {
            if (declaration.group(1).equals(type) && braceDepth(masked, declaration.start()) == 0) {
                return true;
            }
        }
        return false;
    }

    private static int braceDepth(String masked, int position) {
        int depth = 0;
        for (int index = 0; index < position; index++) {
            char current = masked.charAt(index);
            if (current == '{') {
                depth++;
            }
            else if (current == '}') {
                depth--;
            }
        }
        return depth;
    }

    /**
     * Enforces the approved specification's student/template ownership decisions against the exact repository maps final verification hands to persistence. A differential build
     * cannot detect this violation: tests pass against a fully stubbed template even when the approved exercise required students to create those types themselves.
     */
    static List<String> approvedSpecificationReasons(String approvedSpec, Map<String, String> producedTemplateFiles, Map<String, String> producedSolutionFiles) {
        if (approvedSpec == null || approvedSpec.isBlank()) {
            return List.of();
        }
        List<StageChecks.DesignRow> designRows = StageChecks.designTableRows(approvedSpec);
        List<String> studentCreatedTypes = StageChecks.specStudentCreatedTypes(approvedSpec);
        List<String> reasons = new ArrayList<>();
        Map<String, String> nestedTypes = new LinkedHashMap<>();
        if (approvedSpec.contains("## Public API")) {
            Set<String> designTypes = designRows.stream().map(StageChecks.DesignRow::type).collect(Collectors.toSet());
            ApprovedStructuralContract.ParseResult structuralContract = ApprovedStructuralContract.parse(approvedSpec, designTypes, Set.copyOf(studentCreatedTypes));
            if (structuralContract.valid()) {
                nestedTypes.putAll(structuralContract.contract().nestedTypeFiles());
                reasons.addAll(structuralContract.contract().solutionSurfaceReasons(producedSolutionFiles));
                Set<String> templateTypes = designRows.stream().filter(row -> GIVEN.equals(row.status()) || STUBBED.equals(row.status())).map(StageChecks.DesignRow::type)
                        .collect(Collectors.toSet());
                reasons.addAll(structuralContract.contract().templateSurfaceReasons(producedTemplateFiles, templateTypes));
            }
            else if (!designTypes.isEmpty()) {
                reasons.add("the approved Java Public API structural contract is invalid: " + structuralContract.errors()
                        + ". This frozen contract cannot be replaced by candidate code; repair or restart from a valid specification.");
            }
        }
        List<String> missingFromSolution = studentCreatedTypes.stream().filter(type -> !repositoryDeclaresType(producedSolutionFiles, type)).toList();
        if (!missingFromSolution.isEmpty()) {
            reasons.add("the approved specification requires students to create these types, but the reference solution does not declare them: " + missingFromSolution
                    + ". Implement every approved student-created type in the solution; changing SPEC.md after approval cannot remove the requirement.");
        }
        List<String> leakedIntoTemplate = studentCreatedTypes.stream().filter(type -> repositoryContainsTypeArtifact(producedTemplateFiles, type)).toList();
        if (!leakedIntoTemplate.isEmpty()) {
            reasons.add("the approved specification requires students to create these types, but the template already declares them: " + leakedIntoTemplate
                    + ". Delete their template declarations and leave any necessary guidance in the problem statement or collaborating given types; changing SPEC.md after "
                    + "approval cannot turn the required design work into prebuilt stubs.");
        }
        List<String> missingStubbedTypes = StageChecks.specStubbedTypes(approvedSpec).stream().filter(type -> !repositoryDeclaresType(producedTemplateFiles, type)).toList();
        if (!missingStubbedTypes.isEmpty()) {
            reasons.add("the approved specification marks these types 'stubbed', but the template does not declare them: " + missingStubbedTypes
                    + ". A stubbed type ships in the template as the real signatures with TODO bodies, so the student has something to complete and the graded tests can name "
                    + "it; restore them instead of deleting the tests that need them.");
        }
        List<String> givenDependencies = givenTypeStudentCreatedDependencies(designRows, studentCreatedTypes, producedTemplateFiles, producedSolutionFiles);
        if (!givenDependencies.isEmpty()) {
            reasons.add("the approved specification marks these types 'given', but their code references types students create: " + givenDependencies
                    + ". A given type ships byte-identical in the template, where a student-created type does not exist, so the template cannot compile, and adding that "
                    + "type or a placeholder for it to the template is rejected. Keep given code limited to given and stubbed types, for example by working through a given "
                    + "or stubbed abstraction the approved API already exposes; do not hide the reference behind reflection or Object. If a given type cannot do its approved "
                    + "job without a student-created type, the ownership is contradictory: that type must be 'stubbed' (its dependent bodies become TODOs) or "
                    + "'student-creates' in the specification.");
        }
        List<String> givenTypes = designRows.stream().filter(row -> GIVEN.equals(row.status())).map(StageChecks.DesignRow::type).toList();
        for (String type : givenTypes) {
            String outer = nestedTypes.get(type);
            if (outer != null) {
                String supplied = nestedDeclaration(producedSolutionFiles, outer, type);
                if (supplied == null || !supplied.equals(nestedDeclaration(producedTemplateFiles, outer, type))) {
                    reasons.add("Copy the complete given declaration of " + type + " in " + outer + ".java byte-for-byte from solution to template, including its documentation. "
                            + "Keep the surrounding student work unfinished.");
                }
            }
        }
        List<String> divergentGivenTypes = givenTypes.stream().filter(type -> !nestedTypes.containsKey(type))
                .filter(type -> !canonicalGivenFileMatches(type, producedTemplateFiles, producedSolutionFiles)).toList();
        if (!divergentGivenTypes.isEmpty()) {
            List<String> firstDifferences = divergentGivenTypes.stream().map(type -> canonicalGivenFileDifference(type, producedTemplateFiles, producedSolutionFiles)).toList();
            reasons.add("the approved specification marks these as given types, but their canonical Java source is not byte-for-byte identical in the solution and template: "
                    + divergentGivenTypes + ". First differences: " + firstDifferences
                    + ". A given type is supplied rather than student work. The solution is the canonical complete implementation: repair its public documentation first when "
                    + "needed, then copy the whole canonical file to the template. Never delete solution documentation or weaken either copy merely to make the bytes match.");
        }
        return List.copyOf(reasons);
    }

    /**
     * Finds given types whose source names a student-created type outside comments and literals. Both repositories are read: the solution copy shows the dependency before
     * the template copy exists, and the template copy is the one that fails to compile. Signature-level dependencies are already rejected at the specification gate; this
     * catches the bodies, imports, and private members the specification does not list.
     *
     * @return {@code Given->StudentCreated} pairs in Design-table order
     */
    static List<String> givenTypeStudentCreatedDependencies(List<StageChecks.DesignRow> designRows, List<String> studentCreatedTypes, Map<String, String> templateFiles,
            Map<String, String> solutionFiles) {
        if (studentCreatedTypes.isEmpty()) {
            return List.of();
        }
        // A student-created type is resolved against its declaration in the reference solution; without one, no simple name can be shown to mean it.
        Map<String, String> createdTypePackages = new LinkedHashMap<>();
        studentCreatedTypes.forEach(created -> solutionFiles.values().stream().filter(Objects::nonNull).filter(source -> JavaSourceInspector.sourceDeclaresType(source, created))
                .findFirst().ifPresent(source -> createdTypePackages.put(created, javaPackage(JavaSourceInspector.maskCommentsAndLiterals(source)))));
        List<String> dependencies = new ArrayList<>();
        designRows.stream().filter(row -> GIVEN.equals(row.status())).map(StageChecks.DesignRow::type).filter(type -> JAVA_IDENTIFIER.matcher(type).matches()).forEach(given -> {
            String suffix = "/" + given + JAVA_SUFFIX;
            List<String> sources = java.util.stream.Stream
                    .concat(canonicalJavaFiles(templateFiles, given, suffix).stream(), canonicalJavaFiles(solutionFiles, given, suffix).stream())
                    .map(entry -> JavaSourceInspector.maskCommentsAndLiterals(entry.getValue())).toList();
            createdTypePackages.forEach((created, createdPackage) -> {
                if (!created.equals(given) && sources.stream().anyMatch(source -> referencesType(source, created, createdPackage))) {
                    dependencies.add(given + "->" + created);
                }
            });
        });
        return List.copyOf(dependencies);
    }

    /**
     * A successful reference build and an identical given caller distinguish an impossible starter contract from an ordinary authoring error. Unrecognized compiler
     * diagnostics stay on the mechanical repair path; this evidence can request specification review but never authorizes saving or adding a forbidden starter member.
     */
    static List<String> givenCallsToAbsentMembers(String specification, Map<String, String> templateFiles, Map<String, String> solutionFiles, AgentVerifyReport report) {
        if (!report.solutionPassed() || report.templateCompiled()) {
            return List.of();
        }
        List<StageChecks.DesignRow> rows = StageChecks.designTableRows(specification);
        Set<String> types = rows.stream().map(StageChecks.DesignRow::type).collect(Collectors.toSet());
        ApprovedStructuralContract.ParseResult parsed = ApprovedStructuralContract.parse(specification, types, Set.copyOf(StageChecks.specStudentCreatedTypes(specification)));
        if (!parsed.valid()) {
            return List.of();
        }
        Set<String> given = rows.stream().filter(row -> GIVEN.equals(row.status())).map(StageChecks.DesignRow::type).collect(Collectors.toSet());
        Set<String> conflicts = new LinkedHashSet<>();
        Matcher missing = MISSING_METHOD.matcher(report.templateBuildDiagnostic());
        while (missing.find()) {
            String caller = missing.group(2);
            String qualifiedOwner = missing.group(5);
            String owner = qualifiedOwner.substring(qualifiedOwner.lastIndexOf('.') + 1);
            if (parsed.contract().studentCreatesMethod(owner, missing.group(3), missing.group(4))
                    && confirmedGivenCaller(missing.group(1), caller, qualifiedOwner, given, templateFiles, solutionFiles)) {
                conflicts.add(caller + "->" + owner + "." + missing.group(3) + "(" + missing.group(4) + ")");
            }
        }
        Matcher constructor = MISSING_CONSTRUCTOR.matcher(report.templateBuildDiagnostic());
        while (constructor.find()) {
            String qualifiedOwner = constructor.group(4);
            String owner = qualifiedOwner.substring(qualifiedOwner.lastIndexOf('.') + 1);
            String parameters = constructor.group(5).strip();
            if ("no arguments".equals(parameters)) {
                parameters = "";
            }
            if (owner.equals(constructor.group(3)) && parsed.contract().studentCreatesConstructor(owner, parameters)
                    && confirmedGivenCaller(constructor.group(1), constructor.group(2), qualifiedOwner, given, templateFiles, solutionFiles)) {
                conflicts.add(constructor.group(2) + "->" + owner + "(" + parameters + ")");
            }
        }
        return List.copyOf(conflicts);
    }

    private static boolean confirmedGivenCaller(String diagnosticPath, String caller, String qualifiedOwner, Set<String> given, Map<String, String> templateFiles,
            Map<String, String> solutionFiles) {
        if (!given.contains(caller) || !canonicalGivenFileMatches(caller, templateFiles, solutionFiles)) {
            return false;
        }
        String callerPath = canonicalJavaFiles(templateFiles, caller, "/" + caller + JAVA_SUFFIX).getFirst().getKey();
        if (!diagnosticPath.endsWith("/assignment/" + callerPath)) {
            return false;
        }
        String owner = qualifiedOwner.substring(qualifiedOwner.lastIndexOf('.') + 1);
        List<Map.Entry<String, String>> owners = canonicalJavaFiles(solutionFiles, owner, "/" + owner + JAVA_SUFFIX);
        if (owners.size() != 1) {
            return false;
        }
        String ownerPackage = javaPackage(JavaSourceInspector.maskCommentsAndLiterals(owners.getFirst().getValue()));
        return qualifiedOwner.equals(ownerPackage.isEmpty() ? owner : ownerPackage + "." + owner);
    }

    private static final Pattern PACKAGE_DECLARATION = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)\\s*;");

    private static final Pattern IMPORT_DECLARATION = Pattern.compile("(?m)^\\s*import\\s+(static\\s+)?([\\w.]+?)(\\s*\\.\\s*\\*)?\\s*;");

    private static String javaPackage(String maskedSource) {
        Matcher declaration = PACKAGE_DECLARATION.matcher(maskedSource);
        return declaration.find() ? declaration.group(1) : "";
    }

    /**
     * Whether a source refers to the given top-level type: by its fully qualified name, or by a simple-name use that resolves to it. A simple name must be visible (same package,
     * or imported by name or on demand), not shadowed by a single-type import of another type with that name, and used unqualified, so {@code Map.Entry} never means a
     * student's {@code Entry}.
     */
    private static boolean referencesType(String maskedSource, String simpleName, String typePackage) {
        if (!typePackage.isEmpty()) {
            List<String> qualifiedNameParts = java.util.Arrays.stream((typePackage + "." + simpleName).split("\\.")).map(Pattern::quote).toList();
            Pattern qualifiedName = Pattern.compile("(?<![\\w$.])" + String.join("\\s*\\.\\s*", qualifiedNameParts) + "(?![\\w$])");
            if (hasTypeUse(maskedSource, qualifiedName)) {
                return true;
            }
        }
        boolean visible = typePackage.equals(javaPackage(maskedSource));
        Matcher imports = IMPORT_DECLARATION.matcher(maskedSource);
        while (imports.find()) {
            if (imports.group(1) != null) {
                continue;
            }
            String imported = imports.group(2);
            if (imports.group(3) != null) {
                visible |= imported.equals(typePackage);
            }
            else if (imported.equals(simpleName) || imported.endsWith("." + simpleName)) {
                if (!imported.equals(typePackage.isEmpty() ? simpleName : typePackage + "." + simpleName)) {
                    return false;
                }
                visible = true;
            }
        }
        return visible && hasTypeUse(withoutTypeParameterScopes(maskedSource, simpleName), Pattern.compile("(?<![\\w$.])" + Pattern.quote(simpleName) + "(?![\\w$])"));
    }

    /** Only syntactic type uses justify ownership redesign; ambiguous expression names remain ordinary build diagnostics. */
    private static boolean hasTypeUse(String source, Pattern namePattern) {
        Matcher name = namePattern.matcher(source);
        while (name.find()) {
            String before = source.substring(0, name.start()).stripTrailing();
            String after = source.substring(name.end());
            if (TYPE_USE_PREFIX.matcher(before).find() || hasTypeUseSuffix(after) || TYPE_ARGUMENT_PREFIX.matcher(before).find()
                    || before.endsWith("(") && CAST_SUFFIX.matcher(after).find()) {
                return true;
            }
        }
        return false;
    }

    private static final Pattern TYPE_USE_PREFIX = Pattern.compile("(?:\\b(?:new|instanceof|extends|implements|throws|import)|@)\\s*$");

    private static final Pattern ARRAY_DIMENSION = Pattern.compile("^\\[\\s*+\\]\\s*+");

    private static final Pattern VARIABLE_AFTER_TYPE = Pattern.compile("^[A-Za-z_$][\\w$]*+\\s*+(?:[=;,(){}\\[]|$)");

    private static final Pattern TYPE_LITERAL_SUFFIX = Pattern.compile("^(?:\\.\\s*+class\\b|::\\s*+new\\b)");

    private static boolean hasTypeUseSuffix(String after) {
        String suffix = after.stripLeading();
        boolean separated = suffix.length() < after.length();
        Matcher dimension = ARRAY_DIMENSION.matcher(suffix);
        int offset = 0;
        while (dimension.region(offset, suffix.length()).lookingAt()) {
            separated = true;
            offset = dimension.end();
        }
        String remainder = suffix.substring(offset);
        return separated && VARIABLE_AFTER_TYPE.matcher(remainder).find() || TYPE_LITERAL_SUFFIX.matcher(remainder).find();
    }

    private static final Pattern TYPE_ARGUMENT_PREFIX = Pattern.compile("[A-Za-z_$][\\w$.]*\\s*<(?:[^;{}()=<>]*,)?\\s*$");

    private static final Pattern CAST_SUFFIX = Pattern.compile("^\\s*\\)\\s*[A-Za-z_$(]");

    /**
     * A type-parameter list: after a member modifier, a separator or an annotation for a generic method or constructor, or after the name of a generic type. A type-argument
     * list such as {@code List<Player>} follows a type name without {@code class}, so it does not match.
     */
    private static final Pattern TYPE_PARAMETER_LIST = Pattern.compile("(?:\\b(?:public|protected|private|static|final|abstract|synchronized|native|default|strictfp)|[;{}]|"
            + "\\b(?:class|interface|record)\\s+[A-Za-z_$][\\w$]*)\\s*<((?:[^<>]++|<[^<>]*+>)*+)>");

    /** The source with every scope in which {@code simpleName} names a type parameter blanked, so a generic {@code <Player> Player identity(Player p)} is not a reference. */
    private static String withoutTypeParameterScopes(String maskedSource, String simpleName) {
        StringBuilder visible = new StringBuilder(maskedSource);
        Matcher list = TYPE_PARAMETER_LIST.matcher(maskedSource);
        while (list.find()) {
            if (!declaresTypeParameter(list.group(1), simpleName)) {
                continue;
            }
            int open = maskedSource.indexOf('{', list.end());
            int terminator = maskedSource.indexOf(';', list.end());
            int end = terminator;
            if (open >= 0 && (terminator < 0 || open < terminator)) {
                end = matchingBrace(maskedSource, open);
            }
            int scopeEnd = end < 0 ? maskedSource.length() : end + 1;
            for (int index = list.start(); index < scopeEnd; index++) {
                visible.setCharAt(index, ' ');
            }
        }
        return visible.toString();
    }

    private static final Pattern TYPE_PARAMETER_ANNOTATION = Pattern.compile("@[\\w$.]+");

    /** Whether a type-parameter list such as {@code K, Player extends Comparable<Player>} declares {@code name}; commas inside a bound do not separate parameters. */
    private static boolean declaresTypeParameter(String parameters, String name) {
        int depth = 0;
        int start = 0;
        for (int index = 0; index <= parameters.length(); index++) {
            char current = index < parameters.length() ? parameters.charAt(index) : ',';
            depth += current == '<' ? 1 : current == '>' ? -1 : 0;
            if (current == ',' && depth == 0) {
                Matcher declared = JAVA_IDENTIFIER.matcher(TYPE_PARAMETER_ANNOTATION.matcher(parameters.substring(start, index)).replaceAll(" "));
                if (declared.find() && declared.group().equals(name)) {
                    return true;
                }
                start = index + 1;
            }
        }
        return false;
    }

    private static final Pattern LEADING_MEMBER_TODOS = Pattern.compile("\\A(?:\\s*+//\\h*+TODO\\b[^\\r\\n]*+\\R)++");

    /** The structural comparison checks the enclosing type. Compare only the supplied member, including its modifiers, documentation and private implementation. */
    private static @Nullable String nestedDeclaration(Map<String, String> files, String outer, String type) {
        var matches = canonicalJavaFiles(files, outer, "/" + outer + JAVA_SUFFIX);
        if (matches.size() != 1) {
            return null;
        }
        String source = matches.getFirst().getValue();
        String masked = JavaSourceInspector.maskCommentsAndLiterals(source);
        Matcher declaration = TYPE_DECLARATION.matcher(masked);
        String result = null;
        while (declaration.find()) {
            if (!type.equals(declaration.group(1))) {
                continue;
            }
            int open = memberBoundary(masked, declaration.end(), 1);
            int close = open < 0 || masked.charAt(open) != '{' ? -1 : matchingBrace(masked, open);
            if (result != null || close < 0) {
                return null;
            }
            int start = memberBoundary(masked, declaration.start() - 1, -1) + 1;
            // An omitted student-created member can leave its insertion TODO just before this supplied type.
            result = LEADING_MEMBER_TODOS.matcher(source.substring(start, close + 1)).replaceFirst("").stripLeading();
        }
        return result;
    }

    /** Find the previous member's end or the type body opening brace. Skip braces in annotation arguments, including on record components. */
    private static int memberBoundary(String masked, int from, int step) {
        int parentheses = 0;
        for (int index = from; index >= 0 && index < masked.length(); index += step) {
            char current = masked.charAt(index);
            if (current == '(') {
                parentheses += step;
            }
            else if (current == ')') {
                parentheses -= step;
            }
            else if (parentheses == 0 && (current == ';' || current == '{' || current == '}')) {
                return index;
            }
        }
        return -1;
    }

    private static boolean canonicalGivenFileMatches(String type, Map<String, String> templateFiles, Map<String, String> solutionFiles) {
        if (!JAVA_IDENTIFIER.matcher(type).matches()) {
            return true;
        }
        String suffix = "/" + type + JAVA_SUFFIX;
        List<Map.Entry<String, String>> templateMatches = canonicalJavaFiles(templateFiles, type, suffix);
        List<Map.Entry<String, String>> solutionMatches = canonicalJavaFiles(solutionFiles, type, suffix);
        return templateMatches.size() == 1 && solutionMatches.size() == 1 && templateMatches.getFirst().getKey().equals(solutionMatches.getFirst().getKey())
                && templateMatches.getFirst().getValue().equals(solutionMatches.getFirst().getValue());
    }

    private static String canonicalGivenFileDifference(String type, Map<String, String> templateFiles, Map<String, String> solutionFiles) {
        String suffix = "/" + type + JAVA_SUFFIX;
        List<Map.Entry<String, String>> templateMatches = canonicalJavaFiles(templateFiles, type, suffix);
        List<Map.Entry<String, String>> solutionMatches = canonicalJavaFiles(solutionFiles, type, suffix);
        if (templateMatches.size() != 1 || solutionMatches.size() != 1) {
            return type + " (expected one canonical file in each repository; found solution=" + solutionMatches.size() + ", template=" + templateMatches.size() + ")";
        }
        Map.Entry<String, String> solution = solutionMatches.getFirst();
        Map.Entry<String, String> template = templateMatches.getFirst();
        if (!solution.getKey().equals(template.getKey())) {
            return type + " (path: solution " + solution.getKey() + ", template " + template.getKey() + ")";
        }
        List<String> solutionLines = solution.getValue().lines().toList();
        List<String> templateLines = template.getValue().lines().toList();
        int shared = Math.min(solutionLines.size(), templateLines.size());
        for (int index = 0; index < shared; index++) {
            if (!solutionLines.get(index).equals(templateLines.get(index))) {
                return type + " (line " + (index + 1) + ": solution `" + boundedLine(solutionLines.get(index)) + "`, template `" + boundedLine(templateLines.get(index)) + "`)";
            }
        }
        return type + " (line " + (shared + 1) + ": solution has " + solutionLines.size() + " lines, template has " + templateLines.size() + ")";
    }

    private static String boundedLine(String line) {
        String stripped = line.strip();
        return stripped.length() <= 120 ? stripped : stripped.substring(0, 117) + "...";
    }

    private static List<Map.Entry<String, String>> canonicalJavaFiles(Map<String, String> files, String type, String suffix) {
        if (files == null) {
            return List.of();
        }
        return files.entrySet().stream().filter(entry -> {
            String path = entry.getKey().replace('\\', '/');
            return (path.equals(type + JAVA_SUFFIX) || path.endsWith(suffix)) && JavaSourceInspector.sourceDeclaresType(entry.getValue(), type);
        }).toList();
    }

    /**
     * Verifies the template's to-do anchors against the approved specification. The Testing Strategy, not the comment text, links each seam to its owner type, so a to-do
     * comment carries only the task wording: a seam ID would be a label students see but the statement never defines. Every stubbed seam owner carries a to-do comment in its
     * declaring source. A to-do comment in a given type marks work in code that ships complete, and one in the graded tests is an unfinished grader, so both are rejected; other
     * student-facing files, such as student test skeletons or helpers outside the Design table, may carry to-do comments.
     */
    static List<String> templateTodoSeamReasons(String specification, Map<String, String> templateFiles, Map<String, String> testsFiles) {
        List<StageChecks.TestingStrategyRow> rows = StageChecks.testingStrategyRows(specification == null ? "" : specification);
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<String, String> statusByType = StageChecks.designTableRows(specification).stream().filter(row -> row.status() != null)
                .collect(Collectors.toMap(StageChecks.DesignRow::type, StageChecks.DesignRow::status, (first, ignored) -> first, LinkedHashMap::new));
        Map<String, String> javaFiles = templateFiles == null ? Map.of()
                : templateFiles.entrySet().stream().filter(entry -> JavaSourceInspector.isJavaSource(entry.getKey()) && entry.getValue() != null)
                        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (first, ignored) -> first, LinkedHashMap::new));
        List<String> reasons = new ArrayList<>();
        List<String> labelledFiles = javaFiles.entrySet().stream().filter(entry -> TODO_SEAM_LABEL.matcher(commentsOnly(entry.getValue())).find()).map(Map.Entry::getKey).sorted()
                .toList();
        if (!labelledFiles.isEmpty()) {
            reasons.add("the template labels TODOs with internal seam IDs in " + labelledFiles + ". Students never see these IDs defined, so write each as '// TODO: <task "
                    + "wording>' without the ID; the approved Testing Strategy already links every seam to its owner.");
        }
        Set<String> stubbedTypes = typesWithStatus(statusByType, STUBBED);
        Set<String> givenTypes = typesWithStatus(statusByType, GIVEN);
        Set<String> designTypes = new LinkedHashSet<>(stubbedTypes);
        designTypes.addAll(givenTypes);
        // Each to-do comment belongs to the innermost given or stubbed declaration around it; one outside every such declaration belongs to the whole file.
        Map<String, Set<String>> tasksByOwner = new LinkedHashMap<>();
        Map<String, List<Set<String>>> todoOwnersByFile = new LinkedHashMap<>();
        javaFiles.forEach((path, source) -> {
            List<Set<String>> owners = todoOwners(source, designTypes);
            if (!owners.isEmpty()) {
                todoOwnersByFile.put(path, owners);
                collectTasks(source, owners, tasksByOwner);
            }
        });
        // A task can span multiple members. Check distinct instructions per owner without guessing which wording corresponds to which seam.
        Map<String, List<StageChecks.TestingStrategyRow>> tasks = rows.stream().filter(row -> STUBBED.equals(statusByType.get(row.ownerType())))
                .collect(Collectors.groupingBy(StageChecks.TestingStrategyRow::ownerType, LinkedHashMap::new, Collectors.toCollection(ArrayList::new)));
        tasks.forEach((owner, responsibilities) -> {
            int present = tasksByOwner.getOrDefault(owner, Set.of()).size();
            if (present < responsibilities.size()) {
                String required = responsibilities.stream().map(row -> row.seamId() + " (" + row.observableResponsibility() + ")").collect(Collectors.joining(", "));
                reasons.add("the stubbed owner " + owner + " has " + present + " distinct TODO instructions inside its declaration in the declaring source. Provide one "
                        + "short '// TODO: ...' at the unfinished work for each task: " + required + ". Keep grading details out of the TODO.");
            }
        });
        List<String> givenFiles = todoOwnersByFile.entrySet().stream().filter(entry -> entry.getValue().stream().anyMatch(owners -> {
            Set<String> fileTypes = owners.isEmpty()
                    ? designTypes.stream().filter(type -> JavaSourceInspector.sourceDeclaresType(javaFiles.get(entry.getKey()), type)).collect(Collectors.toSet())
                    : owners;
            return fileTypes.stream().anyMatch(givenTypes::contains) && fileTypes.stream().noneMatch(stubbedTypes::contains);
        })).map(Map.Entry::getKey).sorted().toList();
        if (!givenFiles.isEmpty()) {
            reasons.add("the template has TODOs in given types: " + givenFiles + ". Given types ship complete, so a TODO there points students at work that does not exist; "
                    + "remove it, or move it to the stubbed owner the work belongs to. A student-created type's work is anchored by its statement task and tests instead.");
        }
        List<String> testTodoFiles = testsFiles == null ? List.of()
                : testsFiles.entrySet().stream().filter(entry -> JavaSourceInspector.isJavaSource(entry.getKey()) && entry.getValue() != null)
                        .filter(entry -> TODO_COMMENT.matcher(commentsOnly(entry.getValue())).find()).map(Map.Entry::getKey).sorted().toList();
        if (!testTodoFiles.isEmpty()) {
            reasons.add(
                    "the graded tests contain TODOs: " + testTodoFiles + ". The tests are finished grading code, not student work; complete or remove what each TODO " + "marks.");
        }
        return List.copyOf(reasons);
    }

    /**
     * The owners of each to-do comment in a source: the innermost given or stubbed type whose declaration body contains it, as a singleton, or an empty set when the comment
     * lies outside every such declaration. To-do text inside a string literal is not a comment and is not counted.
     */
    private static List<Set<String>> todoOwners(String source, Set<String> designTypes) {
        List<Integer> todoPositions = TODO_COMMENT.matcher(commentsOnly(source)).results().map(java.util.regex.MatchResult::start).toList();
        if (todoPositions.isEmpty()) {
            return List.of();
        }
        String masked = JavaSourceInspector.maskCommentsAndLiterals(source);
        List<DeclarationBody> bodies = new ArrayList<>();
        Matcher declaration = TYPE_DECLARATION.matcher(masked);
        while (declaration.find()) {
            int open = memberBoundary(masked, declaration.end(), 1);
            if (designTypes.contains(declaration.group(1)) && open >= 0 && masked.charAt(open) == '{') {
                int close = matchingBrace(masked, open);
                bodies.add(new DeclarationBody(declaration.group(1), open, close < 0 ? masked.length() : close));
            }
        }
        return todoPositions.stream().map(position -> bodies.stream().filter(body -> body.open() < position && position < body.close())
                .max(java.util.Comparator.comparingInt(DeclarationBody::open)).map(body -> Set.of(body.type())).orElse(Set.of())).toList();
    }

    private static void collectTasks(String source, List<Set<String>> owners, Map<String, Set<String>> tasksByOwner) {
        String comments = commentsOnly(source);
        Matcher markers = TODO_COMMENT.matcher(comments);
        int index = 0;
        while (markers.find()) {
            int lineEnd = comments.indexOf('\n', markers.end());
            int end = lineEnd < 0 ? comments.length() : lineEnd;
            int blockEnd = comments.indexOf("*/", markers.end());
            if (blockEnd >= 0) {
                end = Math.min(end, blockEnd);
            }
            String task = normalizedTask(comments.substring(markers.end(), end));
            Set<String> owner = owners.get(index++);
            if (task.codePoints().anyMatch(Character::isLetterOrDigit)) {
                owner.forEach(type -> tasksByOwner.computeIfAbsent(type, ignored -> new LinkedHashSet<>()).add(task));
            }
        }
    }

    private static final Pattern TASK_PUNCTUATION = Pattern.compile("[^\\p{L}\\p{N}\\p{Sm}*/%&|^-]+");

    private static String normalizedTask(String text) {
        return TASK_PUNCTUATION.matcher(text.toLowerCase(Locale.ROOT)).replaceAll(" ").strip();
    }

    private record DeclarationBody(String type, int open, int close) {
    }

    /** The source with everything but its comments blanked, keeping positions and line breaks, so to-do text inside a string literal is not taken for a comment. */
    private static String commentsOnly(String source) {
        String code = JavaSourceInspector.stripJavaComments(source);
        if (code.length() != source.length()) {
            return source;
        }
        StringBuilder comments = new StringBuilder(source.length());
        for (int index = 0; index < source.length(); index++) {
            char current = source.charAt(index);
            comments.append(current == '\n' || current == '\r' || current != code.charAt(index) ? current : ' ');
        }
        return comments.toString();
    }

    private static int matchingBrace(String masked, int open) {
        int depth = 0;
        for (int index = open; index < masked.length(); index++) {
            char current = masked.charAt(index);
            if (current == '{') {
                depth++;
            }
            else if (current == '}' && --depth == 0) {
                return index;
            }
        }
        return -1;
    }

    private static Set<String> typesWithStatus(Map<String, String> statusByType, String status) {
        return statusByType.entrySet().stream().filter(entry -> status.equals(entry.getValue())).map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    private static boolean repositoryDeclaresType(Map<String, String> files, String type) {
        if (files == null || files.isEmpty()) {
            return false;
        }
        for (Map.Entry<String, String> file : files.entrySet()) {
            String lowerPath = file.getKey().toLowerCase(Locale.ROOT);
            if (lowerPath.startsWith("target/") || lowerPath.startsWith("build/") || NON_SOURCE_TYPE_FILE_SUFFIXES.stream().anyMatch(lowerPath::endsWith)) {
                continue;
            }
            if (JavaSourceInspector.sourceDeclaresType(file.getValue(), type)) {
                return true;
            }
        }
        return false;
    }

    /** A student-owned type must leave behind neither a declaration nor a source file named after it. */
    private static boolean repositoryContainsTypeArtifact(Map<String, String> files, String type) {
        if (files == null || files.isEmpty()) {
            return false;
        }
        return files.entrySet().stream().anyMatch(file -> {
            String normalizedPath = file.getKey().replace('\\', '/');
            String lowerPath = normalizedPath.toLowerCase(Locale.ROOT);
            if (lowerPath.startsWith("target/") || lowerPath.startsWith("build/") || NON_SOURCE_TYPE_FILE_SUFFIXES.stream().anyMatch(lowerPath::endsWith)) {
                return false;
            }
            return pathOrContentRepresentsType(normalizedPath, file.getValue(), type);
        });
    }

    /** Shared by the prospective-write guard and final repository verification, so a write rejected in-loop is also rejected at acceptance. */
    static boolean pathOrContentRepresentsType(String path, String content, String type) {
        String normalizedPath = path.replace('\\', '/');
        String fileName = normalizedPath.substring(normalizedPath.lastIndexOf('/') + 1);
        return fileName.startsWith(type + ".") || JavaSourceInspector.sourceDeclaresType(content, type);
    }
}
