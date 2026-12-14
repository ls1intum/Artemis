package de.tum.cit.aet.artemis.programming.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;

/**
 * A token for students that can be used to authenticate when using git via HTTPS to access the repository of a programming exercise participation.
 */
@Entity
@Table(name = "student_git_token", uniqueConstraints = { @UniqueConstraint(columnNames = { "user_id", "participation_id" }) })
public class StudentGitToken extends DomainObject {

    @ManyToOne
    @JoinColumn(nullable = false)
    @Parent
    private User user;

    @ManyToOne
    @JoinColumn(nullable = false)
    @Parent
    private Participation participation;

    @Column(name = "token", length = 50)
    private String token;

    public void setUser(User user) {
        this.user = user;
    }

    public User getUser() {
        return user;
    }

    public void setParticipation(Participation participation) {
        this.participation = participation;
    }

    public Participation getParticipation() {
        return participation;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }
}
