package de.tum.cit.aet.artemis.buildagent.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.eclipse.jgit.lib.ObjectId;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.programming.dto.BuildResultNotification;
import de.tum.cit.aet.artemis.programming.dto.StaticCodeAnalysisReportDTO;

/**
 * Represents all the information returned by the local CI system about a build.
 * Note: due to limitations with inheritance, we cannot declare this as a record, but we can use it in a similar way with final fields.
 */

// NOTE: this data structure is used in shared code between core and build agent nodes. Changing it requires that the shared data structures in Redis
// in the future are migrated or cleared. Changes should be communicated in release notes as potentially breaking changes.
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record BuildResult(String assignmentRepoBranchName, String assignmentRepoCommitHash, String testsRepoCommitHash, boolean isBuildSuccessful, ZonedDateTime buildRunDate,
        List<LocalCIJobDTO> jobs, List<BuildLogDTO> buildLogEntries, List<StaticCodeAnalysisReportDTO> staticCodeAnalysisReports, boolean hasLogs, Integer buildScriptExitCode)
        implements BuildResultNotification, Serializable {

    public BuildResult {
        buildRunDate = Objects.requireNonNullElse(buildRunDate, ZonedDateTime.now());
        jobs = Objects.requireNonNullElse(jobs, new ArrayList<>());
        staticCodeAnalysisReports = Objects.requireNonNullElse(staticCodeAnalysisReports, new ArrayList<>());
        buildLogEntries = Objects.requireNonNullElse(buildLogEntries, new ArrayList<>());
        hasLogs = !buildLogEntries.isEmpty();
    }

    public BuildResult(String branch, String assignmentRepoCommitHash, String testsRepoCommitHash, List<BuildLogDTO> buildLogs, boolean isBuildSuccessful) {
        this(branch, assignmentRepoCommitHash, testsRepoCommitHash, isBuildSuccessful, null, null, buildLogs, null, buildLogs != null && !buildLogs.isEmpty(), null);
    }

    /**
     * A runner exit code means that the agent completed checkout, even for a failed compilation. A container
     * without the tests repository still reports the group's tests hash for submission matching.
     *
     * @param job the job this agent executed
     * @return the pinned revision the runner received, or null when the checkout cannot be established
     */
    @Nullable
    public String checkedOutTestsCommitHash(BuildJobQueueItem job) {
        if (buildScriptExitCode == null || job.repositoryInfo().testRepositoryUri() == null || testsRepoCommitHash == null
                || !testsRepoCommitHash.equals(job.buildConfig().testCommitHash()) || !ObjectId.isId(testsRepoCommitHash) || ObjectId.zeroId().name().equals(testsRepoCommitHash)) {
            return null;
        }
        return testsRepoCommitHash;
    }

    @Override
    public Double buildScore() {
        // the real score is calculated in the grading service
        return 0D;
    }

    /**
     * NOTE: Local CI does not support checking for artifacts as of now.
     *
     * @return will always return false because LocalCI does not support checking for artifacts.
     */
    @Override
    public boolean hasArtifact() {
        return false;
    }

    @Override
    public List<BuildLogDTO> extractBuildLogs() {
        return buildLogEntries;
    }

    /**
     * Returns a copy of this build result that carries the given build logs instead of its own.
     *
     * @param buildLogs the build logs the copy should carry
     * @return a copy of this result with the given build logs
     */
    public BuildResult withBuildLogs(List<BuildLogDTO> buildLogs) {
        return new BuildResult(assignmentRepoBranchName, assignmentRepoCommitHash, testsRepoCommitHash, isBuildSuccessful, buildRunDate, jobs, buildLogs, staticCodeAnalysisReports,
                buildLogs != null && !buildLogs.isEmpty(), buildScriptExitCode);
    }
}
