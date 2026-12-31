package de.tum.cit.aet.artemis.core.dto;

import static de.tum.cit.aet.artemis.core.config.Constants.USERNAME_MAX_LENGTH;
import static de.tum.cit.aet.artemis.core.config.Constants.USERNAME_MIN_LENGTH;

import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.hibernate.Hibernate;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import de.tum.cit.aet.artemis.account.domain.Authority;
import de.tum.cit.aet.artemis.account.domain.Organization;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.dto.OrganizationDTO;
import de.tum.cit.aet.artemis.admin.dto.AuditingEntityDTO;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.domain.AiSelectionDecision;
import de.tum.cit.aet.artemis.core.domain.UserCourseRole;
import java.time.Instant;
import de.tum.cit.aet.artemis.core.util.ServedFileUrl;

/**
 * A DTO representing a user, with their authorities.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class UserDTO extends AuditingEntityDTO {

    private static final boolean DEFAULT_IS_LOGGED_IN_WITH_PASSKEY = false;

    private static final boolean DEFAULT_IS_SUPER_ADMIN_APPROVED = false;

    private Long id;

    @NotBlank
    @Pattern(regexp = Constants.LOGIN_REGEX)
    @Size(min = USERNAME_MIN_LENGTH, max = USERNAME_MAX_LENGTH)
    private String login;

    @Size(max = 101)
    private String name;

    @Size(max = 50)
    private String firstName;

    @Size(max = 50)
    private String lastName;

    @Email
    @Size(min = 5, max = 100)
    private String email;

    private String visibleRegistrationNumber;

    @Size(max = 256)
    private String imageUrl;

    private boolean activated = false;

    @Size(min = 2, max = 6)
    private String langKey;

    private boolean internal;

    /**
     * Marks accounts used only for testing/load-testing (e.g. QA or synthetic users). These are excluded from usage statistics.
     * The wire name is pinned so that it matches {@link StudentDTO#isTestUser()} used by the user CSV import.
     */
    @JsonProperty("isTestUser")
    private boolean isTestUser;

    private Set<String> authorities = new HashSet<>();

    private List<CourseAccessRightsDTO> courseRoles;

    private Set<OrganizationDTO> organizations;

    private ZonedDateTime vcsAccessTokenExpiryDate;

    /**
     * True if
     * <ul>
     * <li>No passkey has been registered for this user yet</li>
     * <li>and the passkey feature is enabled</li>
     * <li>and <code>artemis.user-management.passkey.ask-users-to-setup</code> is set to true</li>
     * </ul>
     */
    private boolean askToSetupPasskey = false;

    private ZonedDateTime selectedLLMUsageTimestamp;

    private AiSelectionDecision selectedLLMUsage;

    private boolean isLoggedInWithPasskey = DEFAULT_IS_LOGGED_IN_WITH_PASSKEY;

    private boolean isPasskeySuperAdminApproved = DEFAULT_IS_SUPER_ADMIN_APPROVED;

    public UserDTO() {
        // Empty constructor needed for Jackson.
    }

    /** The columns of an account without any association, selected by the queries for the user lists. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record AccountRowDTO(Long id, String login, String firstName, String lastName, String email, String registrationNumber, String imageUrl, boolean activated,
            String langKey, boolean internal, boolean isTestUser, String createdBy, Instant createdDate, String lastModifiedBy, Instant lastModifiedDate) {

        private static AccountRowDTO of(User user) {
            return new AccountRowDTO(user.getId(), user.getLogin(), user.getFirstName(), user.getLastName(), user.getEmail(), user.getRegistrationNumber(), user.getImageUrl(),
                    user.getActivated(), user.getLangKey(), user.isInternal(), user.isTestUser(), user.getCreatedBy(), user.getCreatedDate(), user.getLastModifiedBy(),
                    user.getLastModifiedDate());
        }
    }

    /**
     * Copies the values of an account except the registration number, which only few responses may contain, see {@link #ofWithRegistrationNumber(AccountRowDTO)}.
     *
     * @param account the account to show, without authorities, course roles and organizations
     */
    public UserDTO(AccountRowDTO account) {
        this.id = account.id();
        this.login = account.login();
        this.name = User.displayName(account.firstName(), account.lastName(), account.login());
        this.firstName = account.firstName();
        this.lastName = account.lastName();
        this.email = account.email();
        this.activated = account.activated();
        this.imageUrl = ServedFileUrl.profilePicture(account.id(), account.imageUrl());
        this.langKey = account.langKey();
        this.internal = account.internal();
        this.isTestUser = account.isTestUser();
        this.setCreatedBy(account.createdBy());
        this.setCreatedDate(account.createdDate());
        this.setLastModifiedBy(account.lastModifiedBy());
        this.setLastModifiedDate(account.lastModifiedDate());
    }

    /**
     * Copies the values of a user except the registration number, which only few responses may contain, see {@link #ofWithRegistrationNumber(User)}.
     *
     * @param user the user to show
     */
    public UserDTO(User user) {
        this(AccountRowDTO.of(user));
        Set<Authority> authorities = user.getAuthorities();
        if (authorities != null && Hibernate.isInitialized(authorities)) {
            this.authorities = authorities.stream().map(Authority::getName).collect(Collectors.toSet());
        }
        Set<UserCourseRole> userCourseRoles = user.getCourseRoles();
        // getCourseRoles() returns an unmodifiable wrapper, which is never a PersistentSet and would always report as
        // initialised, so ask the entity about the underlying collection instead.
        if (user.isCourseRolesLoaded()) {
            this.courseRoles = userCourseRoles.stream()
                    .collect(Collectors.groupingBy(ucr -> ucr.getCourse().getId(), Collectors.mapping(UserCourseRole::getRole, Collectors.toSet()))).entrySet().stream()
                    .map(e -> new CourseAccessRightsDTO(e.getKey(), e.getValue())).toList();
        }
        Set<Organization> organizations = user.getOrganizations();
        if (organizations != null && Hibernate.isInitialized(organizations)) {
            this.organizations = organizations.stream().map(OrganizationDTO::of).collect(Collectors.toSet());
        }
        // The AI preferences live in user_ai_preference, so they are set by the endpoints that actually surface them
        // rather than read off the user here.
    }

    /**
     * Only use this for the user's own account and for administrators.
     *
     * @param user the user to show
     * @return the values of the user including the registration number
     */
    public static UserDTO ofWithRegistrationNumber(User user) {
        UserDTO userDTO = new UserDTO(user);
        userDTO.visibleRegistrationNumber = user.getRegistrationNumber();
        return userDTO;
    }

    /**
     * Only use this for administrators.
     *
     * @param account the account to show
     * @return the values of the account including the registration number
     */
    public static UserDTO ofWithRegistrationNumber(AccountRowDTO account) {
        UserDTO userDTO = new UserDTO(account);
        userDTO.visibleRegistrationNumber = account.registrationNumber();
        return userDTO;
    }

    public Long getId() {
        return id;
    }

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

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getVisibleRegistrationNumber() {
        return visibleRegistrationNumber;
    }

    public void setVisibleRegistrationNumber(String visibleRegistrationNumber) {
        this.visibleRegistrationNumber = visibleRegistrationNumber;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public boolean isActivated() {
        return activated;
    }

    public void setActivated(boolean activated) {
        this.activated = activated;
    }

    public String getLangKey() {
        return langKey;
    }

    public void setLangKey(String langKey) {
        this.langKey = langKey;
    }

    public Set<String> getAuthorities() {
        return authorities;
    }

    public void setAuthorities(Set<String> authorities) {
        this.authorities = authorities;
    }

    public List<CourseAccessRightsDTO> getCourseRoles() {
        return courseRoles;
    }

    public void setCourseRoles(List<CourseAccessRightsDTO> courseRoles) {
        this.courseRoles = courseRoles;
    }

    public Set<OrganizationDTO> getOrganizations() {
        return organizations;
    }

    public void setOrganizations(Set<OrganizationDTO> organizations) {
        this.organizations = organizations;
    }

    public void setVcsAccessTokenExpiryDate(ZonedDateTime zoneDateTime) {
        this.vcsAccessTokenExpiryDate = zoneDateTime;
    }

    public ZonedDateTime getVcsAccessTokenExpiryDate() {
        return vcsAccessTokenExpiryDate;
    }

    public void setAskToSetupPasskey(boolean askToSetupPasskey) {
        this.askToSetupPasskey = askToSetupPasskey;
    }

    public boolean getAskToSetupPasskey() {
        return askToSetupPasskey;
    }

    public boolean isLoggedInWithPasskey() {
        return isLoggedInWithPasskey;
    }

    public void setLoggedInWithPasskey(boolean isLoggedInWithPasskey) {
        this.isLoggedInWithPasskey = isLoggedInWithPasskey;
    }

    public boolean isPasskeySuperAdminApproved() {
        return isPasskeySuperAdminApproved;
    }

    public void setPasskeySuperAdminApproved(boolean isPasskeySuperAdminApproved) {
        this.isPasskeySuperAdminApproved = isPasskeySuperAdminApproved;
    }

    public boolean isInternal() {
        return internal;
    }

    public void setInternal(boolean internal) {
        this.internal = internal;
    }

    public boolean isTestUser() {
        return isTestUser;
    }

    public void setTestUser(boolean isTestUser) {
        this.isTestUser = isTestUser;
    }

    public AiSelectionDecision getSelectedLLMUsage() {
        return selectedLLMUsage;
    }

    public void setSelectedLLMUsage(AiSelectionDecision selectedLLMUsage) {
        this.selectedLLMUsage = selectedLLMUsage;
    }

    public ZonedDateTime getSelectedLLMUsageTimestamp() {
        return selectedLLMUsageTimestamp;
    }

    public void setSelectedLLMUsageTimestamp(ZonedDateTime selectedLLMUsageTimestamp) {
        this.selectedLLMUsageTimestamp = selectedLLMUsageTimestamp;
    }

    @Override
    public String toString() {
        return "UserDTO{" + "login='" + login + '\'' + ", firstName='" + firstName + '\'' + ", lastName='" + lastName + '\'' + ", email='" + email + '\'' + ", imageUrl='"
                + imageUrl + '\'' + ", activated=" + activated + ", langKey='" + langKey + '\'' + ", createdBy=" + getCreatedBy() + ", createdDate=" + getCreatedDate()
                + ", lastModifiedBy='" + getLastModifiedBy() + '\'' + ", lastModifiedDate=" + getLastModifiedDate() + ", isLoggedInWithPasskey=" + isLoggedInWithPasskey
                + ", authorities=" + authorities + ", isPasskeySuperAdminApproved=" + isPasskeySuperAdminApproved + "}";
    }
}
