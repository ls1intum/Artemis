package de.tum.cit.aet.artemis.lecture.domain;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorColumn;
import jakarta.persistence.DiscriminatorType;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import org.hibernate.annotations.ConcreteProxy;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

@Entity
@Table(name = "lecture_unit")
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "discriminator", discriminatorType = DiscriminatorType.STRING)
@DiscriminatorValue("L")
@ConcreteProxy
public abstract class LectureUnit extends DomainObject implements LearningObject {

    /** Creation is known for new content; older undated content deliberately stays unknown. */
    @Column(name = "created_date")
    private ZonedDateTime createdDate;

    @Column(name = "name")
    protected String name;

    @Column(name = "release_date")
    protected ZonedDateTime releaseDate;

    // Only the explicit announcement endpoint can publish a date. An ordinary edit or import must not opt in.
    @Column(name = "announce_release_date", nullable = false, updatable = false, insertable = false)
    private boolean announceReleaseDate;

    // internal order field, NOT exposed in public API
    @Column(name = "lecture_unit_order", nullable = false)
    private int lectureUnitOrder;   // package-private, no getter/setter

    /**
     * IMPORTANT: Must only be used by Lecture to set the order of its lecture units
     */
    void setLectureUnitOrder(int order) {
        this.lectureUnitOrder = order;
    }

    @ManyToOne(optional = false)
    @JoinColumn(name = "lecture_id", nullable = false)
    @Parent
    private Lecture lecture;

    @OneToMany(mappedBy = "lectureUnit", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    protected Set<CompetencyLectureUnitLink> competencyLinks = new HashSet<>();

    @OneToMany(mappedBy = "lectureUnit", fetch = FetchType.LAZY, cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<LectureUnitCompletion> completedUsers = new HashSet<>();

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name != null ? name.strip() : null;
    }

    public Lecture getLecture() {
        return lecture;
    }

    public void setLecture(Lecture lecture) {
        this.lecture = lecture;
    }

    public ZonedDateTime getReleaseDate() {
        return releaseDate;
    }

    public void setReleaseDate(ZonedDateTime releaseDate) {
        this.releaseDate = releaseDate;
    }

    @Override
    public Set<CompetencyLectureUnitLink> getCompetencyLinks() {
        return competencyLinks;
    }

    public void setCompetencyLinks(Set<CompetencyLectureUnitLink> competencyLinks) {
        this.competencyLinks = competencyLinks;
    }

    // NOTE: we explicitly do not add LectureTranscription here to avoid Hibernate issues because of its OneToOne relationship which is EAGER and cannot be set to LAZY

    public Set<LectureUnitCompletion> getCompletedUsers() {
        return completedUsers;
    }

    public void setCompletedUsers(Set<LectureUnitCompletion> completedUsers) {
        this.completedUsers = completedUsers;
    }

    /**
     * Checks if the lecture unit is visible to the students.
     * A lecture unit is visible to the students if the release date is null or in the past.
     *
     * @return true if the lecture unit is visible to the students, false otherwise
     */
    public boolean isVisibleToStudents() {
        if (releaseDate == null) {
            return true;
        }
        return releaseDate.isBefore(ZonedDateTime.now());
    }

    public boolean isCompletedFor(User user) {
        return getCompletedUsers().stream().map(LectureUnitCompletion::getUser).anyMatch(user1 -> user1.getId().equals(user.getId()));
    }

    @Override
    public Optional<ZonedDateTime> getCompletionDate(User user) {
        return getCompletedUsers().stream().filter(completion -> completion.getUser().getId().equals(user.getId())).map(LectureUnitCompletion::getCompletedAt).findFirst();
    }

    @PrePersist
    @PreUpdate
    private void updateLectureUnitOrder() {
        if (getId() == null && createdDate == null) {
            createdDate = ZonedDateTime.now(ZoneOffset.UTC);
        }
        if (lecture == null) {
            return; // should not really happen due to nullable=false, but safe
        }
        lecture.updateLectureUnitOrder();
    }

    // Used to distinguish the type when used in a DTO, e.g., LectureUnitForLearningPathNodeDetailsDTO.
    public abstract String getType();

    @Override
    public String toString() {
        return "LectureUnit{" + "id=" + getId() + ", type=" + getType() + ", name='" + name + "'" + ", releaseDate=" + releaseDate + ", lectureUnitOrder=" + lectureUnitOrder + '}';
    }

    public ZonedDateTime getCreatedDate() {
        return createdDate;
    }

    public void setCreatedDate(ZonedDateTime createdDate) {
        this.createdDate = createdDate;
    }

}
