package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.hyperion.runtime.security.HyperionSecretMaterialPolicy;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.ExerciseIntegrityGate;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.StructuralOracleSeeder;

/**
 * Model steering for the sandbox tools' path arguments. <strong>Not a security boundary.</strong>
 * <p>
 * Every check here operates on the string the model passed to a structured tool, so it is trivially bypassable: the same session exposes an unrestricted {@code bash} tool, and
 * {@link #workspaceRelativePath} normalises text rather than resolving the filesystem, so a symlink created inside the workspace reaches outside it. Its purpose is to turn the
 * common accident — the model deciding to "fix" the build by editing the seeded harness — into an immediate, explanatory tool observation instead of a verification failure ten
 * turns later. The actual containment lives in the sandbox container, in the link-rejecting {@code copyOut} read-back ({@code WorkspaceArchive}, {@code CollectedReports}) that
 * decides which bytes may reach a Git commit, and in {@code ExerciseIntegrityGate} plus the differential verifier, which re-derive harness immutability from the produced
 * artefacts.
 */
final class SandboxPathPolicy {

    private static final Pattern SAFE_RELATIVE_PATH = Pattern.compile("[a-zA-Z0-9_./-]+");

    /** A seeded structural test or oracle anywhere in the tests repository, lowercased like the command line it is matched against. */
    private static final Pattern RESERVED_STRUCTURAL_FILE = Pattern
            .compile("tests/(?:[^\\s'\"]*/)?(?:classtest\\.java|methodtest\\.java|attributetest\\.java|constructortest\\.java|generictypetest\\.java|test\\.json)");

    private static final Pattern MANAGED_BUILD_ROOT = Pattern.compile("(?:tests|solution|template)/");

    private static final Pattern MANAGED_BUILD_FILE = Pattern
            .compile("(?:tests|solution|template)/(?:buildsrc/|gradle/|pom\\.xml|build\\.gradle|settings\\.gradle|gradle\\.properties|securitypolicy\\.yaml|"
                    + "package\\.json|package-lock\\.json|pnpm-lock\\.yaml|yarn\\.lock|tsconfig\\.json|cargo\\.toml|cargo\\.lock)");

    private static final Pattern STDERR_DISCARD = Pattern.compile("(?<!\\S)2\\s*+>\\s*+/dev/null(?=\\s|[;&|]|$)");

    private static final Pattern DEFERRED_SHELL = Pattern.compile("(?:^|[\\s;&|])(?:bash|sh|dash|zsh|ksh|eval|source)(?=\\s)");

    private static final String WORKSPACE = "/workspace";

    private static final HyperionSecretMaterialPolicy SECRET_MATERIAL_POLICY = new HyperionSecretMaterialPolicy();

    /**
     * The {@code .gradle} and {@code .m2} cache directories (as a path segment, so {@code settings.gradle} is not one), the {@code javap} disassembler, and any JAR file, on a
     * lowercased command line.
     */
    private static final Pattern INSPECTS_DEPENDENCY_ARTIFACTS = Pattern.compile("(?:^|[\\s/~'\"=])\\.(?:gradle|m2)(?=[/\\s'\"]|$)|\\bjavap\\b|\\.jar\\b");

    private static final String TESTS_ROOT = "tests/";

    private SandboxPathPolicy() {
    }

    static boolean isManagedBuildInfrastructurePath(String path) {
        for (String repository : List.of("solution/", "template/", TESTS_ROOT)) {
            if (path.startsWith(repository)) {
                // Includes tests/SecurityPolicy.yaml: Artemis writes its test-class list itself before every build.
                String repositoryPath = path.substring(repository.length());
                return repositoryPath.startsWith("buildSrc/") || repositoryPath.startsWith("gradle/") || repositoryPath.startsWith(".mvn/") || repositoryPath.startsWith(".m2/")
                        || repositoryPath.startsWith("target/") || repositoryPath.startsWith("build/") || ExerciseIntegrityGate.isHarnessFile(repositoryPath)
                        || (repository.equals(TESTS_ROOT) && isReservedStructuralTestPath(repositoryPath));
            }
        }
        return false;
    }

