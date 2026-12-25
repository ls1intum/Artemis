package de.tum.cit.aet.artemis.atlas.domain.competency;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import de.tum.cit.aet.artemis.core.domain.AggregateRoot;
import de.tum.cit.aet.artemis.core.domain.DomainObject;

/** Singleton high-water mark for the result scan, initialized by the database migration. */
@Entity
@AggregateRoot("The scheduling node shares one checkpoint across all courses and users.")
@Table(name = "competency_refresh_cursor")
public class CompetencyRefreshCursor extends DomainObject {

    @Column(name = "modified_at", nullable = false)
    private Instant modifiedAt;

    @Column(name = "last_result_id", nullable = false)
    private long lastResultId;

    public Instant getModifiedAt() {
        return modifiedAt;
    }

    public long getLastResultId() {
        return lastResultId;
    }
}
