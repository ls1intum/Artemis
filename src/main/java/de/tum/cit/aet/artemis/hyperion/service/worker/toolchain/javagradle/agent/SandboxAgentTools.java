package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import de.tum.cit.aet.artemis.aiworker.api.InteractiveSandbox;
import de.tum.cit.aet.artemis.aiworker.api.SandboxUnavailableException;
import de.tum.cit.aet.artemis.aiworker.dto.SandboxExecResultDTO;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AgentLoopRunner;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AuthoringProgress;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.SubmitVetoAware;
import de.tum.cit.aet.artemis.hyperion.runtime.security.HyperionSecretMaterialPolicy;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.GenerationInput;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.AgentVerifyReport;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.DifferentialVerifier;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.ExerciseIntegrityGate;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.SeededStructuralTests;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.StageCheckResult;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.StageChecks;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.GenerationWorkspace;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.WorkspaceArchive;

/**
 * The file, shell, and verification tools the exercise-generation agent calls, bound to one sandbox session. Created per session (it holds the session id), so not a Spring bean.
 * <p>
 * In a staged session, {@code verify} and the gating half of {@code submit} delegate to {@link StageChecks} for the current stage's check, as cheap as that stage allows;
 * in an unstaged session {@code verify} runs the same differential as the post-loop verifier. Either way the result is advisory — the post-loop verifier decides mechanical
 * validity.
 * <p>
 * Nothing here is synchronized: one session's tool calls are serial, and the volatile fields exist only because the orchestrator may hand a stage over from a different thread
 * between two of them.
 */
public class SandboxAgentTools implements SubmitVetoAware, AuthoringProgress {

    private static final HyperionSecretMaterialPolicy SECRET_MATERIAL_POLICY = new HyperionSecretMaterialPolicy();

    private static final String WORKSPACE = "/workspace";

    private static final Duration BASH_TIMEOUT = Duration.ofMinutes(5);

    /**
     * Soft per-command limit enforced inside the wrapper by coreutils {@code timeout}. It must stay below {@link #BASH_TIMEOUT}: the docker-exec timeout cannot kill just the
     * command, so reaching it destroys the whole sandbox session. Under the soft limit a slow command is stopped in the container, its partial output survives in the spill log,
     * and the session continues. The exec timeout remains only as a backstop for images that ship no {@code timeout}.
     */
    private static final int BASH_SOFT_TIMEOUT_SECONDS = 270;

    /** Spill directory inside the sandbox, outside /workspace so it is never picked up by repository extraction. */
    private static final String SPILL_DIR = "/tmp/hyperion";

    /**
     * Bytes of the output tail returned inline. It must stay under the runtime tool-response limit, or the loop truncates again on top and the marker
     * this tool appends becomes a lie about what was elided. The full output stays in the spill file.
     */
    static final int BASH_TAIL_BYTES = 10_000;

    /**
     * Characters {@code read_file} returns inline per call. Same the runtime tool-response limit constraint as {@link #BASH_TAIL_BYTES}, so the
     * continuation footer names a line that really is next.
     */
    static final int READ_INLINE_MAX_CHARS = 10_000;

    /** Per-command spill-file ceiling via {@code ulimit -f} (512-byte blocks): 65536 * 512 = 32 MB, so a runaway command cannot fill the container disk before the timeout. */
    private static final int SPILL_ULIMIT_BLOCKS = 65_536;

    /** First line the bash wrapper prints, carrying the real exit code and size (the container exec's own exit code reflects the wrapper, not the command). */
    private static final Pattern BASH_META = Pattern.compile("^__HYP_META__ rc=(-?\\d+) bytes=(\\d+) lines=(\\d+)$");

    private static final String SELF_REPORTED_VERDICT_MARKER = "MECHANICAL PRECHECK:";

    private final InteractiveSandbox sandbox;

    private final String sessionId;

    /** Runs the unstaged {@code verify}, the same differential as the post-loop mechanical gate. */
    @Nullable
    private final DifferentialVerifier verifier;

    /** Supplies the {@code verify.sh} and SCA configuration the {@code verify} tool's differential runs under. */
    @Nullable
    private final GenerationInput exercise;

    @Nullable
    private final StageChecks stageCheckService;

    /** The pre-generation tests snapshot, which is what lets the in-loop verifier tell untouched seeded files from files this run authored or changed. */
    private final Map<String, String> seedTestsFiles;

    private final boolean adaptation;

    private int bashSequence = 0;

    private long structuredMutations;

    private long verificationChecks;

    private int remainingFailures = Integer.MAX_VALUE;

    private boolean lastCheckPassed;

    private boolean repairModelUsed;

    @Override
    public boolean claimRepairModelHandoff() {
        if (repairModelUsed) {
            return false;
        }
        repairModelUsed = true;
        return true;
    }

    @Override
    public AuthoringProgress.Snapshot authoringProgress() {
        return new AuthoringProgress.Snapshot(structuredMutations, verificationChecks, remainingFailures, lastCheckPassed && !dirtySinceLastPassingCheck);
    }

    private void recordVerification(boolean passed, @Nullable AgentVerifyReport report) {
        verificationChecks++;
        lastCheckPassed = passed;
        remainingFailures = passed ? 0
                : report == null ? Integer.MAX_VALUE : Math.max(1, report.solutionFailedNames().size() + report.templateWronglyPassing().size() + report.blockingReasons().size());
    }

    private boolean sandboxSessionTerminated;

    /** {@code null} means the session is unstaged, which is what makes {@code verify} and {@code submit} run the full differential instead of one stage's check. */
    private volatile GenerationStage currentStage;

    /** Root artifacts the current semantic repair may change; {@code null} outside a finding-scoped repair. */
    private final AtomicReference<Set<String>> repairWritableRoots = new AtomicReference<>();

    private final AtomicReference<SeededStructuralTests> seededStructuralTests = new AtomicReference<>(SeededStructuralTests.EMPTY);

    private final AtomicReference<Supplier<SeededStructuralTests>> structuralOracleRefresh = new AtomicReference<>();

    /** Makes {@link AgentLoopRunner} keep the loop going instead of ending the session on a rejected {@code submit}; cleared by {@link #consumeSubmitVeto()}. */
    private volatile boolean submitVetoed;

    private volatile boolean dirtySinceLastPassingCheck = true;

