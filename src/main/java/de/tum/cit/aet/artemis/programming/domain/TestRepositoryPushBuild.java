package de.tum.cit.aet.artemis.programming.domain;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;
import de.tum.cit.aet.artemis.localci.domain.BuildJob;

/** One dispatch per LocalCI job, retained when the job or its submission expires. */
@Entity
@Table(name = "test_repository_push_build")
public class TestRepositoryPushBuild extends DomainObject {

    /** The source push and the submission created for this target. */
    public record TestPushBuildContext(long pushId, @Nullable Long submissionId) {
    }

    /** A saved job is not necessarily in the queue. An interrupted publish stays unconfirmed. */
    public enum Dispatch {
        REQUESTED, SUBMITTED, FAILED, SKIPPED
    }

    @Enumerated(EnumType.STRING)
    @Column(name = "dispatch")
    private Dispatch dispatch;

    @Parent
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "push_id", nullable = false)
    private TestRepositoryPush push;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "job_id")
    private BuildJob job;

    @Column(name = "submission_id")
    private Long submissionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "target", nullable = false)
    private RepositoryType target;

    // LocalCI increments the original job's retry counter after it has already created its successor.
    @Column(name = "attempt")
    private Integer attempt;

    @Column(name = "requested_tests_commit_hash", length = 40)
    private String requestedTestsCommitHash;

    // Only the container that received the tests repository can confirm its checkout.
    @Column(name = "checked_out_tests_commit_hash", length = 40)
    private String checkedOutTestsCommitHash;

    @Column(name = "requested_at", nullable = false)
    private ZonedDateTime requestedAt;

    public TestRepositoryPushBuild() {
        // Hibernate
    }

    public TestRepositoryPushBuild(TestRepositoryPush push, RepositoryType target, @Nullable Long submissionId, int attempt, @Nullable String requestedTestsCommitHash,
            @Nullable BuildJob job) {
        this.push = push;
        this.job = job;
        this.submissionId = submissionId;
        this.target = target;
        this.attempt = attempt;
        this.requestedTestsCommitHash = requestedTestsCommitHash;
        this.requestedAt = ZonedDateTime.now(ZoneOffset.UTC);
        this.dispatch = Dispatch.REQUESTED;
    }
}
