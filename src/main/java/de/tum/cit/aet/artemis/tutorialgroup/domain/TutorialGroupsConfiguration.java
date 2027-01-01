package de.tum.cit.aet.artemis.tutorialgroup.domain;

import java.util.HashSet;
import java.util.Set;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;
import de.tum.cit.aet.artemis.course.domain.Course;

@Entity
@Table(name = "tutorial_groups_configuration")
public class TutorialGroupsConfiguration extends DomainObject {

    /**
     * The course this configuration belongs to. The key lives here rather than on the course: the course carries no
     * association to its configuration, so loading a course can never pull this row in, and the configuration cannot
     * outlive the course. Read the configuration through {@code TutorialGroupsConfigurationRepository} where it is needed.
     */
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id", nullable = false, unique = true)
    @Parent
    private Course course;

    /**
     * Note: String to prevent Hibernate from converting it to UTC
     */
    @Column(name = "tutorial_period_start_inclusive")
    @Nullable
    private String tutorialPeriodStartInclusive;

    /**
     * Note: String to prevent Hibernate from converting it to UTC
     */
    @Column(name = "tutorial_period_end_inclusive")
    @Nullable
    private String tutorialPeriodEndInclusive;

    /**
     * If true, tutorial groups channel will be created for each tutorial group. If false, they will not be created.
     */
    @Column(name = "use_tutorial_group_channels", nullable = false)
    private boolean useTutorialGroupChannels;

    /**
     * If true, the created tutorial group channels will be public. If false, they will be private.
     */
    @Column(name = "use_public_tutorial_group_channels", nullable = false)
    private boolean usePublicTutorialGroupChannels;

    @OneToMany(mappedBy = "tutorialGroupsConfiguration", fetch = FetchType.LAZY, cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<TutorialGroupFreePeriod> tutorialGroupFreePeriods = new HashSet<>();

    public Course getCourse() {
        return course;
    }

    public void setCourse(Course course) {
        this.course = course;
    }

    /**
     * Gets the start date time of the tutorial period of the course in ISO 8601 format
     *
     * @return the start date time of the tutorial period of the course
     */
    public String getTutorialPeriodStartInclusive() {
        return tutorialPeriodStartInclusive;
    }

    /**
     * Set the start date time of the tutorial period. The parameter must be a valid ISO 8601 date string.
     *
     * @param tutorialPeriodStartInclusive the start date of the tutorial period of the course
     */
    public void setTutorialPeriodStartInclusive(String tutorialPeriodStartInclusive) {
        this.tutorialPeriodStartInclusive = tutorialPeriodStartInclusive;
    }

    /**
     * Gets the end date time of the tutorial period of the course in ISO 8601 format
     *
     * @return the end date time of the tutorial period of the course
     */
    public String getTutorialPeriodEndInclusive() {
        return tutorialPeriodEndInclusive;
    }

    /**
     * Set the end date time of the tutorial period. The parameter must be a valid ISO 8601 date string.
     *
     * @param tutorialPeriodEndInclusive the end date of the tutorial period of the course
     */
    public void setTutorialPeriodEndInclusive(String tutorialPeriodEndInclusive) {
        this.tutorialPeriodEndInclusive = tutorialPeriodEndInclusive;
    }

    public Set<TutorialGroupFreePeriod> getTutorialGroupFreePeriods() {
        return tutorialGroupFreePeriods;
    }

    public void setTutorialGroupFreePeriods(Set<TutorialGroupFreePeriod> tutorialGroupFreePeriods) {
        this.tutorialGroupFreePeriods = tutorialGroupFreePeriods;
    }

    public boolean getUseTutorialGroupChannels() {
        return useTutorialGroupChannels;
    }

    public void setUseTutorialGroupChannels(boolean useTutorialGroupChannels) {
        this.useTutorialGroupChannels = useTutorialGroupChannels;
    }

    public boolean getUsePublicTutorialGroupChannels() {
        return usePublicTutorialGroupChannels;
    }

    public void setUsePublicTutorialGroupChannels(boolean tutorialGroupChannelsPublic) {
        this.usePublicTutorialGroupChannels = tutorialGroupChannelsPublic;
    }
}