    /** Resulting text of the latest successful structured write/edit, consumed immediately by the streaming decorator on this generation thread. */
    @Nullable
    private String latestMutationContent;

    @Nullable
    private volatile GenerationStage cachedPassingCheckStage;

    private final AtomicReference<StageCheckResult> cachedPassingCheck = new AtomicReference<>();

    /**
     * The TESTS stage's most recent {@link AgentVerifyReport}, so the STATEMENT stage's binding check can resolve {@code [task]} names without a build of its own. Set
     * opportunistically by an in-loop TESTS check and authoritatively by {@link #recordLastTestsReport}.
     */
    private final AtomicReference<AgentVerifyReport> lastTestsReport = new AtomicReference<>();

    private final AtomicReference<AgentVerifyReport> firstReferenceTestFailure = new AtomicReference<>();

    public SandboxAgentTools(InteractiveSandbox sandbox, String sessionId, DifferentialVerifier verifier, GenerationInput exercise) {
        this(sandbox, sessionId, verifier, exercise, Map.of(), false, null);
    }

    /**
     * A {@code null} {@code stageCheckService} while a stage is active makes {@code verify} and {@code submit} report the gate as unavailable rather than silently falling back
     * to the unstaged differential, which would answer a different question than the stage asked.
     */
    public SandboxAgentTools(InteractiveSandbox sandbox, String sessionId, DifferentialVerifier verifier, GenerationInput exercise, Map<String, String> seedTestsFiles,
            boolean adaptation, @Nullable StageChecks stageCheckService) {
        this.sandbox = sandbox;
        this.sessionId = sessionId;
        this.verifier = verifier;
        this.exercise = exercise;
        this.seedTestsFiles = Map.copyOf(seedTestsFiles);
        this.adaptation = adaptation;
        this.stageCheckService = stageCheckService;
    }

    /** Verify-free constructor for unit tests of the file and shell tools alone. */
    SandboxAgentTools(InteractiveSandbox sandbox, String sessionId) {
        this(sandbox, sessionId, null, null, Map.of(), false, null);
    }

    String readFile(String path) {
        return readFile(path, null, null);
    }

    /**
     * Reads a workspace file, optionally starting at a 1-indexed line and bounded to a line count. Output never exceeds {@link #READ_INLINE_MAX_CHARS}; when the file is longer,
     * the result ends with a footer naming the exact {@code offset} to continue from, so a large file is paged through this same tool instead of silently losing its middle to
     * the loop-level cap.
     *
     * @param path   the workspace-relative path to read
     * @param offset the 1-indexed line to start reading from; {@code null} starts at the top
     * @param limit  the maximum number of lines to return; {@code null} reads to the inline budget
     * @return the (possibly paged) file content, or an actionable error message if the path is invalid or unreadable
     */
    @Tool(name = "read_file", description = AgentToolDescriptions.READ_FILE)
    public String readFile(@ToolParam(description = AgentToolDescriptions.READ_FILE_PATH) String path,
            @ToolParam(required = false, description = AgentToolDescriptions.READ_FILE_OFFSET) Integer offset,
            @ToolParam(required = false, description = AgentToolDescriptions.READ_FILE_LIMIT) Integer limit) {
        String safe = SandboxPathPolicy.workspaceRelativePath(path);
        if (safe == null) {
            return SandboxPathPolicy.invalidPathError(path);
        }
        HyperionSecretMaterialPolicy.Assessment pathAssessment = SECRET_MATERIAL_POLICY.assess(safe, new byte[0]);
        if (!pathAssessment.isSafe()) {
            return SECRET_MATERIAL_POLICY.blockedObservation(pathAssessment);
        }
        String unreadable = unreadableInCurrentStage(safe);
        if (unreadable != null) {
            return unreadable;
        }
        String content;
        try {
            content = readCompleteFile(safe);
        }
        catch (IOException | UncheckedIOException | WorkspaceArchive.RejectedWorkspaceEntryException failure) {
            return "ERROR: could not read '" + safe + "': " + failure.getMessage();
        }
        String screened = screenObservation(safe, content);
        return screened.equals(content) ? pageFileContent(safe, content, offset, limit) : screened;
    }

    private String readCompleteFile(String safe) throws IOException {
        try (TarArchiveInputStream archive = sandbox.copyOut(sessionId, WORKSPACE + "/" + safe)) {
            Map<String, String> files = WorkspaceArchive.readTar(archive, "");
            String name = safe.substring(safe.lastIndexOf('/') + 1);
            String content = files.get(name);
            if (files.size() != 1 || content == null) {
                throw new IOException("Expected one regular text file");
            }
            return content;
        }
    }

