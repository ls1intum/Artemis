package de.tum.cit.aet.artemis.account.domain;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.domain.Parent;

/**
 * One login of a user. The signed token of the login names this row, so that ending the row ends every token of the login, including those that silent rotation created.
 */
@Entity
@Table(name = "user_session")
public class UserSession implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // New logins get an opaque ID that cannot be reassigned by resetting a database sequence.
    // Renewals of a pre-upgrade token instead share the digest of that token.
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(length = 64)
    private String id;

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

    /** The browser or app in which the user logged in, for example "Mozilla Firefox, Windows". Null if it was not recognised. */
    @Nullable
    @Column(name = "client_name", length = 100)
    private String clientName;

    public UserSession() {
        // needed by Hibernate
    }

    public UserSession(long userId, Instant createdAt, Instant expiresAt, @Nullable String clientName) {
        this.userId = userId;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.clientName = clientName;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    @Nullable
    public String getClientName() {
        return clientName;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public Instant getEndedAt() {
        return endedAt;
    }
}
