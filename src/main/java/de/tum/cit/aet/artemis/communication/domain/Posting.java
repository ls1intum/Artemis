package de.tum.cit.aet.artemis.communication.domain;

import java.time.ZonedDateTime;
import java.util.Set;

import jakarta.persistence.Column;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Transient;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.CreatedDate;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.course.domain.Course;

/**
 * Base class for messages {@link Post} and answer messages {@link AnswerPost} in the communication system.
 */
@MappedSuperclass
public abstract class Posting extends DomainObject {

    @ManyToOne
    @JoinColumn(nullable = false)
    private User author;

    @CreatedDate
    @Column(name = "creation_date", updatable = false)
    private ZonedDateTime creationDate = ZonedDateTime.now();

    /**
     * Holds the time when the content of this posting has been updated the last time, or null if the content has never been updated.
     */
    @Column(name = "updated_date")
    private ZonedDateTime updatedDate = null;

    // Note: this number should be the same as in posting-create-edit.directive.ts
    @Size(max = 5000)
    @Column(name = "content", length = 5000)
    private String content;

    @Transient
    private UserRole authorRoleTransient;

    public User getAuthor() {
        return author;
    }

    public void setAuthor(User author) {
        this.author = author;
    }

    public ZonedDateTime getCreationDate() {
        return creationDate;
    }

    public ZonedDateTime getUpdatedDate() {
        return updatedDate;
    }

    public void setUpdatedDate(ZonedDateTime updatedDate) {
        this.updatedDate = updatedDate;
    }

    public void setCreationDate(ZonedDateTime creationDate) {
        this.creationDate = creationDate;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public UserRole getAuthorRole() {
        return authorRoleTransient;
    }

    public void setAuthorRole(UserRole authorRole) {
        this.authorRoleTransient = authorRole;
    }

    public abstract Set<Reaction> getReactions();

    public abstract void setReactions(Set<Reaction> reactions);

    public void addReaction(Reaction reaction) {
        getReactions().add(reaction);
    }

    public void removeReaction(Reaction reaction) {
        getReactions().remove(reaction);
    }

    @Transient
    @Nullable
    public abstract Course getCoursePostingBelongsTo();

    public abstract Conversation getConversation();
}