    /**
     * Finds exact text in a workspace file or directory without allowing shell expansion or changing checkpoint state.
     *
     * @param path  the workspace-relative file or directory path
     * @param query the single-line text fragment
     * @return numbered matching lines, or an actionable error
     */
    @Tool(name = "search", description = AgentToolDescriptions.SEARCH)
    public String search(@ToolParam(description = AgentToolDescriptions.SEARCH_PATH) String path, @ToolParam(description = AgentToolDescriptions.SEARCH_QUERY) String query) {
        boolean searchWorkspaceRoot = path == null || path.isBlank();
        String safe = searchWorkspaceRoot ? "" : SandboxPathPolicy.workspaceRelativePath(path);
        if (!searchWorkspaceRoot && safe == null) {
            return SandboxPathPolicy.invalidPathError(path);
        }
        if (query == null || query.isBlank() || query.contains("\n") || query.contains("\r")) {
            return "ERROR: query must be non-empty text from a single line.";
        }
        HyperionSecretMaterialPolicy.Assessment pathAssessment = SECRET_MATERIAL_POLICY.assess(safe, new byte[0]);
        if (!pathAssessment.isSafe()) {
            return SECRET_MATERIAL_POLICY.blockedObservation(pathAssessment);
        }
        String unreadable = searchWorkspaceRoot ? null : unreadableInCurrentStage(safe);
        if (unreadable != null) {
            return unreadable;
        }
        String target = searchWorkspaceRoot ? WORKSPACE : WORKSPACE + "/" + safe;
        String label = searchWorkspaceRoot ? "the workspace root" : safe;
        // A root search is legitimate in every stage, so the closed directory is excluded from it rather than the search refused. Without this, grep returns the reference
        // exercise's own lines and the stage boundary is only as strong as the model's choice of tool.
        Stream<String> stageExclusions = currentStage == GenerationStage.SPEC ? Stream.of("--exclude-dir=reference") : Stream.of();
        String[] arguments = Stream.of(Stream.of("grep", "-RInFH", "--exclude-dir=.git", "--exclude-dir=target", "--exclude-dir=build", "--exclude-dir=node_modules"),
                stageExclusions, Stream.of("--", query, target)).flatMap(argument -> argument).toArray(String[]::new);
        SandboxExecResultDTO result = sandbox.exec(sessionId, GenerationWorkspace.SANDBOX_READ_TIMEOUT, arguments);
        if (result.exitCode() == 1 && result.stdout().isBlank()) {
            return "No matches in " + label + ".";
        }
        if (!result.isSuccess()) {
            return screenObservation(safe, "ERROR: could not search '" + label + "': " + result.combinedOutput());
        }
        StringBuilder safeMatches = new StringBuilder();
        for (String line : result.stdout().replace(WORKSPACE + "/", "").lines().toList()) {
            int pathEnd = line.indexOf(':');
            if (pathEnd < 1 || !SECRET_MATERIAL_POLICY.assess(line.substring(0, pathEnd), new byte[0]).isSafe()) {
                continue;
            }
            if (!safeMatches.isEmpty()) {
                safeMatches.append('\n');
            }
            safeMatches.append(line);
        }
        if (safeMatches.isEmpty()) {
            return "No safe matches in " + label + ".";
        }
        String output = safeMatches.toString();
        String screened = screenObservation(safe, output);
        if (!screened.equals(output)) {
            return screened;
        }
        if (screened.length() <= READ_INLINE_MAX_CHARS) {
            return screened.stripTrailing();
        }
        int lastLine = screened.lastIndexOf('\n', READ_INLINE_MAX_CHARS);
        return screened.substring(0, Math.max(0, lastLine)).stripTrailing() + "\n[More matches omitted. Narrow the query or path.]";
    }

    /** Cuts only on line boundaries, so a page never hands the model half a line it would then have to guess the rest of. */
    private static String pageFileContent(String safe, String content, @Nullable Integer offset, @Nullable Integer limit) {
        String[] allLines = content.split("\n", -1);
        // A trailing newline produces one final empty element that is an artifact of the split, not a real line.
        int totalLines = allLines.length > 1 && allLines[allLines.length - 1].isEmpty() ? allLines.length - 1 : allLines.length;
        int startLine = offset == null ? 1 : offset;
        if (startLine < 1) {
            return "ERROR: offset must be a 1-indexed line number (got " + startLine + ").";
        }
        if (startLine > totalLines) {
            return "ERROR: offset " + startLine + " is beyond the end of '" + safe + "' (" + totalLines + " lines total).";
        }
        if (limit != null && limit < 1) {
            return "ERROR: limit must be a positive line count (got " + limit + ").";
        }
        int requestedEnd = limit == null ? totalLines : Math.min(totalLines, startLine + limit - 1);
        StringBuilder selected = new StringBuilder();
        int lastIncludedLine = startLine - 1;
        for (int line = startLine; line <= requestedEnd; line++) {
            String text = allLines[line - 1];
            int addition = (selected.isEmpty() ? 0 : 1) + text.length();
            if (selected.length() + addition > READ_INLINE_MAX_CHARS) {
                if (selected.isEmpty()) {
                    // The first requested line alone exceeds the budget: hand back a shell recipe rather than an empty result the model cannot act on.
                    return "[Line " + line + " of '" + safe + "' is " + text.length() + " characters, more than the " + READ_INLINE_MAX_CHARS
                            + " this tool returns. Read it in slices with bash: sed -n '" + line + "p' " + safe + " | cut -c1-" + READ_INLINE_MAX_CHARS + "]";
                }
                break;
            }
            if (!selected.isEmpty()) {
                selected.append('\n');
            }
            selected.append(text);
            lastIncludedLine = line;
        }
        if (startLine == 1 && lastIncludedLine >= totalLines) {
            return content;
        }
        if (lastIncludedLine >= totalLines) {
            return selected.toString();
        }
        return selected + "\n\n[Showing lines " + startLine + "-" + lastIncludedLine + " of " + totalLines + ". Call read_file with offset=" + (lastIncludedLine + 1)
                + " to continue.]";
    }

    /**
     * Creates or overwrites a workspace file.
     *
     * @param path    the workspace-relative path to write
     * @param content the complete new file content
     * @return a confirmation, or an actionable error message
     */
    @Tool(name = "write_file", description = AgentToolDescriptions.WRITE_FILE)
    public String writeFile(@ToolParam(description = AgentToolDescriptions.WRITE_FILE_PATH) String path,
            @ToolParam(description = AgentToolDescriptions.WRITE_FILE_CONTENT) String content) {
        return writeFiles(List.of(new FileWrite(path, content)), null);
    }

    /** A complete UTF-8 file supplied to the multi-file authoring tool. */
    public record FileWrite(String path, String content) {
    }

    @Tool(name = "write_files", description = AgentToolDescriptions.WRITE_FILES)
    public String writeFiles(List<FileWrite> files) {
        return writeFiles(files, null);
    }

    String writeFiles(List<FileWrite> files, @Nullable BiConsumer<String, String> notifyWrite) {
        latestMutationContent = null;
        if (files == null || files.isEmpty() || files.size() > 8) {
            return "ERROR: supply between one and eight files.";
        }
        Map<String, String> changes = new LinkedHashMap<>();
        for (FileWrite file : files) {
            if (file == null || file.path() == null || file.content() == null) {
                return "ERROR: each file needs a path and content.";
            }
            String safe = SandboxPathPolicy.workspaceRelativePath(file.path());
            String rejection = writeRejection(file.path(), safe, file.content());
            if (rejection != null) {
                return rejection;
            }
            if (changes.keySet().stream().anyMatch(path -> path.equals(safe) || path.startsWith(safe + "/") || safe.startsWith(path + "/"))) {
                return "ERROR: conflicting file paths. No file was written.";
            }
            changes.put(safe, file.content());
        }
        changes.entrySet().removeIf(entry -> hasSameContent(entry.getKey(), entry.getValue()));
        String path = files.getFirst().path();
        if (changes.isEmpty()) {
            return files.size() == 1
                    ? "No change: '" + path + "' already has this exact content. Use verify to inspect the outstanding failure; change the implementation before writing again."
                    : "No change: all files already have this exact content.";
        }
        try (InputStream archive = WorkspaceArchive.buildWorkspaceTarStream(changes, Map.of())) {
            markDirty();
            sandbox.copyIn(sessionId, WORKSPACE, archive);
        }
        catch (IOException | UncheckedIOException | WorkspaceArchive.RejectedWorkspaceEntryException failure) {
            return "ERROR: could not write '" + path + "': " + failure.getMessage();
        }
        structuredMutations += changes.size();
        if (notifyWrite != null) {
            changes.forEach(notifyWrite);
        }
        if (files.size() == 1) {
            latestMutationContent = files.getFirst().content();
            return "Wrote " + latestMutationContent.length() + " characters to " + changes.keySet().iterator().next();
        }
        return "Wrote " + changes.size() + " files.";
    }

