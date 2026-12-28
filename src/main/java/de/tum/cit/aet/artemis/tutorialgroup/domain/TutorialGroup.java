package de.tum.cit.aet.artemis.tutorialgroup.domain;

import java.util.HashSet;
import java.util.Set;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.NonNull;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.dto.ChannelDTO;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.tutorialgroup.util.TutorialGroupAttendance;

@Entity
@Table(name = "tutorial_group")
public class TutorialGroup extends DomainObject {

    @ManyToOne
    @JoinColumn(name = "course_id", nullable = false)
    @Parent
    private Course course;

    @Column(name = "title")
    @Size(min = 1, max = 19)
    @NonNull
    private String title;

    @Column(name = "additional_information")
    private String additionalInformation;

    @Column(name = "capacity")
    @Min(1)
    private Integer capacity;

    @Column(name = "is_online")
    @NonNull
    private Boolean isOnline = false;

    @Column(name = "campus")
    @Size(min = 1, max = 256)
    private String campus;

    /**
     * The language of the tutorial group
     * Defined as a string to allow more languages than english and german
     */
    @Column(name = "language")
    @Size(min = 1, max = 256)
    private String language;

    @ManyToOne
    @JoinColumn(name = "teaching_assistant_id")
    private User teachingAssistant;

    @OneToMany(mappedBy = "tutorialGroup", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<TutorialGroupRegistration> registrations = new HashSet<>();
    // ==== Transient fields ====

    /**
     * This transient field is set to true if the user who requested the entity is registered for this tutorial group
     */
    @Transient
    private Boolean isUserRegistered;

    /**
     * This transient field is set to true if the user who requested the entity is the teaching assistant of this tutorial group
     */
    @Transient
    private Boolean isUserTutor;

    /**
     * This transient fields is set to the number of registered students for this tutorial group
     */
    @Transient
    private Integer numberOfRegisteredUsers;

    /**
     * This transient field is set to true when the group has reached its capacity. Unlike the exact registration count
     * it stays visible to students, so they can filter the overview for groups that still have free spots.
     */
    @Transient
    private Boolean capacityReached;

    /**
     * This transient fields is set to the name of the teaching assistant of this tutorial group
     */
    @Transient
    private String teachingAssistantName;

    /**
     * This transient fields is set to the name of the teaching assistant of this tutorial group
     */
    @Transient
    private Long teachingAssistantId;

    /**
     * This transient fields is set to the name of the teaching assistant of this tutorial group
     */
    @Transient
    private String teachingAssistantImageUrl;

    /**
     * This transient fields is set to the course title to which this tutorial group belongs
     */
    @Transient
    private String courseTitle;

    /**
     * This transient field is set to the next session of this tutorial group
     */
    @Transient
    private TutorialGroupSession nextSession;

    /**
     * This transient field is set to the dto of the channel of this tutorial group
     */
    @Transient
    private ChannelDTO channel;

    /**
     * This field represents the average attendance of this tutorial group, not rounded
     * <p>
     * For more information on how this is calculated check out {@link TutorialGroupAttendance}
     */
    @Transient
    private Double averageAttendance;

    @OneToOne(mappedBy = "tutorialGroup", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private TutorialGroupSchedule tutorialGroupSchedule;

    @OneToMany(mappedBy = "tutorialGroup", cascade = CascadeType.REMOVE, orphanRemoval = true, fetch = FetchType.LAZY)
    private Set<TutorialGroupSession> tutorialGroupSessions = new HashSet<>();

    @OneToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "tutorial_group_channel_id")
    private Channel tutorialGroupChannel;

    public TutorialGroupSchedule getTutorialGroupSchedule() {
        return tutorialGroupSchedule;
    }

    public void setTutorialGroupSchedule(TutorialGroupSchedule tutorialGroupSchedule) {
        this.tutorialGroupSchedule = tutorialGroupSchedule;
    }

    public Set<TutorialGroupSession> getTutorialGroupSessions() {
        return tutorialGroupSessions;
    }

    public void setTutorialGroupSessions(Set<TutorialGroupSession> tutorialGroupSessions) {
        this.tutorialGroupSessions = tutorialGroupSessions;
    }

    public TutorialGroup() {
        // Empty constructor needed for Hibernate.
    }

    public TutorialGroup(Course course, String title) {
        this.course = course;
        this.title = title;
    }

    public TutorialGroup(Course course, String title, String additionalInformation, Integer capacity, Boolean isOnline, String campus, String language, User teachingAssistant,
            Set<TutorialGroupRegistration> registrations) {
        this.course = course;
        this.title = title;
        this.additionalInformation = additionalInformation;
        this.capacity = capacity;
        this.isOnline = isOnline;
        this.campus = campus;
        this.language = language;
        this.teachingAssistant = teachingAssistant;
        this.registrations = registrations;
    }

    public Course getCourse() {
        return course;
    }

    public void setCourse(Course course) {
        this.course = course;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getAdditionalInformation() {
        return additionalInformation;
    }

    public void setAdditionalInformation(String additionalInformation) {
        this.additionalInformation = additionalInformation;
    }

    public Integer getCapacity() {
        return capacity;
    }

    public void setCapacity(Integer capacity) {
        this.capacity = capacity;
    }

    public Boolean getIsOnline() {
        return isOnline;
    }

    public void setIsOnline(Boolean online) {
        isOnline = online;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public User getTeachingAssistant() {
        return teachingAssistant;
    }

    public void setTeachingAssistant(User teachingAssistant) {
        this.teachingAssistant = teachingAssistant;
    }

    public Set<TutorialGroupRegistration> getRegistrations() {
        return registrations;
    }

    public void setRegistrations(Set<TutorialGroupRegistration> registrations) {
        this.registrations = registrations;
    }

    public String getCampus() {
        return campus;
    }

    public void setCampus(String campus) {
        this.campus = campus;
    }

    public Boolean getIsUserRegistered() {
        return isUserRegistered;
    }

    public void setIsUserRegistered(Boolean userRegistered) {
        isUserRegistered = userRegistered;
    }

    public Boolean getIsUserTutor() {
        return isUserTutor;
    }

    public void setIsUserTutor(Boolean userTutor) {
        isUserTutor = userTutor;
    }

    public Integer getNumberOfRegisteredUsers() {
        return numberOfRegisteredUsers;
    }

    public void setNumberOfRegisteredUsers(Integer numberOfRegisteredUsers) {
        this.numberOfRegisteredUsers = numberOfRegisteredUsers;
    }

    public Boolean getCapacityReached() {
        return capacityReached;
    }

    public void setCapacityReached(Boolean capacityReached) {
        this.capacityReached = capacityReached;
    }

    public String getTeachingAssistantName() {
        return teachingAssistantName;
    }

    public Long getTeachingAssistantId() {
        return teachingAssistantId;
    }

    public String getTeachingAssistantImageUrl() {
        return teachingAssistantImageUrl;
    }

    public void setTeachingAssistantName(String teachingAssistantName) {
        this.teachingAssistantName = teachingAssistantName;
    }

    public void setTeachingAssistantId(Long teachingAssistantId) {
        this.teachingAssistantId = teachingAssistantId;
    }

    public void setTeachingAssistantImageUrl(String teachingAssistantImageUrl) {
        this.teachingAssistantImageUrl = teachingAssistantImageUrl;
    }

    public String getCourseTitle() {
        return courseTitle;
    }

    public void setCourseTitle(String courseTitle) {
        this.courseTitle = courseTitle;
    }

    public TutorialGroupSession getNextSession() {
        return nextSession;
    }

    public void setNextSession(TutorialGroupSession nextSession) {
        this.nextSession = nextSession;
    }

    public Channel getTutorialGroupChannel() {
        return tutorialGroupChannel;
    }

    public void setTutorialGroupChannel(Channel tutorialGroupChannel) {
        this.tutorialGroupChannel = tutorialGroupChannel;
    }

    public ChannelDTO getChannel() {
        return channel;
    }

    public void setChannel(ChannelDTO channel) {
        this.channel = channel;
    }

    public Double getAverageAttendance() {
        return averageAttendance;
    }

    public void setAverageAttendance(Double averageAttendance) {
        this.averageAttendance = averageAttendance;
    }

    /**
     * Hides privacy sensitive information.
     * <p>
     * Both the entity references and the flattened transient fields populated by
     * {@code TutorialGroupService.setTransientPropertiesForUser} must be cleared so privacy is
     * preserved regardless of which projection a caller serializes.
     */
    public void hidePrivacySensitiveInformation() {
        this.setRegistrations(null);
        this.setTeachingAssistant(null);
        this.setCourse(null);
        this.setNumberOfRegisteredUsers(null);
        this.setTeachingAssistantName(null);
        this.setTeachingAssistantId(null);
        this.setTeachingAssistantImageUrl(null);
        this.setCourseTitle(null);
        // capacityReached stays: it is an aggregate (full or not), not the exact registration count, and students filter on it.
    }

}
