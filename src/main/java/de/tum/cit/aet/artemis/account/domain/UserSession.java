package de.tum.cit.aet.artemis.account.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

/**
 * One login of a user. The signed token of the login names this row, so that ending the row ends every token of the login, including those that silent rotation created.
 */
@Entity
@Table(name = "user_session")
public class UserSession extends DomainObject {

    @Column(name = "user_id", nullable = false)
    @Parent
    private long userId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * The latest moment a token of this session can be valid. It is fixed at the login, so rotating a token does not write to this row. The token carries its own, usually earlier,
     * expiration.
     */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** When the session was ended before it expired, for example by a logout. */
    @Nullable
    @Column(name = "ended_at")
    private Instant endedAt;

    public UserSession() {
        // needed by Hibernate
    }

    public UserSession(long userId, Instant createdAt, Instant expiresAt) {
        this.userId = userId;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    @Nullable
    public Instant getEndedAt() {
        return endedAt;
    }
}
