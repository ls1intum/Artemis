package de.tum.cit.aet.artemis.core.dto;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.UserCourseRole;
import de.tum.cit.aet.artemis.core.util.ServedFileUrl;
import de.tum.cit.aet.artemis.course.domain.Course;

/**
 * A DTO representing a user with the minimal information allowed to be seen by other users in a course
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class UserPublicInfoDTO {

    @SuppressWarnings("PMD.ShortVariable")
    private Long id;

    // we need this to differentiate between users with the same name
    private String login;

    private String name;

    private String firstName;

    private String lastName;

    private String imageUrl;

    private Boolean isInstructor;

    private Boolean isEditor;

    private Boolean isTeachingAssistant;

    private Boolean isStudent;

    public UserPublicInfoDTO() {
        // Empty constructor needed for Jackson.
    }

    /** Builds a public profile from the roles and profile fields of one search result. */
    public UserPublicInfoDTO(MemberSearchDTO member) {
        this.id = member.id();
        this.login = member.login();
        this.firstName = member.firstName();
        this.lastName = member.lastName();
        this.name = User.displayName(firstName, lastName, login);
        this.imageUrl = ServedFileUrl.profilePicture(id, member.imageUrl());
        assignRoleProperties(member.roles(), this);
    }

    /**
     * Builds a public profile from the stored values of a user.
     *
     * @param id             the id of the user
     * @param login          the login of the user
     * @param firstName      the first name, may be null
     * @param lastName       the last name, may be null
     * @param storedImageUrl the stored profile picture reference, may be null
     */
    public UserPublicInfoDTO(long id, String login, @Nullable String firstName, @Nullable String lastName, @Nullable String storedImageUrl) {
        this.id = id;
        this.login = login;
        this.name = User.displayName(firstName, lastName, login);
        this.firstName = firstName;
        this.lastName = lastName;
        this.imageUrl = ServedFileUrl.profilePicture(id, storedImageUrl);
    }

    public UserPublicInfoDTO(User user) {
        this.id = user.getId();
        this.login = user.getLogin();
        this.name = user.getName();
        this.firstName = user.getFirstName();
        this.lastName = user.getLastName();
        this.imageUrl = user.getImageUrl();
    }

    /**
     * Assigns the transient fields isInstructor, isEditor, isTeachingAssistant and isStudent based on the given course and user
     *
     * @param course            the course to check the roles for
     * @param user              the user to check the roles for
     * @param userPublicInfoDTO the DTO to assign the roles to
     */
    public static void assignRoleProperties(Course course, User user, UserPublicInfoDTO userPublicInfoDTO) {
        Long courseId = course.getId();
        Set<CourseRole> roles = user.getCourseRoles().stream().filter(r -> courseId.equals(r.getCourse().getId())).map(UserCourseRole::getRole).collect(Collectors.toSet());
        assignRoleProperties(roles, userPublicInfoDTO);
    }

    /**
     * Assigns the role flags using the roles already resolved for one course.
     *
     * @param roles             the user's roles in the relevant course
     * @param userPublicInfoDTO the DTO to assign the roles to
     */
    public static void assignRoleProperties(Set<CourseRole> roles, UserPublicInfoDTO userPublicInfoDTO) {
        userPublicInfoDTO.setIsStudent(roles.contains(CourseRole.STUDENT));
        userPublicInfoDTO.setIsTeachingAssistant(roles.contains(CourseRole.TEACHING_ASSISTANT));
        userPublicInfoDTO.setIsEditor(roles.contains(CourseRole.EDITOR));
        userPublicInfoDTO.setIsInstructor(roles.contains(CourseRole.INSTRUCTOR));
    }

    @SuppressWarnings("PMD.ShortVariable")
    public Long getId() {
        return id;
    }

    @SuppressWarnings("PMD.ShortVariable")
    public void setId(Long id) {
        this.id = id;
    }

    public String getLogin() {
        return login;
    }

    public void setLogin(String login) {
        this.login = login;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public Boolean getIsInstructor() {
        return isInstructor;
    }

    public void setIsInstructor(Boolean instructor) {
        isInstructor = instructor;
    }

    public Boolean getIsEditor() {
        return isEditor;
    }

    public void setIsEditor(Boolean editor) {
        isEditor = editor;
    }

    public Boolean getIsTeachingAssistant() {
        return isTeachingAssistant;
    }

    public void setIsTeachingAssistant(Boolean teachingAssistant) {
        isTeachingAssistant = teachingAssistant;
    }

    public Boolean getIsStudent() {
        return isStudent;
    }

    public void setIsStudent(Boolean student) {
        isStudent = student;
    }

    @Override
    public boolean equals(Object object) {
        if (this == object) {
            return true;
        }
        if (!(object instanceof UserPublicInfoDTO that)) {
            return false;
        }
        return id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "UserPublicInfoDTO{" + "id=" + id + ", login='" + login + '\'' + ", name='" + name + '\'' + ", firstName='" + firstName + '\'' + ", lastName='" + lastName + '\''
                + ", imageUrl='" + imageUrl + '\'' + ", isInstructor=" + isInstructor + ", isEditor=" + isEditor + ", isTeachingAssistant=" + isTeachingAssistant + ", isStudent="
                + isStudent + '}';
    }
}
