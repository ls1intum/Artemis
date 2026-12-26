package de.tum.cit.aet.artemis.localci.domain;

import java.time.ZonedDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.core.domain.AggregateRoot;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;

@Entity
@Table(name = "build_job")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@AggregateRoot("Build queue record; `result_id` is a reference, not a parent.")
public class BuildJob extends DomainObject {

    @Column(name = "build_job_id")
    private String buildJobId;

    // Shared by the container jobs of one multi-container build; null for a job that builds a submission on its own.
    @Column(name = "build_group_id")
    private String buildGroupId;

    @Column(name = "name")
    private String name;

    @Column(name = "exercise_id")
    private Long exerciseId;

    @Column(name = "course_id")
    private Long courseId;

    @Column(name = "participation_id")
    private Long participationId;

    // Many-to-one: the container jobs of a multi-container build all link to the one result they merged into.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    private Result result;

    @Column(name = "build_agent_address")
    private String buildAgentAddress;

    @Nullable
    @Column(name = "build_agent_display_name")
    private String buildAgentDisplayName;

    @Column(name = "build_submission_date")
    private ZonedDateTime buildSubmissionDate;

    @Column(name = "build_start_date")
    private ZonedDateTime buildStartDate;

    @Column(name = "build_completion_date")
    private ZonedDateTime buildCompletionDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "repository_type")
    private RepositoryType repositoryType;

    @Column(name = "repository_name")
    private String repositoryName;

    @Column(name = "commit_hash")
    private String commitHash;

    // The trigger commit identifies at most one repository. A recovered solution build needs both reported revisions.
    @JsonIgnore
    @Nullable
    @Column(name = "reported_solution_commit_hash")
    private String reportedSolutionCommitHash;

    @JsonIgnore
    @Nullable
    @Column(name = "reported_tests_commit_hash")
    private String reportedTestsCommitHash;

    @Column(name = "retry_count")
    private int retryCount;

    @Column(name = "priority")
    private int priority;

    @Enumerated(EnumType.STRING)
    @Column(name = "triggered_by_push_to")
    private RepositoryType triggeredByPushTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "build_job_result")
    private BuildStatus buildStatus;

    @Column(name = "docker_image")
    private String dockerImage;

    /**
     * Whether the build this job ran failed (e.g. no test results although tests were expected, or a compile-only script
     * exited non-zero); the status only records how the job executed. Kept per job because overlapping builds of one
     * commit share the submission, whose build-failed flag a build group derives from its jobs when it finalizes.
     */
    @Column(name = "build_failed")
    private boolean buildFailed;

    /**
     * Whether the build script of this job exited cleanly and reported no failed test. Neither the status nor the merged
     * feedback records it, since feedback of a test case the exercise does not know yet is dropped; a multi-container
     * solution build completes a test case synchronization only if every job of its group ran clean.
     */
    @Column(name = "clean_run")
    private boolean cleanRun;

    public BuildJob() {
    }

    public BuildJob(BuildJobQueueItem queueItem, BuildStatus buildStatus, Result result) {
        this(queueItem, buildStatus, result, false);
    }

    public BuildJob(BuildJobQueueItem queueItem, BuildStatus buildStatus, Result result, boolean buildFailed) {
        this.buildFailed = buildFailed;
        this.buildJobId = queueItem.id();
        this.name = queueItem.name();
        this.exerciseId = queueItem.exerciseId();
        this.courseId = queueItem.courseId();
        this.participationId = queueItem.participationId();
        this.result = result;
        this.buildAgentAddress = queueItem.buildAgent().memberAddress();
        String agentDisplayName = StringUtils.defaultIfBlank(queueItem.buildAgent().displayName(), queueItem.buildAgent().name());
        if (agentDisplayName != null && agentDisplayName.codePointCount(0, agentDisplayName.length()) > 255) {
            agentDisplayName = agentDisplayName.substring(0, agentDisplayName.offsetByCodePoints(0, 255));
        }
        this.buildAgentDisplayName = agentDisplayName;
        this.buildSubmissionDate = queueItem.jobTimingInfo().submissionDate();
        this.buildStartDate = queueItem.jobTimingInfo().buildStartDate();
        this.buildCompletionDate = queueItem.jobTimingInfo().buildCompletionDate();
        this.repositoryType = queueItem.repositoryInfo().repositoryType();
        this.repositoryName = queueItem.repositoryInfo().repositoryName();
        this.commitHash = queueItem.buildConfig().commitHashToBuild();
        this.retryCount = queueItem.retryCount();
        this.priority = queueItem.priority();
        this.triggeredByPushTo = queueItem.repositoryInfo().triggeredByPushTo();
        this.buildStatus = buildStatus;
        this.dockerImage = queueItem.buildConfig().dockerImage();
        this.buildGroupId = queueItem.buildGroup() != null ? queueItem.buildGroup().buildGroupId() : null;
    }

    public String getBuildJobId() {
        return buildJobId;
    }

    public boolean isBuildFailed() {
        return buildFailed;
    }

    public void setBuildFailed(boolean buildFailed) {
        this.buildFailed = buildFailed;
    }

    public boolean isCleanRun() {
        return cleanRun;
    }

    public void setCleanRun(boolean cleanRun) {
        this.cleanRun = cleanRun;
    }

    public void setBuildJobId(String buildJobId) {
        this.buildJobId = buildJobId;
    }

    public String getBuildGroupId() {
        return buildGroupId;
    }

    public void setBuildGroupId(String buildGroupId) {
        this.buildGroupId = buildGroupId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Long getExerciseId() {
        return exerciseId;
    }

    public void setExerciseId(Long exerciseId) {
        this.exerciseId = exerciseId;
    }

    public Long getCourseId() {
        return courseId;
    }

    public void setCourseId(Long courseId) {
        this.courseId = courseId;
    }

    public Long getParticipationId() {
        return participationId;
    }

    public void setParticipationId(Long participationId) {
        this.participationId = participationId;
    }

    public Result getResult() {
        return result;
    }

    public void setResult(Result result) {
        this.result = result;
    }

    public String getBuildAgentAddress() {
        return buildAgentAddress;
    }

    public void setBuildAgentAddress(String buildAgentAddress) {
        this.buildAgentAddress = buildAgentAddress;
    }

    @Nullable
    public String getBuildAgentDisplayName() {
        return buildAgentDisplayName;
    }

    public ZonedDateTime getBuildSubmissionDate() {
        return buildSubmissionDate;
    }

    public void setBuildSubmissionDate(ZonedDateTime buildSubmissionDate) {
        this.buildSubmissionDate = buildSubmissionDate;
    }

    public ZonedDateTime getBuildStartDate() {
        return buildStartDate;
    }

    public void setBuildStartDate(ZonedDateTime buildStartDate) {
        this.buildStartDate = buildStartDate;
    }

    public ZonedDateTime getBuildCompletionDate() {
        return buildCompletionDate;
    }

    public void setBuildCompletionDate(ZonedDateTime buildCompletionDate) {
        this.buildCompletionDate = buildCompletionDate;
    }

    public RepositoryType getRepositoryType() {
        return repositoryType;
    }

    public void setRepositoryType(RepositoryType repositoryType) {
        this.repositoryType = repositoryType;
    }

    public String getRepositoryName() {
        return repositoryName;
    }

    public void setRepositoryName(String repositoryName) {
        this.repositoryName = repositoryName;
    }

    public String getCommitHash() {
        return commitHash;
    }

    public void setCommitHash(String commitHash) {
        this.commitHash = commitHash;
    }

    @Nullable
    public String getReportedSolutionCommitHash() {
        return reportedSolutionCommitHash;
    }

    @Nullable
    public String getReportedTestsCommitHash() {
        return reportedTestsCommitHash;
    }

    public void setReportedRevisions(@Nullable String solutionCommitHash, @Nullable String testsCommitHash) {
        // Never truncate an invalid agent report to a potentially valid revision, or let it prevent saving the job.
        this.reportedSolutionCommitHash = solutionCommitHash != null && solutionCommitHash.length() <= 64 ? solutionCommitHash : null;
        this.reportedTestsCommitHash = testsCommitHash != null && testsCommitHash.length() <= 64 ? testsCommitHash : null;
    }

    public int getRetryCount() {
        return retryCount;
    }

    public void setRetryCount(int retryCount) {
        this.retryCount = retryCount;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int priority) {
        this.priority = priority;
    }

    public RepositoryType getTriggeredByPushTo() {
        return triggeredByPushTo;
    }

    public void setTriggeredByPushTo(RepositoryType triggeredByPushTo) {
        this.triggeredByPushTo = triggeredByPushTo;
    }

    public BuildStatus getBuildStatus() {
        return buildStatus;
    }

    public void setBuildStatus(BuildStatus buildStatus) {
        this.buildStatus = buildStatus;
    }

    public String getDockerImage() {
        return dockerImage;
    }

    public void setDockerImage(String dockerImage) {
        this.dockerImage = dockerImage;
    }

    @Override
    public String toString() {
        return "BuildJob{" + "buildJobId='" + buildJobId + "'" + ", name='" + name + "'" + ", exerciseId=" + exerciseId + ", courseId=" + courseId + ", participationId="
                + participationId + ", buildAgentAddress='" + buildAgentAddress + "'" + ", buildStartDate=" + buildStartDate + ", buildCompletionDate=" + buildCompletionDate
                + ", repositoryType=" + repositoryType + ", repositoryName='" + repositoryName + "'" + ", commitHash='" + commitHash + "'" + ", retryCount=" + retryCount
                + ", priority=" + priority + ", triggeredByPushTo=" + triggeredByPushTo + ", buildStatus=" + buildStatus + ", dockerImage='" + dockerImage + "'" + "}";
    }
}