    private @Nullable String writeRejection(String path, @Nullable String safe, String content) {
        if (content.getBytes(StandardCharsets.UTF_8).length > WorkspaceArchive.MAX_FILE_BYTES) {
            return "ERROR: file exceeds the workspace size limit. No file was written.";
        }
        String pathRejection = writablePathRejection(path, safe, "write");
        if (pathRejection != null) {
            return pathRejection;
        }
        String contractRejection = approvedContractWriteRejection(safe, content);
        if (contractRejection != null) {
            return contractRejection + " No file was written; the workspace is unchanged. Do not delete or retry this path.";
        }
        String packageRejection = javaPackageWriteRejection(safe, content);
        if (packageRejection != null) {
            return packageRejection + " No file was written; the workspace is unchanged.";
        }
        return null;
    }

    private boolean hasSameContent(String path, String content) {
        try {
            return content.equals(readCompleteFile(path));
        }
        catch (IOException | UncheckedIOException | WorkspaceArchive.RejectedWorkspaceEntryException failure) {
            // Equality is unknown for a missing or unreadable file. A successful replacement still invalidates verification.
            return false;
        }
    }

    /**
     * Replaces a unique snippet of text in a workspace file.
     *
     * @param path    the workspace-relative path to edit
     * @param oldText the exact text to replace; must occur exactly once
     * @param newText the replacement text
     * @return a confirmation, or an actionable error message if the match is missing or ambiguous
     */
    @Tool(name = "edit_file", description = AgentToolDescriptions.EDIT_FILE)
    public String editFile(@ToolParam(description = AgentToolDescriptions.EDIT_FILE_PATH) String path,
            @ToolParam(description = AgentToolDescriptions.EDIT_FILE_OLD_TEXT) String oldText, @ToolParam(description = AgentToolDescriptions.EDIT_FILE_NEW_TEXT) String newText) {
        latestMutationContent = null;
        String safe = SandboxPathPolicy.workspaceRelativePath(path);
        if (safe == null) {
            return SandboxPathPolicy.invalidPathError(path);
        }
        HyperionSecretMaterialPolicy.Assessment pathAssessment = SECRET_MATERIAL_POLICY.assess(safe, new byte[0]);
        if (!pathAssessment.isSafe()) {
            return SECRET_MATERIAL_POLICY.blockedObservation(pathAssessment);
        }
        String unreadable = unreadableInCurrentStage(safe);
        if (unreadable != null) {
            return unreadable;
        }
        if (oldText.isEmpty()) {
            return "ERROR: oldText must not be empty.";
        }
        String stageRejection = stageWriteRejection(safe);
        if (stageRejection != null) {
            return stageRejection;
        }
        String current;
        try {
            current = readCompleteFile(safe);
        }
        catch (IOException | UncheckedIOException | WorkspaceArchive.RejectedWorkspaceEntryException failure) {
            return "ERROR: could not read '" + safe + "' for editing: " + failure.getMessage();
        }
        String screened = screenObservation(safe, current);
        if (!screened.equals(current)) {
            return screened;
        }
        AgentTextEdit.Outcome outcome = AgentTextEdit.applyUniqueReplacement(safe, current, oldText, newText);
        if (outcome.error() != null) {
            return outcome.error();
        }
        String writeResult = writeFile(safe, outcome.content());
        if (!writeResult.startsWith("Wrote ")) {
            return writeResult;
        }
        return "Replaced 1 occurrence in " + safe + ".";
    }

    /**
     * Deletes one generated file without exposing unrestricted filesystem deletion to the model.
     *
     * @param path the workspace-relative file path to delete
     * @return a confirmation, or an actionable error message
     */
    @Tool(name = "delete_file", description = AgentToolDescriptions.DELETE_FILE)
    public String deleteFile(@ToolParam(description = AgentToolDescriptions.DELETE_FILE_PATH) String path) {
        latestMutationContent = null;
        String safe = SandboxPathPolicy.workspaceRelativePath(path);
        String pathRejection = writablePathRejection(path, safe, "delete");
        if (pathRejection != null) {
            return pathRejection;
        }
        if ("SPEC.md".equals(safe)) {
            String contractRejection = approvedContractWriteRejection(safe, "");
            if (contractRejection != null) {
                return contractRejection;
            }
        }
        SandboxExecResultDTO result = sandbox.exec(sessionId, GenerationWorkspace.SANDBOX_READ_TIMEOUT, "sh", "-c",
                "if [ -e \"$1\" ] || [ -L \"$1\" ]; then rm -- \"$1\" && printf DELETED; else printf ABSENT; fi", "sh", WORKSPACE + "/" + safe);
        if (!result.isSuccess()) {
            return "ERROR: could not delete '" + safe + "': " + result.combinedOutput();
        }
        if ("ABSENT".equals(result.stdout())) {
            return "No change: '" + safe + "' does not exist.";
        }
        if (!"DELETED".equals(result.stdout())) {
            return "ERROR: could not determine whether '" + safe + "' was deleted.";
        }
        structuredMutations++;
        markDirty();
        return "Deleted " + safe;
    }

    /** The complete content produced by the latest successful structured write/edit, or {@code null} for deletion/failure. */
    @Nullable
    String latestMutationContent() {
        return latestMutationContent;
    }

    /**
     * @return the number of shell calls that can leave processes or changes outside the editable workspace
     */
    public int shellCommandCount() {
        return bashSequence;
    }

