package de.tum.cit.aet.artemis.programming.domain;

import java.time.ZonedDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

/**
 * A public SSH key of a user.
 */
@Entity
@Table(name = "user_public_ssh_key")
public class UserSshPublicKey extends DomainObject {

    /**
     * The longest public key line, in characters, that the column {@code public_key} holds.
     */
    public static final int MAX_PUBLIC_KEY_LENGTH = 1000;

    /**
     * The user who is owner of the public key
     */
    @NonNull
    @Column(name = "user_id")
    @Parent
    private long userId;

    /**
     * The label of the SSH key shwon in the UI
     */
    @Size(max = 50)
    @Column(name = "label", length = 50)
    private String label;

    /**
     * The actual full public ssh key of a user used to authenticate git clone and git push operations if available
     */
    @NonNull
    @Column(name = "public_key", length = MAX_PUBLIC_KEY_LENGTH)
    private String publicKey;

    /**
     * A hash of the public ssh key for fast comparison in the database (with an index)
     */
    @Size(max = 100)
    @Column(name = "key_hash")
    private String keyHash;

    /**
     * The creation date of the public SSH key
     */
    @Column(name = "creation_date")
    private ZonedDateTime creationDate = null;

    /**
     * The last used date of the public SSH key
     */
    @Nullable
    @Column(name = "last_used_date")
    private ZonedDateTime lastUsedDate = null;

    /**
     * The expiry date of the public SSH key
     */
    @Nullable
    @Column(name = "expiry_date")
    private ZonedDateTime expiryDate = null;

    public long getUserId() {
        return userId;
    }

    public void setUserId(long userId) {
        this.userId = userId;
    }

    public @Size(max = 50) String getLabel() {
        return label;
    }

    public void setLabel(@Size(max = 50) String label) {
        this.label = label;
    }

    public String getPublicKey() {
        return publicKey;
    }

    public void setPublicKey(String publicKey) {
        this.publicKey = publicKey;
    }

    @Nullable
    public @Size(max = 100) String getKeyHash() {
        return keyHash;
    }

    public void setKeyHash(@Nullable @Size(max = 100) String keyHash) {
        this.keyHash = keyHash;
    }

    public ZonedDateTime getCreationDate() {
        return creationDate;
    }

    public void setCreationDate(ZonedDateTime creationDate) {
        this.creationDate = creationDate;
    }

    @Nullable
    public ZonedDateTime getLastUsedDate() {
        return lastUsedDate;
    }

    public void setLastUsedDate(@Nullable ZonedDateTime lastUsedDate) {
        this.lastUsedDate = lastUsedDate;
    }

    @Nullable
    public ZonedDateTime getExpiryDate() {
        return expiryDate;
    }

    public void setExpiryDate(@Nullable ZonedDateTime expiryDate) {
        this.expiryDate = expiryDate;
    }
}
