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

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

/** An exercise's tests repository has no participation. Different pushes can return to the same revision. */
@Entity
@Table(name = "test_repository_push")
public class TestRepositoryPush extends DomainObject {

    /** HISTORICAL identifies a logged Git push without branch information. INFERRED identifies only a requested revision. */
    public enum Origin {
        GIT, EDITOR, SANDBOX, HYPERION, REVERT, HISTORICAL, INFERRED
    }

    @Parent
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "exercise_id", nullable = false)
    private ProgrammingExercise exercise;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id")
    private User actor;

    @Column(name = "accepted_at", nullable = false)
    private ZonedDateTime acceptedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "origin", nullable = false)
    private Origin origin;

    @Column(name = "branch")
    private String branch;

    @Column(name = "previous_sha")
    private String previousSha;

    @Column(name = "new_sha", nullable = false)
    private String newSha;

    public Origin getOrigin() {
        return origin;
    }

    public String getNewSha() {
        return newSha;
    }

    public ProgrammingExercise getExercise() {
        return exercise;
    }

    public TestRepositoryPush() {
        // Hibernate
    }

    public TestRepositoryPush(ProgrammingExercise exercise, @Nullable User actor, Origin origin, @Nullable String branch, @Nullable String previousSha, String newSha) {
        this.exercise = exercise;
        this.actor = actor;
        this.origin = origin;
        this.acceptedAt = ZonedDateTime.now(ZoneOffset.UTC);
        this.branch = branch;
        this.previousSha = previousSha;
        this.newSha = newSha;
    }
}