    static boolean isWritableGenerationPath(String path) {
        return path.equals("SPEC.md") || path.equals("test-plan.json") || path.equals("problem-statement.md") || path.startsWith("solution/") || path.startsWith("template/")
                || path.startsWith(TESTS_ROOT);
    }

    private static boolean isReservedStructuralTestPath(String repositoryPath) {
        return StructuralOracleSeeder.isReservedStructuralFileName(repositoryPath.substring(repositoryPath.lastIndexOf('/') + 1));
    }

    static String immutableHarnessError(String path) {
        if (path.startsWith(TESTS_ROOT) && isReservedStructuralTestPath(path.substring(TESTS_ROOT.length()))) {
            return "ERROR: do not write " + path + ". Artemis seeds the structural tests (ClassTest, MethodTest, AttributeTest, ConstructorTest, GenericTypeTest, test.json) "
                    + "itself, so these file names are reserved. Put behavioral tests in a test class with a different, descriptive name.";
        }
        return "ERROR: do not modify " + path + ". Repository build infrastructure is seeded and managed by Artemis; edit only the problem statement and exercise source files.";
    }

    /**
     * A best-effort textual guess at whether a {@code bash} command line would rewrite seeded build infrastructure, used to answer with the same explanatory observation the
     * structured edit tools give. It pattern-matches a lowercased command string, so quoting, variables, {@code $(...)}, an editor, or a script file all evade it.
     *
     * @param command the command line the model asked to run
     * @return whether it looks like a rewrite of managed build infrastructure
     */
    static boolean mutatesManagedBuildInfrastructure(String command) {
        String lower = command.toLowerCase(Locale.ROOT);
        if (!namesManagedBuildPath(lower)) {
            return false;
        }
        String withoutStderrDiscard = STDERR_DISCARD.matcher(lower).replaceAll("");
        return hasOutputRedirection(withoutStderrDiscard) || lower.contains("sed -i") || lower.contains("perl -pi") || lower.contains(" tee ") || lower.startsWith("tee ")
                || lower.contains(" rm ") || lower.startsWith("rm ") || lower.contains(" mv ") || lower.startsWith("mv ") || lower.contains(" cp ") || lower.startsWith("cp ");
    }

    private static boolean hasOutputRedirection(String command) {
        // Nested shell evaluation can execute quoted operators; keep the conservative steering for those commands.
        if (command.contains("$(") || command.indexOf('`') >= 0 || DEFERRED_SHELL.matcher(command).find()) {
            return command.contains(">");
        }
        char quote = 0;
        for (int index = 0; index < command.length(); index++) {
            char current = command.charAt(index);
            if (current == '\\' && quote != '\'') {
                index++;
            }
            else if (quote == 0 && (current == '\'' || current == '"')) {
                quote = current;
            }
            else if (current == quote) {
                quote = 0;
            }
            else if (current == '>' && quote == 0) {
                return true;
            }
        }
        return quote != 0 && command.contains(">");
    }

    /** Whether a repository root is followed by a seeded build file, or anywhere later by a Cabal file. */
    private static boolean namesManagedBuildPath(String lower) {
        if (MANAGED_BUILD_FILE.matcher(lower).find() || RESERVED_STRUCTURAL_FILE.matcher(lower).find()) {
            return true;
        }
        Matcher root = MANAGED_BUILD_ROOT.matcher(lower);
        return root.find() && lower.lastIndexOf(".cabal") >= root.end();
    }

    /**
     * A best-effort textual guess at whether a {@code bash} command line reads the dependency cache or disassembles a dependency JAR, so that the observation can name the
     * contract instead. The build is offline and the harness immutable, so nothing in the cache is actionable; a model that starts reading Ares bytecode there spends every
     * remaining step on it and never writes a test. Same textual best effort as {@link #mutatesManagedBuildInfrastructure}.
     *
     * @param command the command line the model asked to run
     * @return whether it looks like an inspection of dependency artifacts
     */
    static boolean inspectsDependencyArtifacts(String command) {
        return INSPECTS_DEPENDENCY_ARTIFACTS.matcher(command.toLowerCase(Locale.ROOT)).find();
    }