    /**
     * Runs a shell command in the workspace root.
     *
     * @param command the shell command to run, as a single string
     * @return the exit status followed by the combined stdout/stderr
     */
    @Tool(name = "bash", description = AgentToolDescriptions.BASH)
    public String bash(@ToolParam(description = AgentToolDescriptions.BASH_COMMAND) String command) {
        if (command == null || command.isBlank()) {
            return "ERROR: no command provided. Put the shell command in the \"command\" field as a single string, e.g. {\"command\": \"ls -R\"}.";
        }
        // Rejected up front rather than run: the shell's failure on an argv array reads to the model like a problem with the command, so it retries the same array form.
        if (AgentShellCommand.isRenderedArgvArray(command)) {
            return SandboxPathPolicy
                    .deniedCommand("The command must be a single shell string, e.g. {\"command\":\"ls -R\"}. You sent a JSON array, which I cannot run. Re-send it as one string.");
        }
        // `apply_patch` is not installed, so the shell would exit 127 and leave the workspace unchanged while the model believes the edit landed. Reject it loudly instead.
        if (AgentShellCommand.isApplyPatchInvocation(command)) {
            return SandboxPathPolicy.deniedCommand("apply_patch is NOT available. Use write_file (new file / full rewrite) or edit_file (exact unique snippet) instead.");
        }
        if (SandboxPathPolicy.mutatesManagedBuildInfrastructure(command)) {
            return SandboxPathPolicy.deniedCommand("Do not modify tests-repository build/harness files such as tests/build.gradle. They are seeded by Artemis and graded "
                    + "verbatim; edit only test source files under tests/test/<package path>/ instead.");
        }
        // Refused rather than run: one javap dump of the Ares security implementation is enough to start a run-long bytecode study that never writes a test.
        if (SandboxPathPolicy.inspectsDependencyArtifacts(command)) {
            return SandboxPathPolicy.dependencyArtifactsError();
        }
        // Even a read-only inspection invalidates the cached passing check, because a shell command can mutate the workspace outside the file tools' guardrails.
        markDirty();
        if (verifier != null) {
            verifier.invalidateFeedback();
        }
        int sequence = bashSequence++;
        String logPath = SPILL_DIR + "/bash-" + sequence + ".log";
        String commandPath = SPILL_DIR + "/bash-" + sequence + ".sh";
        List<String> protectedPaths = protectedWriteBoundaryPaths();
        String snapshotPath = SPILL_DIR + "/stage-snapshot-" + sequence;
        // Every element of the wrapper defends the meta line, which carries the only authoritative exit code. The command travels base64-encoded into its own script file so
        // unbalanced quoting fails inside `sh "$CMD"` rather than taking the wrapper down with it; the subshell keeps an `exit` inside the command (verify.sh does this) from
        // aborting the wrapper before it reports; output is redirected rather than piped because POSIX sh has no PIPESTATUS; and `wc` runs through `tr -d` because some
        // implementations pad the count with spaces. `ulimit -f` caps the spill, `</dev/null` stops a stdin-reading command hanging to the timeout, and coreutils `timeout`
        // stops a slow command before the session-destroying exec timeout fires.
        String encodedCommand = Base64.getEncoder().encodeToString(command.getBytes(StandardCharsets.UTF_8));
        String script = "LOG=" + logPath + "\n" + "CMD=" + commandPath + "\n" + "SNAP=" + snapshotPath + "\n" + "mkdir -p " + SPILL_DIR + "\n" + "printf '%s' '" + encodedCommand
                + "' | base64 -d > \"$CMD\"\n" + stageSnapshotSetup(protectedPaths) + "if [ \"$snapshot_ok\" -eq 1 ] && command -v timeout >/dev/null 2>&1; then\n"
                + "  ( ulimit -f " + SPILL_ULIMIT_BLOCKS + " 2>/dev/null; cd " + WORKSPACE + " && timeout " + BASH_SOFT_TIMEOUT_SECONDS
                + " sh \"$CMD\" ) </dev/null > \"$LOG\" 2>&1\n" + "  rc=$?\n" + "elif [ \"$snapshot_ok\" -eq 1 ]; then\n" + "  ( ulimit -f " + SPILL_ULIMIT_BLOCKS
                + " 2>/dev/null; cd " + WORKSPACE + " && sh \"$CMD\" ) </dev/null > \"$LOG\" 2>&1\n" + "  rc=$?\n" + "else\n"
                + "  printf 'ERROR: Artemis could not checkpoint the current stage boundary, so the shell command was not run. Use the structured file tools instead.\\n' > \"$LOG\"\n"
                + "  rc=2\n" + "fi\n" + stageSnapshotRestore(protectedPaths) + "bytes=$(wc -c < \"$LOG\" | tr -d ' \\t')\n" + "lines=$(wc -l < \"$LOG\" | tr -d ' \\t')\n"
                + "printf '__HYP_META__ rc=%s bytes=%s lines=%s\\n' \"$rc\" \"$bytes\" \"$lines\"\n" + "tail -c " + BASH_TAIL_BYTES + " \"$LOG\"\n";
        SandboxExecResultDTO result = sandbox.exec(sessionId, BASH_TIMEOUT, "sh", "-c", script);
        if (result.timedOut()) {
            sandboxSessionTerminated = true;
            throw new SandboxUnavailableException("Sandbox command timed out and the sandbox session was terminated");
        }
        String output = composeBashOutput(result, logPath);
        if (stageCheckService != null) {
            List<String> contractRejections = Stream
                    .of(stageCheckService.restoreApprovedSpecAfterCommand(sandbox, sessionId), stageCheckService.approvedOwnershipViolationAfterCommand(sandbox, sessionId))
                    .flatMap(Optional::stream).toList();
            if (!contractRejections.isEmpty()) {
                output = String.join("\n", contractRejections) + "\n" + output;
            }
        }
        return screenObservation("tool/bash", output);
    }

    @Override
    public boolean isSandboxSessionTerminated() {
        return sandboxSessionTerminated;
    }

