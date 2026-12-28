package de.tum.cit.aet.artemis.atlas.domain.competency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;
import de.tum.cit.aet.artemis.course.domain.Course;

@Entity
@Table(name = "learning_path")
public class LearningPath extends DomainObject {

    /**
     * number in [0, 100] representing the progress in percentage
     */
    @Column(name = "progress")
    private int progress;

    /**
     * flag indicating if a student started the learning path
     */
    @Column(name = "started_by_student")
    private boolean startedByStudent = false;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    @Parent
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id", nullable = false)
    @Parent
    private Course course;

    public int getProgress() {
        return progress;
    }

    public void setProgress(int progress) {
        this.progress = progress;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public Course getCourse() {
        return course;
    }

    public void setCourse(Course course) {
        this.course = course;
    }

    public boolean isStartedByStudent() {
        return startedByStudent;
    }

    public void setStartedByStudent(boolean startedByStudent) {
        this.startedByStudent = startedByStudent;
    }

    @Override
    public String toString() {
        return "LearningPath{" + "id=" + getId() + ", user=" + user + ", course=" + course + ", startedByStudent=" + startedByStudent + "}";
    }
}