    static String dependencyArtifactsError() {
        return deniedCommand("The dependency cache and dependency JARs are not inspectable: the build is offline and the test harness is immutable, so nothing in there is "
                + "actionable. The Ares and JUnit API to use (@Public, @Policy, @StrictTimeout, ReflectionTestUtils) is stated in your instructions and shown in "
                + "reference/style/tests.md. Write the tests against that contract instead.");
    }

    /**
     * The observation for a shell command refused before it ran. It starts with {@code ERROR:} like every other rejected tool call, so the agent loop counts it as a rejection
     * and escalates when the same refused command is repeated.
     *
     * @param explanation why the command was refused and what to do instead
     * @return the rejection observation
     */
    static String deniedCommand(String explanation) {
        return "ERROR: the command was not run. " + explanation;
    }

    /** Validates structured mutations in the same order, retaining the operation in root-path errors. */
    static @Nullable String writablePathRejection(String path, @Nullable String safe, String operation, @Nullable GenerationStage stage, @Nullable Set<String> writableRoots) {
        if (safe == null) {
            return invalidPathError(path);
        }
        if (!isWritableGenerationPath(safe)) {
            return "ERROR: " + operation
                    + " only SPEC.md, test-plan.json, problem-statement.md, or files inside solution/, template/, or tests/. Workspace build infrastructure is managed by Artemis.";
        }
        String stageRejection = stageWriteRejection(safe, stage, writableRoots);
        if (stageRejection != null) {
            return stageRejection;
        }
        return isManagedBuildInfrastructurePath(safe) ? immutableHarnessError(safe) : null;
    }

    /** Staged writes are restricted to the current artifact. A repair can further restrict the writable roots. */
    static @Nullable String stageWriteRejection(String path, @Nullable GenerationStage stage, @Nullable Set<String> writableRoots) {
        if (stage == null) {
            if (writableRoots == null || writableRoots.stream().anyMatch(root -> path.equals(root) || path.startsWith(root + "/"))) {
                return null;
            }
            return "ERROR: the current repair cannot write '" + path
                    + "'. Fix only the artifact surface implicated by the reviewed finding; verification will identify any concrete cross-artifact correction that is also needed.";
        }
        boolean allowed = switch (stage) {
            case SPEC -> path.equals("SPEC.md");
            case TESTS -> path.startsWith("solution/") || path.startsWith("template/") || path.startsWith("tests/") || path.equals("test-plan.json");
            case STATEMENT -> path.equals("problem-statement.md");
        };
        if (allowed) {
            return null;
        }
        return "ERROR: the current " + stage + " stage cannot write '" + path
                + "'. Finish only this stage's artifact (or correct an earlier dependency); the dedicated later stage will author this file with its own instructions and gate.";
    }

    /** The wrapper snapshots these and rolls them back by comparison, because write intent cannot be guessed from arbitrary shell command text. */
    static List<String> protectedWriteBoundaryPaths(@Nullable GenerationStage stage, @Nullable Set<String> writableRoots) {
        if (stage != null) {
            return switch (stage) {
                case SPEC -> List.of("solution", "template", "tests", "test-plan.json", "problem-statement.md");
                case TESTS -> List.of("SPEC.md", "problem-statement.md");
                case STATEMENT -> List.of("SPEC.md", "solution", "template", "tests", "test-plan.json");
            };
        }
        if (writableRoots == null) {
            return List.of();
        }
        return List.of("SPEC.md", "solution", "template", "tests", "test-plan.json", "problem-statement.md").stream().filter(path -> !writableRoots.contains(path)).toList();
    }

    static String invalidPathError(String path) {
        String safePath = SECRET_MATERIAL_POLICY.assess(path, new byte[0]).safePath();
        return "ERROR: invalid path '" + safePath + "'. Use a workspace-relative path containing only letters, digits, '_', '.', '/', '-' and no '..'.";
    }

    static @Nullable String workspaceRelativePath(@Nullable String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        String trimmed = path.trim();
        if (trimmed.startsWith(WORKSPACE + "/")) {
            trimmed = trimmed.substring((WORKSPACE + "/").length());
        }
        return trimmed.startsWith("/") || trimmed.contains("..") || !SAFE_RELATIVE_PATH.matcher(trimmed).matches() ? null : trimmed;
    }
}