    /**
     * Called by the orchestrator before each stage's bounded agent loop. Resetting the cache here is what stops a fresh stage, or a re-entry into the same stage after gate
     * feedback, from reusing a pass computed before this call.
     *
     * @param stage the stage the orchestrator is about to run
     */
    /**
     * Why a path may not be read in the stage now running, or null when it may.
     *
     * The specification stage receives its whole form contract in the system prompt, so
     * {@code reference/} holds nothing it needs. Saying so in the prompt is not enough: the directory
     * is still there and reading it is still cheap, and a stage budgeted for a handful of turns can
     * spend all of them re-reading a guide it was already given, then fail its gate for a document it
     * never wrote. The later stages have no inline contract and read the same directory legitimately,
     * which is why this is scoped to one stage rather than removed from the workspace. The learner-test assessment guide remains available because the form contract does not
     * explain that runtime capability.
     *
     * The refusal names the alternative rather than only forbidding, so the model spends its next turn
     * writing instead of retrying the same read.
     *
     * @param path a workspace-relative path that has already passed the path and secret policies
     * @return the observation to return instead of the file contents, or null to allow the read
     */
    @Nullable
    private String unreadableInCurrentStage(String path) {
        if (currentStage != GenerationStage.SPEC || !path.startsWith("reference/") || path.equals("reference/style/student-tests.md")
                || path.equals("reference/style/runtime-observation.md")) {
            return null;
        }
        return "REFUSED: '" + path + "' is not readable in the specification stage. The complete SPEC.md section and table contract is in your instructions, "
                + "so this file adds no needed form guidance here. Write /workspace/SPEC.md now.";
    }

    /**
     * Called by the orchestrator before each stage's bounded agent loop. Resetting the cache here is what stops a fresh stage, or a re-entry into the same stage after gate
     * feedback, from reusing a pass computed before this call.
     *
     * @param stage the stage the orchestrator is about to run
     */
    public void enterStage(GenerationStage stage) {
        this.repairWritableRoots.set(null);
        this.currentStage = stage;
        if (stage == GenerationStage.SPEC) {
            firstReferenceTestFailure.set(null);
        }
        resetVerificationProgress();
    }

    /**
     * Limits an unstaged semantic repair to the coherent artifact surface implicated by its review finding. A later mechanical-correction attempt is unrestricted because its
     * verifier report provides concrete cross-artifact evidence.
     *
     * @param writableRoots workspace-root artifacts such as {@code tests}, {@code test-plan.json}, or {@code problem-statement.md}
     */
    public void enterRepairScope(Set<String> writableRoots) {
        this.currentStage = null;
        this.repairWritableRoots.set(Set.copyOf(writableRoots));
        resetVerificationProgress();
    }

    public void exitRepairScope() {
        this.repairWritableRoots.set(null);
    }

    public Set<String> seededStructuralTestNames() {
        return seededStructuralTests.get().testNames();
    }

    public SeededStructuralTests seededStructuralTests() {
        return seededStructuralTests.get();
    }

    /**
     * The structural oracle is server-owned, never agent-authored, so it is re-materialized at every TESTS and full-verification boundary rather than read from the workspace.
     *
     * @param refresh re-materializes the oracle and yields its authoritative test names
     */
    public void configureStructuralOracleRefresh(Supplier<SeededStructuralTests> refresh) {
        structuralOracleRefresh.set(refresh);
    }

    /**
     * @return the oracle's authoritative test names, empty when no refresh is installed
     */
    public SeededStructuralTests refreshStructuralOracle() {
        Supplier<SeededStructuralTests> refresh = structuralOracleRefresh.get();
        if (refresh != null) {
            SeededStructuralTests result = refresh.get();
            seededStructuralTests.set(result == null ? SeededStructuralTests.EMPTY : result);
        }
        return seededStructuralTests.get();
    }

    /** Validates structured mutations in the same order, retaining the operation in root-path errors. */
    private @Nullable String writablePathRejection(String path, @Nullable String safe, String operation) {
        if (safe == null) {
            return SandboxPathPolicy.invalidPathError(path);
        }
        if (!SandboxPathPolicy.isWritableGenerationPath(safe)) {
            return "ERROR: " + operation
                    + " only SPEC.md, test-plan.json, problem-statement.md, or files inside solution/, template/, or tests/. Workspace build infrastructure is managed by Artemis.";
        }
        String stageRejection = stageWriteRejection(safe);
        if (stageRejection != null) {
            return stageRejection;
        }
        return SandboxPathPolicy.isManagedBuildInfrastructurePath(safe) ? SandboxPathPolicy.immutableHarnessError(safe) : null;
    }

