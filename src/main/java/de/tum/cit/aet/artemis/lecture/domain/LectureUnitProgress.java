package de.tum.cit.aet.artemis.lecture.domain;

import java.time.ZonedDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

/** One private recording summary per user and unit. Only the progress repository writes this row. */
@Entity
@Table(name = "lecture_unit_progress")
public class LectureUnitProgress extends DomainObject {

    @Parent
    @Column(name = "user_id", nullable = false)
    private long userId;

    @Parent
    @Column(name = "lecture_unit_id", nullable = false)
    private long lectureUnitId;

    @Column(name = "media_revision", nullable = false, length = 64)
    private String mediaRevision;

    @Column(name = "position_seconds", nullable = false)
    private double positionSeconds;

    @Column(name = "duration_seconds", nullable = false)
    private double durationSeconds;

    @Column(name = "cursor_version", nullable = false)
    private long cursorVersion;

    @Column(name = "coverage", nullable = false, length = 10800)
    private byte[] coverage;

    @Column(name = "updated_at", nullable = false)
    private ZonedDateTime updatedAt;
}
