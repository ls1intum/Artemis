package de.tum.cit.aet.artemis.localvc.domain;

import java.time.LocalDate;
import java.time.ZonedDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import de.tum.cit.aet.artemis.core.domain.AggregateRoot;
import de.tum.cit.aet.artemis.core.domain.DomainObject;

/** A durable position in one of the five ordered inventories of LocalVC repositories. */
@Entity
@Table(name = "repository_archive_cursor")
@AggregateRoot("Maintenance progress belongs to the installation and outlives the repositories it has examined.")
public class RepositoryArchiveCursor extends DomainObject {

    public enum Source {
        STUDENT, TEMPLATE, SOLUTION, TESTS, AUXILIARY
    }

    @Column(nullable = false, unique = true, length = 16)
    @Enumerated(EnumType.STRING)
    private Source source;

    @Column(name = "after_id", nullable = false)
    private long afterId;

    @Column(name = "last_visited")
    private ZonedDateTime lastVisited;

    @Column(name = "completed_window")
    private LocalDate completedWindow;

    @Version
    private long version;

    protected RepositoryArchiveCursor() {
    }

    public RepositoryArchiveCursor(Source source) {
        this.source = source;
    }

    public Source getSource() {
        return source;
    }

    public long getAfterId() {
        return afterId;
    }

    public ZonedDateTime getLastVisited() {
        return lastVisited;
    }

    public LocalDate getCompletedWindow() {
        return completedWindow;
    }

    public void checkpoint(long afterId, ZonedDateTime now) {
        this.afterId = afterId;
        this.lastVisited = now;
    }

    public void complete(LocalDate window, ZonedDateTime now) {
        checkpoint(0, now);
        this.completedWindow = window;
    }
}