    /**
     * Stages are monotonic: a stage may correct its own executable artifact or an earlier executable dependency, but never pre-author a later one, which would leave the later
     * stage undoing an artifact written before its instructions and gates existed. Repair loops may rewrite executable artifacts; the approved specification stays read-only
     * through {@link #approvedContractWriteRejection}.
     */
    private @Nullable String stageWriteRejection(String path) {
        GenerationStage stage = currentStage;
        if (stage == null) {
            Set<String> writableRoots = repairWritableRoots.get();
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
    private static List<String> protectedStagePaths(@Nullable GenerationStage stage) {
        if (stage == null) {
            return List.of();
        }
        return switch (stage) {
            case SPEC -> List.of("solution", "template", "tests", "test-plan.json", "problem-statement.md");
            case TESTS -> List.of("SPEC.md", "problem-statement.md");
            case STATEMENT -> List.of("SPEC.md", "solution", "template", "tests", "test-plan.json");
        };
    }

    private List<String> protectedWriteBoundaryPaths() {
        if (currentStage != null) {
            return protectedStagePaths(currentStage);
        }
        Set<String> writableRoots = repairWritableRoots.get();
        if (writableRoots == null) {
            return List.of();
        }
        return List.of("SPEC.md", "solution", "template", "tests", "test-plan.json", "problem-statement.md").stream().filter(path -> !writableRoots.contains(path)).toList();
    }

    private static String stageSnapshotSetup(List<String> protectedPaths) {
        if (protectedPaths.isEmpty()) {
            return "snapshot_ok=1\n";
        }
        String paths = String.join(" ", protectedPaths);
        return "rm -rf \"$SNAP\"\n" + "mkdir -p \"$SNAP/data\"\n" + ": > \"$SNAP/present\"\n" + "snapshot_ok=1\n" + "for item in " + paths + "; do\n" + "  if [ -e \"" + WORKSPACE
                + "/$item\" ]; then\n" + "    if cp -a \"" + WORKSPACE + "/$item\" \"$SNAP/data/$item\"; then\n" + "      printf '%s\\n' \"$item\" >> \"$SNAP/present\"\n"
                + "    else\n" + "      snapshot_ok=0\n" + "    fi\n" + "  fi\n" + "done\n";
    }

    private static String stageSnapshotRestore(List<String> protectedPaths) {
        if (protectedPaths.isEmpty()) {
            return "";
        }
        String paths = String.join(" ", protectedPaths);
        return "if [ \"$snapshot_ok\" -eq 1 ]; then\n" + "  protected_changed=0\n" + "  for item in " + paths + "; do\n" + "    if grep -Fxq \"$item\" \"$SNAP/present\"; then\n"
                + "      if [ ! -e \"" + WORKSPACE + "/$item\" ] || ! diff -qr \"$SNAP/data/$item\" \"" + WORKSPACE + "/$item\" >/dev/null 2>&1; then protected_changed=1; fi\n"
                + "    elif [ -e \"" + WORKSPACE + "/$item\" ]; then\n" + "      protected_changed=1\n" + "    fi\n" + "  done\n" + "  if [ \"$protected_changed\" -eq 1 ]; then\n"
                + "    for item in " + paths + "; do\n" + "      rm -rf \"" + WORKSPACE + "/$item\"\n" + "      if grep -Fxq \"$item\" \"$SNAP/present\"; then\n"
                + "        cp -a \"$SNAP/data/$item\" \"" + WORKSPACE + "/$item\"\n" + "      fi\n" + "    done\n"
                + "    printf '\\nERROR: the shell command changed files outside the current stage. Artemis restored those protected artifacts; use the structured file tools only within this stage write boundary.\\n' >> \"$LOG\"\n"
                + "    rc=2\n" + "  fi\n" + "fi\n" + "rm -rf \"$SNAP\"\n";
    }

    private @Nullable String approvedContractWriteRejection(String path, String content) {
        return stageCheckService == null ? null : stageCheckService.validateArtifactWrite(sessionId, path, content).orElse(null);
    }

    /**
     * Rejects a Java source before it can enter a package that the grader cannot compile. Returning it on the write that introduced the mismatch avoids hiding a deterministic
     * error until the end-of-stage build.
     */
    private @Nullable String javaPackageWriteRejection(String path, String content) {
        if (exercise == null || exercise.packageName() == null || exercise.packageName().isBlank() || !path.endsWith(".java")) {
            return null;
        }
        String reason = ExerciseIntegrityGate.javaGeneratedSourceWriteReason(exercise.packageName().strip(), path, content);
        return reason == null ? null : "ERROR: Java build contract mismatch for '" + path + "'. " + reason;
    }

    /**
     * Called once after the staged run finishes, however it finished. The tools instance is shared with any later single-loop repair attempt, so without this reset
     * {@code verify} and {@code submit} would keep routing through whichever stage the staged run last entered. Idempotent even when no stage was ever entered.
     */
    public void exitStagedGeneration() {
        this.currentStage = null;
        this.repairWritableRoots.set(null);
        resetVerificationProgress();
    }

    /**
     * Consulted only by the orchestrator's per-stage exit gate. {@code verify} and {@code submit} never read it and always run the live check.
     *
     * @param stage the stage the orchestrator is about to gate
     * @return the cached passing result if the stage matches and nothing has mutated the workspace since, otherwise empty
     */
    public Optional<StageCheckResult> reuseCachedPassingCheck(GenerationStage stage) {
        StageCheckResult cached = cachedPassingCheck.get();
        if (!dirtySinceLastPassingCheck && stage.equals(cachedPassingCheckStage) && cached != null) {
            return Optional.of(cached);
        }
        return Optional.empty();
    }

    /**
     * Called by the orchestrator right after its TESTS gate resolves. Necessary because that gate can resolve without any in-loop {@code verify} or {@code submit} call — a
     * reused cache, or a TESTS turn that called neither tool — leaving the STATEMENT stage's binding check with no exact test names to resolve against.
     *
     * @param report the TESTS stage's report, or {@code null} if none is available
     */
    public void recordLastTestsReport(@Nullable AgentVerifyReport report) {
        this.lastTestsReport.set(report);
        if (report != null && report.solutionTests() > 0 && !report.solutionPassed() && !report.solutionFailureEvidence().isEmpty()) {
            firstReferenceTestFailure.compareAndSet(null, report);
        }
    }

    /**
     * Returns the first executed reference test failure for the current contract, even if later edits made its grader pass.
     *
     * @return the native report, or empty before any such failure
     */
    public Optional<AgentVerifyReport> firstReferenceTestFailure() {
        return Optional.ofNullable(firstReferenceTestFailure.get());
    }

    private void resetVerificationProgress() {
        this.dirtySinceLastPassingCheck = true;
        this.cachedPassingCheckStage = null;
        this.cachedPassingCheck.set(null);
        this.lastCheckPassed = false;
        this.remainingFailures = Integer.MAX_VALUE;
    }

    private void markDirty() {
        this.dirtySinceLastPassingCheck = true;
    }

    private String composeBashOutput(SandboxExecResultDTO result, String logPath) {
        String output = result.combinedOutput() == null ? "" : result.combinedOutput();
        int newline = output.indexOf('\n');
        Matcher meta = BASH_META.matcher(newline < 0 ? output.strip() : output.substring(0, newline).strip());
        if (!meta.matches()) {
            // Meta line missing only if the wrapper itself failed; still return something actionable.
            return "exit=" + result.exitCode() + "\n" + charTail(output);
        }
        String rc = meta.group(1);
        long bytes = Long.parseLong(meta.group(2));
        String lines = meta.group(3);
        String body = newline < 0 ? "" : output.substring(newline + 1);
        // coreutils `timeout` reports a stopped command as 124, or 137 when it escalated to KILL. Naming the cause stops the model reading the partial output as a real result.
        String timeoutNote = "124".equals(rc) || "137".equals(rc) ? "\n\n[Exit code " + rc + " usually means the command was stopped at the " + BASH_SOFT_TIMEOUT_SECONDS
                + "-second limit. The output above is partial. " + "Run something faster or split the work.]" : "";
        if (bytes <= BASH_TAIL_BYTES) {
            // An explicit marker, so the model never has to guess whether a silent command succeeded quietly or its output was lost.
            return "exit=" + rc + "\n" + (body.isBlank() ? "(no output)" : body) + timeoutNote;
        }
        return "exit=" + rc + "\n" + body + "\n\n[Showing the last " + BASH_TAIL_BYTES + " of " + bytes + " bytes (" + lines + " lines total). Full output saved in the sandbox at "
                + logPath + " — read more with: tail -n 200 " + logPath + "  (or sed -n '1,200p' " + logPath + ", grep PATTERN " + logPath + ")]" + timeoutNote;
    }

    private static String charTail(String output) {
        if (output.length() <= BASH_TAIL_BYTES) {
            return output;
        }
        return "[showing the last " + BASH_TAIL_BYTES + " of " + output.length() + " characters]\n" + output.substring(output.length() - BASH_TAIL_BYTES);
    }

    /**
     * Runs the mechanical precheck for the current session: a staged session checks only the current stage, at the depth that stage can afford, and defers a check whose
     * artifacts do not exist yet rather than failing it; an unstaged session runs the full differential over the complete candidate.
     * <p>
     * Every call re-runs its check. A passing call populates the cache the orchestrator's exit gate may reuse, but never reads that cache itself.
     *
     * @return the agent-readable observation carrying a {@code MECHANICAL PRECHECK: PASS/FAIL} verdict line, or an error message if neither path is wired
     */
    @Tool(name = "verify", description = AgentToolDescriptions.VERIFY)
    public String verify() {
        GenerationStage stage = currentStage;
        if (stage != null) {
            return screenObservation("tool/verify", formatStageCheckObservation(runStageCheck(stage)));
        }
        if (verifier == null || exercise == null) {
            return "ERROR: the verify tool is unavailable in this session. Stop and report this configuration failure. Internal verification scripts remove sources for isolation and require server-managed restoration; they are not a shell fallback.";
        }
        AgentVerifyReport report = verifier.selfCheck(sandbox, sessionId, exercise, seedTestsFiles, adaptation, refreshStructuralOracle());
        recordVerification(report.wouldBeAccepted(), report);
        if (report.wouldBeAccepted()) {
            dirtySinceLastPassingCheck = false;
        }
        return screenObservation("tool/verify", report.toObservation());
    }

    private static String screenObservation(String logicalPath, String observation) {
        HyperionSecretMaterialPolicy.Assessment assessment = SECRET_MATERIAL_POLICY.assess(logicalPath, observation.getBytes(StandardCharsets.UTF_8));
        return assessment.isSafe() ? observation : SECRET_MATERIAL_POLICY.blockedObservation(assessment);
    }

    /**
     * Signals that the exercise, or in a staged session this stage's artifact, is complete.
     * <p>
     * A staged {@code submit} re-runs the current stage's check itself rather than trusting an earlier {@code verify} call, however recent, and on failure vetoes the loop's
     * normal "submit ends the session" effect (see {@link SubmitVetoAware}) so the model must fix the reported issues and resubmit. An unstaged session is never gated.
     *
     * @param summary an optional one-line summary of what was created or changed
     * @return a confirmation, or a rejection carrying the stage check's report
     */
    @Tool(name = "submit", description = AgentToolDescriptions.SUBMIT)
    public String submit(@ToolParam(required = false, description = AgentToolDescriptions.SUBMIT_SUMMARY) String summary) {
        GenerationStage stage = currentStage;
        if (stage != null) {
            StageCheckResult result = runStageCheck(stage);
            // Assigned rather than only set on rejection, so a passing resubmit can never be blocked by a veto a caller failed to consume after an earlier rejection.
            submitVetoed = !result.passed() && !result.contractRedesignRequired();
            if (result.contractRedesignRequired()) {
                return screenObservation("tool/submit",
                        "Submitted for controller-owned specification review; this candidate has not passed verification.\n" + formatStageCheckObservation(result));
            }
            if (submitVetoed) {
                return screenObservation("tool/submit", "SUBMIT REJECTED — fix these and resubmit:\n" + formatStageCheckObservation(result));
            }
        }
        return "Submitted for verification" + (summary == null || summary.isBlank() ? "." : ": " + summary);
    }

    @Override
    public Optional<String> pendingCompletionFeedback() {
        return currentStage == null ? Optional.empty()
                : Optional.of("This stage is not submitted. Write its artifact through the file tools, then call submit by itself. "
                        + "A specification, source file, or completion report returned only as chat text does not write or submit the workspace.");
    }

    @Override
    public boolean consumeSubmitVeto() {
        boolean vetoed = submitVetoed;
        submitVetoed = false;
        return vetoed;
    }

    /** Shared by {@link #verify} and the gating half of {@link #submit} so their dispatch, caching, and report-threading cannot diverge. */
    private StageCheckResult runStageCheck(GenerationStage stage) {
        if (stageCheckService == null || exercise == null) {
            return StageCheckResult.failed("ERROR: the stage-check service is unavailable in this session.");
        }
        if (stage == GenerationStage.TESTS) {
            refreshStructuralOracle();
        }
        StageCheckResult result = stageCheckService.check(stage, sandbox, sessionId, exercise, seedTestsFiles, lastTestsReport.get(), seededStructuralTests.get());
        recordVerification(result.passed(), result.report());
        if (stage == GenerationStage.TESTS && result.report() != null) {
            recordLastTestsReport(result.report());
        }
        if (result.passed()) {
            dirtySinceLastPassingCheck = false;
            cachedPassingCheckStage = stage;
            cachedPassingCheck.set(result);
        }
        return result;
    }

    /** Synthesizes the verdict line for observations that do not already state one, so {@code verify} and {@code submit} speak one vocabulary across every stage. */
    private static String formatStageCheckObservation(StageCheckResult result) {
        String observation = result.observation();
        if (observation != null && observation.contains(SELF_REPORTED_VERDICT_MARKER)) {
            return observation;
        }
        String verdict = result.passed() ? "MECHANICAL PRECHECK: PASS" : "MECHANICAL PRECHECK: FAIL";
        return observation == null || observation.isBlank() ? verdict : verdict + "\n" + observation;
    }

    static boolean mutatesManagedBuildInfrastructure(String command) {
        return SandboxPathPolicy.mutatesManagedBuildInfrastructure(command);
    }

    /**
     * The allowlist is what makes every path below safe to interpolate into a shell command: it admits only source-file characters, so quotes, {@code $}, {@code ;} and
     * traversal are all rejected here rather than escaped later.
     *
     * @return the relative path, or {@code null} if it is unsafe
     */
    static String workspaceRelativePath(String path) {
        return SandboxPathPolicy.workspaceRelativePath(path);
    }
}
