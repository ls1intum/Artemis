package de.tum.cit.aet.artemis.account.repository;

import static de.tum.cit.aet.artemis.account.repository.UserSpecs.distinct;
import static de.tum.cit.aet.artemis.account.repository.UserSpecs.getActivatedOrDeactivatedSpecification;
import static de.tum.cit.aet.artemis.account.repository.UserSpecs.getAllUsersWithoutCourseEnrollment;
import static de.tum.cit.aet.artemis.account.repository.UserSpecs.getAuthoritySpecification;
import static de.tum.cit.aet.artemis.account.repository.UserSpecs.getInternalOrExternalSpecification;
import static de.tum.cit.aet.artemis.account.repository.UserSpecs.getSearchTermSpecification;
import static de.tum.cit.aet.artemis.account.repository.UserSpecs.getWithOrWithoutRegistrationNumberSpecification;
import static de.tum.cit.aet.artemis.account.repository.UserSpecs.inCourseWithRole;
import static de.tum.cit.aet.artemis.account.repository.UserSpecs.notSoftDeleted;
import static de.tum.cit.aet.artemis.account.repository.UserSpecs.orderByColumn;
import static de.tum.cit.aet.artemis.account.repository.UserSpecs.searchByLoginNameEmailOrRegistrationNumber;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import de.tum.cit.aet.artemis.account.domain.Organization;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.domain.User_;
import de.tum.cit.aet.artemis.account.dto.LeaderboardStaffDTO;
import de.tum.cit.aet.artemis.assessment.dto.UserNameAndLoginDTO;
import de.tum.cit.aet.artemis.communication.domain.ConversationNotificationRecipientSummary;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.dto.CourseMemberCountsDTO;
import de.tum.cit.aet.artemis.core.dto.CourseRoleCountDTO;
import de.tum.cit.aet.artemis.core.dto.CourseViewerDTO;
import de.tum.cit.aet.artemis.core.dto.MemberSearchDTO;
import de.tum.cit.aet.artemis.core.dto.MemberSearchDTO.MemberRoleRowDTO;
import de.tum.cit.aet.artemis.core.dto.PagedSearchDTO;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.dto.UserCourseAccessDTO;
import de.tum.cit.aet.artemis.core.dto.UserDTO;
import de.tum.cit.aet.artemis.core.dto.UserRoleDTO;
import de.tum.cit.aet.artemis.core.dto.UserWithIdAndLoginDTO;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.UserPageableSearchDTO;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.util.StringUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.dto.StudentDTO;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationRecipientDTO;
import de.tum.cit.aet.artemis.notification.dto.NotificationSettingsUserDTO;
import de.tum.cit.aet.artemis.account.dto.UserContactDTO;
import de.tum.cit.aet.artemis.communication.dto.ResponsibleUserDTO;
import de.tum.cit.aet.artemis.core.dto.CourseAccessRightsDTO;
import de.tum.cit.aet.artemis.course.dto.CourseMemberDTO;

/**
 * Spring Data JPA repository for the User entity.<br>
 * <br>
 * <p>
 * <b>Legacy compatibility:</b> New lifecycle operations physically delete users and never create new soft-deleted rows.
 * Existing {@code deleted = false} filters must remain until installations have purged all tombstones created by older
 * releases. See https://github.com/ls1intum/Artemis/issues/13614.
 * </p>
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface UserRepository extends ArtemisJpaRepository<User, Long>, JpaSpecificationExecutor<User> {

    @Query("""
            SELECT DISTINCT user
            FROM User user
                LEFT JOIN FETCH user.authorities
            WHERE user.id = :userId
            """)
    Optional<User> findByIdForDeletion(@Param("userId") long userId);

    /**
     * Takes an account out of use before its deletion begins. A deactivated account is refused by every authentication
     * provider, so nothing new can be signed in with it while its rows are being removed.
     *
     * @param userId the account being deleted
     * @return how many accounts were deactivated
     */
    @Transactional // ok because of modifying query
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE User user
            SET user.activated = FALSE
            WHERE user.id = :userId
            """)
    int deactivateForDeletion(@Param("userId") long userId);

    @Transactional // ok because of delete
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            DELETE FROM jhi_user
            WHERE id = :userId
            """, nativeQuery = true)
    int deleteUserRow(@Param("userId") long userId);

    /**
     * The tombstones left by releases that soft-deleted accounts instead of removing them. They are purged once no
     * business-domain data points at them any more.
     *
     * @return the ids of the tombstones
     */
    @Query("""
            SELECT user.id
            FROM User user
            WHERE user.deleted = TRUE
            """)
    List<Long> findLegacyDeletedUserIds();

    String FILTER_INTERNAL = "INTERNAL";

    String FILTER_EXTERNAL = "EXTERNAL";

    String FILTER_ACTIVATED = "ACTIVATED";

    String FILTER_DEACTIVATED = "DEACTIVATED";

    String FILTER_WITH_REG_NO = "WITH_REG_NO";

    String FILTER_WITHOUT_REG_NO = "WITHOUT_REG_NO";

    /**
     * The user attributes the administration user list can be sorted by, i.e. the sortable columns of the user table.
     */
    Set<String> SORTABLE_USER_COLUMNS = Set.of("id", "login", "email", "registrationNumber", "firstName", "lastName", "langKey", "internal", "activated", "createdDate",
            "lastModifiedBy", "lastModifiedDate");

    Optional<User> findOneByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCaseAndIdNot(String email, Long id);

    Optional<User> findOneByLogin(String login);

    /**
     * Determines whether a user with the given login exists and, if so, whether that user is internal.
     * <p>
     * Only the {@code internal} flag is projected, so callers that just need to distinguish between "unknown", "internal" and "external" do not load the full user entity
     * (and stay unaffected by columns or eagerly fetched associations that may be added to {@link User} later on).
     *
     * @param login the login to look up
     * @return an {@link Optional} containing {@code true} if a non-deleted user exists and is internal, {@code false} if that user is external,
     *         or an empty {@link Optional} if no such user exists
     */
    @Query("""
            SELECT u.internal
            FROM User u
            WHERE u.login = :login
                AND u.deleted = FALSE
            """)
    Optional<Boolean> isInternalUserByLogin(@Param("login") String login);

    /**
     * Determines whether a user with the given email exists (ignoring case) and, if so, whether that user is internal.
     * <p>
     * Projects only the {@code internal} flag, see {@link #isInternalUserByLogin}.
     *
     * @param email the email address to look up, matched case-insensitively
     * @return an {@link Optional} containing {@code true} if a non-deleted user exists and is internal, {@code false} if that user is external,
     *         or an empty {@link Optional} if no such user exists
     */
    @Query("""
            SELECT u.internal
            FROM User u
            WHERE LOWER(u.email) = LOWER(:email)
                AND u.deleted = FALSE
            """)
    Optional<Boolean> isInternalUserByEmailIgnoreCase(@Param("email") String email);

    // Revoking access must also find a former member whose account was deleted or who left the course.
    @EntityGraph(type = LOAD, attributePaths = { "authorities" })
    Set<User> findAllWithAuthoritiesByLoginIn(Set<String> logins);

    @EntityGraph(type = LOAD, attributePaths = { "authorities" })
    Set<User> findAllWithAuthoritiesByDeletedIsFalseAndLoginIn(Set<String> logins);

    /**
     * Batch variant of {@link #findAllWithAuthoritiesByDeletedIsFalseAndLoginIn} that also eagerly loads course
     * roles. Used where the caller checks course membership for every returned user in a loop (e.g. validating
     * {@code @}-mentioned users in a post) so that check resolves against the in-memory index instead of one
     * EXISTS query per user.
     *
     * @param logins the logins to look up
     * @return the matching, non-deleted users with courseRoles and authorities initialized
     */
    @EntityGraph(type = LOAD, attributePaths = { "courseRoles", "authorities" })
    Set<User> findAllWithCourseRolesAndAuthoritiesByDeletedIsFalseAndLoginIn(Set<String> logins);

    @EntityGraph(type = LOAD, attributePaths = { "courseRoles", "authorities" })
    Optional<User> findOneWithCourseRolesAndAuthoritiesByLogin(String login);

    @EntityGraph(type = LOAD, attributePaths = { "courseRoles", "authorities" })
    Optional<User> findOneWithCourseRolesAndAuthoritiesById(Long id);

    @EntityGraph(type = LOAD, attributePaths = { "authorities" })
    Optional<User> findOneWithAuthoritiesByRegistrationNumber(String registrationNumber);

    @EntityGraph(type = LOAD, attributePaths = { "authorities" })
    Optional<User> findOneWithAuthoritiesByLogin(String login);

    @EntityGraph(type = LOAD, attributePaths = { "authorities" })
    Optional<User> findOneWithAuthoritiesById(Long id);

    @EntityGraph(type = LOAD, attributePaths = { "authorities" })
    Optional<User> findOneWithAuthoritiesByEmail(String email);

    @EntityGraph(type = LOAD, attributePaths = { "authorities" })
    Optional<User> findOneWithAuthoritiesByEmailIgnoreCase(String email);

    /** One authority of an internal account with the data that decides about a password login. An account without authorities has one row without an authority. */
    record InternalAccountRow(String login, @Nullable String passwordHash, boolean activated, @Nullable String authority) {

        @Override
        public @NonNull String toString() {
            return "InternalAccountRow[login=" + login + ", passwordHash=***, activated=" + activated + ", authority=" + authority + "]";
        }
    }

    @Query("""
            SELECT u.login, u.password, u.activated, authority.name
            FROM User u
                LEFT JOIN u.authorities authority
            WHERE u.login = :login
                AND u.internal = TRUE
            """)
    List<InternalAccountRow> findInternalAccountByLogin(String login);

    @Query("""
            SELECT u.login, u.password, u.activated, authority.name
            FROM User u
                LEFT JOIN u.authorities authority
            WHERE u.email = :email
                AND u.internal = TRUE
            """)
    List<InternalAccountRow> findInternalAccountByEmail(String email);

    @EntityGraph(type = LOAD, attributePaths = { "authorities", "organizations" })
    Optional<User> findOneWithAuthoritiesAndOrganizationsByLogin(String login);

    @EntityGraph(type = LOAD, attributePaths = { "courseRoles", "authorities", "organizations" })
    Optional<User> findOneWithCourseRolesAndAuthoritiesAndOrganizationsById(Long id);

    @EntityGraph(type = LOAD, attributePaths = { "courseRoles", "authorities", "organizations" })
    Optional<User> findOneWithCourseRolesAndAuthoritiesAndOrganizationsByLogin(String login);

    @Query("""
            SELECT u
            FROM User u
                JOIN u.courseRoles ucr
            WHERE u.login = :login
                AND u.deleted = FALSE
                AND ucr.course.id = :courseId
                AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
            """)
    Optional<User> findStudentByLoginAndCourseId(@Param("login") String login, @Param("courseId") long courseId);

    /**
     * Retrieves a list of user roles within a specified course based on the provided user IDs. This method is highly optimized for performance.
     *
     * <p>
     * This query method creates a list of {@link UserRoleDTO} objects containing the user ID,
     * user login, and assigned role (INSTRUCTOR, TUTOR, or USER) for each user in the specified course. The role is determined
     * based on the user's authorities and course roles.
     * </p>
     *
     * <p>
     * The role assignment follows this precedence:
     * <ul>
     * <li>If the user has an administrator authority, they are assigned the role 'INSTRUCTOR'. This classifies arbitrary post authors and does not authorize the current
     * caller.</li>
     * <li>If the user has the course role INSTRUCTOR, they are assigned the role 'INSTRUCTOR'.</li>
     * <li>If the user has the course role EDITOR or TEACHING_ASSISTANT, they are assigned the role 'TUTOR'.</li>
     * <li>If the user has the course role STUDENT, they are assigned the role 'USER'.</li>
     * </ul>
     * </p>
     *
     * @param userIds  a collection of user IDs for which the roles are to be fetched
     * @param courseId the ID of the course for which the user roles are to be determined
     * @return a set of {@link UserRoleDTO} objects containing the user ID, user login, and role for each user
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.core.dto.UserRoleDTO(user.id, user.login,
                   CASE
                       WHEN :#{T(de.tum.cit.aet.artemis.account.domain.Authority).ADMIN_AUTHORITY} MEMBER OF user.authorities THEN 'INSTRUCTOR'
                       WHEN :#{T(de.tum.cit.aet.artemis.account.domain.Authority).SUPER_ADMIN_AUTHORITY} MEMBER OF user.authorities THEN 'INSTRUCTOR'
                       WHEN EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user AND ucr.course.id = :courseId
                           AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR) THEN 'INSTRUCTOR'
                       WHEN EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user AND ucr.course.id = :courseId
                           AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                               de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT)) THEN 'TUTOR'
                       WHEN EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user AND ucr.course.id = :courseId
                           AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT) THEN 'USER'
                   END)
            FROM User user
            WHERE user.id IN :userIds
            """)
    Set<UserRoleDTO> findUserRolesInCourse(@Param("userIds") Collection<Long> userIds, @Param("courseId") long courseId);

    @Query("""
            SELECT user
            FROM User user
                JOIN user.organizations organization
            WHERE organization.id = :organizationId
            """)
    Set<User> findAllByOrganizationId(@Param("organizationId") Long organizationId);

    @Query("""
            SELECT DISTINCT user
            FROM User user
            WHERE user.deleted = FALSE
                AND (
                    LOWER(user.email) = LOWER(:searchInput)
                    OR LOWER(user.login) = LOWER(:searchInput)
                )
            """)
    List<User> findAllByEmailOrUsernameIgnoreCase(@Param("searchInput") String searchInput);

    /**
     * Fetches all non-deleted users enrolled in a course with the given role, eagerly loading their authorities.
     *
     * @param courseId the ID of the course
     * @param role     the course role to filter by
     * @return set of matching users (authorities initialized)
     */
    @Query("""
            SELECT DISTINCT user
            FROM User user
                LEFT JOIN FETCH user.authorities
            WHERE user.deleted = FALSE
                AND EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user
                    AND ucr.course.id = :courseId AND ucr.role = :role)
            """)
    Set<User> findAllWithAuthoritiesByCourseIdAndRole(@Param("courseId") long courseId, @Param("role") CourseRole role);

    String COURSE_NOTIFICATION_RECIPIENTS = """
            SELECT DISTINCT new de.tum.cit.aet.artemis.communication.domain.ConversationNotificationRecipientSummary (
                user.id,
                user.login,
                user.firstName,
                user.lastName,
                user.langKey,
                user.email,
                user.isTestUser,
                CASE WHEN cp.isMuted = TRUE THEN TRUE ELSE FALSE END,
                CASE WHEN cp.isHidden = TRUE THEN TRUE ELSE FALSE END,
                CASE WHEN EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user AND ucr.course.id = :courseId
                    AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT,
                        de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                        de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)) THEN TRUE ELSE FALSE END
            )
            FROM User user
                JOIN user.courseRoles memberRole ON memberRole.course.id = :courseId
                LEFT JOIN ConversationParticipant cp ON cp.user = user AND cp.conversation.id = :conversationId
            WHERE user.deleted = FALSE
            """;

    @Query(COURSE_NOTIFICATION_RECIPIENTS)
    Set<ConversationNotificationRecipientSummary> findAllNotificationRecipientsInCourseForConversation(@Param("conversationId") long conversationId,
            @Param("courseId") long courseId);

    @Query(COURSE_NOTIFICATION_RECIPIENTS + """
                AND user.id IN :userIds
                AND (user.id = :postAuthorId OR cp.user.id IS NOT NULL)
            """)
    Set<ConversationNotificationRecipientSummary> findThreadNotificationRecipients(long conversationId, long courseId, Set<Long> userIds, long postAuthorId);

    /**
     * Like {@link #findAllNotificationRecipientsInCourseForConversation} but restricted to course staff
     * (teaching assistants, editors and instructors). Used for notifications that only concern tutors —
     * e.g. unverified Iris replies awaiting review — so a large course's students are never fetched just
     * to be filtered out afterwards. Every returned recipient is flagged as at least a tutor.
     *
     * @param conversationId the id of the conversation
     * @param courseId       the id of the course the conversation belongs to
     * @return the staff recipients of the conversation
     */
    @Query("""
            SELECT DISTINCT new de.tum.cit.aet.artemis.communication.domain.ConversationNotificationRecipientSummary (
                user.id,
                user.login,
                user.firstName,
                user.lastName,
                user.langKey,
                user.email,
                user.isTestUser,
                CASE WHEN cp.isMuted = TRUE THEN TRUE ELSE FALSE END,
                CASE WHEN cp.isHidden = TRUE THEN TRUE ELSE FALSE END,
                TRUE
            )
            FROM User user
                JOIN user.courseRoles staffRole ON staffRole.course.id = :courseId
                AND staffRole.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT,
                        de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                        de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
                LEFT JOIN ConversationParticipant cp ON cp.user = user AND cp.conversation.id = :conversationId
            WHERE user.deleted = FALSE
            """)
    Set<ConversationNotificationRecipientSummary> findStaffNotificationRecipientsInCourseForConversation(@Param("conversationId") long conversationId,
            @Param("courseId") long courseId);

    /**
     * Searches for other users by their full name in a course (any role).
     *
     * @param courseId       ID of the course in which to search
     * @param nameOfUser     name (e.g. Max Mustermann) by which to search
     * @param excludedUserId the searching user, who is not part of the result
     * @return list of found users that match the search criteria, without contact and registration data
     */
    @Query("""
            SELECT user.id, user.login, user.firstName, user.lastName, user.imageUrl, user.activated, user.internal
            FROM User user
            WHERE user.deleted = FALSE
                AND user.id <> :excludedUserId
                AND EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user AND ucr.course.id = :courseId)
                AND LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:nameOfUser AS string)), '%')
            ORDER BY CONCAT(user.firstName, ' ', user.lastName)
            """)
    List<CourseMemberDTO> searchByNameInCourse(@Param("courseId") long courseId, @Param("nameOfUser") String nameOfUser, @Param("excludedUserId") long excludedUserId);

    @Query("""
            SELECT u.id
            FROM User u
                JOIN ConversationParticipant cp ON cp.user = u AND cp.conversation.id = :conversationId
            WHERE u.deleted = FALSE
                AND (:moderatorsOnly = FALSE OR cp.isModerator = TRUE)
                AND (
                    :loginOrName = ''
                    OR LOWER(u.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(u.firstName, ' ', u.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    Page<Long> findConversationMemberIds(@Param("loginOrName") String loginOrName, @Param("conversationId") long conversationId, @Param("moderatorsOnly") boolean moderatorsOnly,
            Pageable pageable);

    @Query("""
            SELECT u.id
            FROM User u
                JOIN ConversationParticipant cp ON cp.user = u AND cp.conversation.id = :conversationId
            WHERE u.deleted = FALSE
                AND EXISTS (
                    SELECT 1
                    FROM UserCourseRole r
                    WHERE r.user = u AND r.course.id = :courseId AND r.role IN :roles
                )
                AND (
                    :loginOrName = ''
                    OR LOWER(u.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(u.firstName, ' ', u.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    Page<Long> findConversationMemberIdsWithRoles(@Param("loginOrName") String loginOrName, @Param("conversationId") long conversationId, @Param("courseId") long courseId,
            @Param("roles") Set<CourseRole> roles, Pageable pageable);

    @Query("""
            SELECT u.id, u.login, u.firstName, u.lastName, u.imageUrl, r.role, cp.isModerator
            FROM User u
                LEFT JOIN u.courseRoles r ON r.course.id = :courseId
                LEFT JOIN ConversationParticipant cp ON cp.user = u AND cp.conversation.id = :channelId
            WHERE u.id IN :ids
                AND u.deleted = FALSE
            ORDER BY u.firstName, u.lastName, u.id
            """)
    List<MemberRoleRowDTO> findMemberRoleRows(@Param("ids") List<Long> ids, @Param("courseId") long courseId, @Param("channelId") @Nullable Long channelId);

    /**
     * Page the matching user IDs before joining roles so that a user cannot take up multiple slots on a page.
     *
     * @param ids       the page of distinct users
     * @param courseId  the course whose roles are displayed
     * @param channelId the channel whose moderators are displayed, or null outside channel search
     * @return the page with public profile fields and course-specific roles
     */
    default Page<MemberSearchDTO> getMemberSearchPage(Page<Long> ids, long courseId, @Nullable Long channelId) {
        if (ids.isEmpty()) {
            return new PageImpl<>(List.of(), ids.getPageable(), ids.getTotalElements());
        }
        var members = MemberSearchDTO.fromRows(findMemberRoleRows(ids.getContent(), courseId, channelId));
        return new PageImpl<>(members, ids.getPageable(), ids.getTotalElements());
    }

    /**
     * Finds all non-deleted users enrolled in a course with the given role whose login is in the given set.
     *
     * @param courseId the ID of the course
     * @param role     the course role to filter by
     * @param logins   the set of logins to search for
     * @return list of matching users
     */
    @Query("""
            SELECT DISTINCT user
            FROM User user
                JOIN user.courseRoles ucr
            WHERE ucr.course.id = :courseId
                AND ucr.role = :role
                AND user.login IN :logins
                AND user.deleted = FALSE
            """)
    List<User> findAllByCourseIdAndRoleAndLoginIn(@Param("courseId") long courseId, @Param("role") CourseRole role, @Param("logins") Set<String> logins);

    /**
     * Finds the non-deleted user with the given login if they have any of the given roles in the course.
     *
     * @param courseId the ID of the course
     * @param roles    the course roles to filter by
     * @param login    the login of the user
     * @return the matching user, or empty if they have none of the roles in the course
     */
    @Query("""
            SELECT DISTINCT user
            FROM User user
                JOIN user.courseRoles ucr
            WHERE ucr.course.id = :courseId
                AND ucr.role IN :roles
                AND user.login = :login
                AND user.deleted = FALSE
            """)
    Optional<User> findOneByCourseIdAndCourseRolesInAndLogin(@Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles, @Param("login") String login);

    /**
     * Searches the non-deleted users with any of the given roles in the course by login or full name.
     * Selects only the name and login so that no further personal data leaves the database.
     *
     * @param courseId      the ID of the course
     * @param roles         the course roles to filter by
     * @param searchPattern the prepared LIKE pattern
     * @param pageable      limits the number of results
     * @return the matching users ordered by name
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.assessment.dto.UserNameAndLoginDTO(user.login, user.firstName, user.lastName)
            FROM User user
            WHERE user.deleted = FALSE
                AND EXISTS (
                    SELECT 1
                    FROM UserCourseRole ucr
                    WHERE ucr.user.id = user.id AND ucr.course.id = :courseId AND ucr.role IN :roles
                )
                AND (
                    LOWER(user.login) LIKE LOWER(:searchPattern) ESCAPE '\\'
                    OR LOWER(TRIM(CONCAT(COALESCE(user.firstName, ''), ' ', COALESCE(user.lastName, '')))) LIKE LOWER(:searchPattern) ESCAPE '\\'
                )
            ORDER BY user.firstName, user.lastName, user.login
            """)
    List<UserNameAndLoginDTO> searchNameAndLoginByLoginOrNameInCourseWithRoles(@Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles,
            @Param("searchPattern") String searchPattern, Pageable pageable);

    /**
     * Finds all non-deleted users with one of the given roles in a course whose id is in the given set.
     *
     * @param courseId the ID of the course
     * @param roles    the course roles to filter by
     * @param ids      the set of user ids to search for
     * @return list of matching users
     */
    @Query("""
            SELECT DISTINCT user
            FROM User user
                JOIN user.courseRoles ucr
            WHERE ucr.course.id = :courseId
                AND ucr.role IN :roles
                AND user.id IN :ids
                AND user.deleted = FALSE
            """)
    List<User> findAllByCourseIdAndRoleInAndIdIn(@Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles, @Param("ids") Set<Long> ids);

    /**
     * Finds all non-deleted users enrolled in a course with the given role whose registration number is in the given set.
     *
     * @param courseId            the ID of the course
     * @param role                the course role to filter by
     * @param registrationNumbers the set of registration numbers to search for
     * @return list of matching users
     */
    @Query("""
            SELECT DISTINCT user
            FROM User user
                JOIN user.courseRoles ucr
            WHERE ucr.course.id = :courseId
                AND ucr.role = :role
                AND user.registrationNumber IN :registrationNumbers
                AND user.deleted = FALSE
            """)
    List<User> findAllByCourseIdAndRoleAndRegistrationNumberIn(@Param("courseId") long courseId, @Param("role") CourseRole role,
            @Param("registrationNumbers") Set<String> registrationNumbers);

    @Query("""
            SELECT u.id, u.firstName, u.lastName, u.login,
                   COUNT(r.role) FILTER (WHERE r.role = de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT) > 0
            FROM User u
                JOIN u.courseRoles r
            WHERE r.course.id = :courseId
                AND r.role <> de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
                AND u.deleted = FALSE
            GROUP BY u.id, u.firstName, u.lastName, u.login
            """)
    List<LeaderboardStaffDTO> findLeaderboardStaff(long courseId);

    /**
     * Fetches all non-deleted users enrolled in a course with any of the given roles.
     *
     * @param courseId the ID of the course
     * @param roles    the set of {@link CourseRole} values to filter by
     * @return set of matching users
     */
    @Query("""
            SELECT DISTINCT user
            FROM User user
                JOIN user.courseRoles ucr
            WHERE ucr.course.id = :courseId
                AND ucr.role IN :roles
                AND user.deleted = FALSE
            """)
    Set<User> findAllByCourseIdAndCourseRolesIn(@Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles);

    /**
     * @param courseId course to score
     * @param roles    course roles eligible for scores
     * @return one ID and login per non-deleted member, even if they hold several roles
     */
    @Query("""
            SELECT DISTINCT u.id, u.login
            FROM UserCourseRole r
                JOIN r.user u
            WHERE r.course.id = :courseId AND r.role IN :roles AND u.deleted = FALSE
            """)
    List<UserWithIdAndLoginDTO> findCourseScoreParticipants(@Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles);

    /**
     * Fetches all non-deleted users enrolled in a course with any of the given roles, with their {@code authorities} collection eagerly initialized.
     * Use this variant when the callers need to access {@code user.getAuthorities()} without an open Hibernate session (e.g. to call {@link AuthorizationCheckService#isAdmin}).
     *
     * @param courseId the ID of the course
     * @param roles    the set of {@link CourseRole} values to filter by
     * @return set of matching users (authorities initialized)
     */
    @Query("""
            SELECT DISTINCT user
            FROM User user
                LEFT JOIN FETCH user.authorities
                JOIN user.courseRoles ucr
            WHERE ucr.course.id = :courseId
                AND ucr.role IN :roles
                AND user.deleted = FALSE
            """)
    Set<User> findAllByCourseIdAndCourseRolesInWithAuthorities(@Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles);

    @Query("""
            SELECT COUNT(DISTINCT ucr.user)
            FROM UserCourseRole ucr
            WHERE ucr.course.id = :courseId
                AND ucr.role = :role
                AND ucr.user.deleted = FALSE
            """)
    long countByCourseIdAndRole(@Param("courseId") long courseId, @Param("role") CourseRole role);

    @Query("""
            SELECT u.id, u.login, u.email, u.langKey, u.firstName, u.lastName, u.isTestUser
            FROM User u
            WHERE u.id IN :ids
            """)
    List<CourseNotificationRecipientDTO> findNotificationRecipientsByIdIn(Collection<Long> ids);

    /**
     * Finds the ids of all users who currently hold a teaching role (tutor, editor or instructor) in the given course.
     *
     * @param courseId the id of the course
     * @return the ids of the users with at least the tutor role in the course
     */
    @Query("""
            SELECT DISTINCT ucr.user.id
            FROM UserCourseRole ucr
            WHERE ucr.course.id = :courseId
                AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT,
                    de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                    de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
            """)
    Set<Long> findIdsOfTeachingStaffByCourseId(@Param("courseId") long courseId);

    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.exercise.dto.StudentDTO(u.id, u.login, u.firstName, u.lastName, u.registrationNumber, u.email)
            FROM User u
            WHERE u.id IN :ids
            """)
    List<StudentDTO> findAllStudentsByIdIn(@Param("ids") Collection<Long> ids);

    /**
     * Searches for users by their login or full name.
     *
     * @param page        Pageable related info (e.g. for page size)
     * @param loginOrName Either a login (e.g. ga12abc) or name (e.g. Max Mustermann) by which to search
     * @return list of found users that match the search criteria
     */
    @Query("""
            SELECT user.id, user.login, user.firstName, user.lastName, user.email, user.registrationNumber, user.imageUrl, user.activated, user.langKey, user.internal,
                user.isTestUser, user.createdBy, user.createdDate, user.lastModifiedBy, user.lastModifiedDate
            FROM User user
            WHERE user.deleted = FALSE
                AND (
                    LOWER(user.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    Page<UserDTO.AccountRowDTO> searchAccountRowsByLoginOrName(Pageable page, @Param("loginOrName") String loginOrName);

    /**
     * Searches for users whose login, full name, email or registration number contains the search term.
     * Used for the generic user-registration modal to find users that can be added to an entity (e.g. exam).
     * Escapes LIKE wildcard characters ({@code %}, {@code _}, {@code \}) in {@code searchTerm} before querying.
     *
     * @param page       Pageable controlling page index and size
     * @param searchTerm the search string entered by the user
     * @return a page of matching users
     */
    default Page<UserContactDTO> searchAllByLoginOrNameOrEmailOrRegistrationNumber(Pageable page, String searchTerm) {
        if (!StringUtils.hasText(searchTerm)) {
            return Page.empty(page);
        }
        String escaped = StringUtil.escapeForLikeLowerCase(searchTerm);
        // Guarantee a deterministic order so the LIMIT/OFFSET pages form a stable, non-overlapping partition. Without a
        // fixed order the database may return the results in a different order per page, so a matching user can shuffle
        // between pages and never appear on the page the caller is viewing (see issue #13069). Applied here so every
        // caller (exam and organization registration) is covered; a caller that already requested an order keeps it.
        Pageable stablePage = withStableOrder(page);
        return findAllByLoginOrNameOrEmailOrRegistrationNumber(stablePage, escaped);
    }

    @Query("""
            SELECT user.id, user.login, user.firstName, user.lastName, user.email, user.registrationNumber, user.imageUrl
            FROM User user
            WHERE user.deleted = FALSE
                AND (
                    LOWER(user.login) LIKE %:#{#searchTerm}% ESCAPE '\\'
                    OR LOWER(CONCAT(COALESCE(user.firstName, ''), ' ', COALESCE(user.lastName, ''))) LIKE %:#{#searchTerm}% ESCAPE '\\'
                    OR LOWER(user.email) LIKE %:#{#searchTerm}% ESCAPE '\\'
                    OR LOWER(user.registrationNumber) LIKE %:#{#searchTerm}% ESCAPE '\\'
                )
            """)
    Page<UserContactDTO> findAllByLoginOrNameOrEmailOrRegistrationNumber(Pageable page, @Param("searchTerm") String searchTerm);

    /**
     * Appends the id to whatever order the caller asked for, so that the order is total. Two rows a query cannot tell apart are free to swap places between two executions, and
     * a page window cut by such an order can show one of them twice and the other never. The caller's own order is kept ahead of the id, which is what lets a search page
     * alphabetically rather than by id.
     *
     * @param pageable the pageable as it arrives from the caller
     * @return the same page window, ordered by the caller's sort and then by the id
     */
    static Pageable withStableOrder(Pageable pageable) {
        if (pageable.isUnpaged()) {
            return pageable;
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), pageable.getSort().and(Sort.by(Sort.Direction.ASC, User_.ID)));
    }

    /**
     * Find all users by their logins with their organizations eagerly loaded.
     *
     * @param logins the logins to look up
     * @return list of matching users with organizations initialized
     */
    @Query("""
            SELECT DISTINCT u
            FROM User u
                LEFT JOIN FETCH u.organizations
            WHERE u.deleted = FALSE AND u.login IN :logins
            """)
    List<User> findAllByLoginsWithOrganizations(@Param("logins") Collection<String> logins);

    @Query("""
            SELECT user.id
            FROM User user
            WHERE user.deleted = FALSE
                AND EXISTS (
                    SELECT 1
                    FROM UserCourseRole ucr
                    WHERE ucr.user.id = user.id AND ucr.course.id = :courseId
                )
                AND (
                    LOWER(user.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    Page<Long> findUserIdsByLoginOrNameInCourse(@Param("loginOrName") String loginOrName, @Param("courseId") long courseId, Pageable pageable);

    // Keep the first ten matches by ID and display that subset in name order, as in the paged search.
    @Query("""
            SELECT u.login, u.firstName, u.lastName
            FROM User u
                JOIN (
                    SELECT DISTINCT candidate.id AS userId
                    FROM UserCourseRole r
                        JOIN r.user candidate
                    WHERE r.course.id = :courseId
                        AND candidate.deleted = FALSE
                        AND (
                            LOWER(candidate.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                            OR LOWER(CONCAT(candidate.firstName, ' ', candidate.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                        )
                    ORDER BY candidate.id
                    LIMIT 10
                ) selected ON selected.userId = u.id
            ORDER BY u.firstName, u.lastName, u.id
            """)
    List<UserNameAndLoginDTO> findCourseMemberSuggestions(@Param("courseId") long courseId, @Param("loginOrName") String loginOrName);

    @Query("""
            SELECT user.id
            FROM User user
            WHERE user.deleted = FALSE
                AND EXISTS (
                    SELECT 1
                    FROM UserCourseRole ucr
                    WHERE ucr.user.id = user.id AND ucr.course.id = :courseId AND ucr.role IN :roles
                )
                AND (
                    LOWER(user.login) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    List<Long> findUserIdsByLoginOrNameInCourseWithRoles(@Param("loginOrName") String loginOrName, @Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles,
            Pageable pageable);

    @Query("""
            SELECT COUNT(DISTINCT user)
            FROM User user
                JOIN UserCourseRole ucr ON ucr.user.id = user.id
                AND ucr.course.id = :courseId
                AND ucr.role IN :roles
            WHERE user.deleted = FALSE
                AND (
                    LOWER(user.login) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    long countUsersByLoginOrNameInCourseWithRoles(@Param("loginOrName") String loginOrName, @Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles);

    /**
     * Lists the instructors of a course as the contacts for its code of conduct.
     *
     * @param courseId the ID of the course
     * @return the name and email address of every non-deleted instructor, ordered by name
     */
    @Query("""
            SELECT user.login, user.firstName, user.lastName, user.email
            FROM User user
            WHERE user.deleted = FALSE
                AND EXISTS (
                    SELECT 1
                    FROM UserCourseRole ucr
                    WHERE ucr.user.id = user.id AND ucr.course.id = :courseId AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR
                )
            ORDER BY user.firstName, user.lastName, user.id
            """)
    List<ResponsibleUserDTO> findResponsibleUsers(@Param("courseId") long courseId);

    /**
     * Searches for users by login or name within a course filtered by specific roles and converts results to {@link UserDTO}.
     *
     * @param pageable    the pagination information
     * @param loginOrName the login or name to search for
     * @param courseId    the ID of the course to search within
     * @param roles       the set of {@link CourseRole} values to filter by
     * @return a paginated list of matching users as {@link UserDTO}, or an empty page if none found
     */
    default Page<UserDTO> searchUsersByLoginOrNameInCourseWithRolesAndConvertToDTO(Pageable pageable, String loginOrName, long courseId, Set<CourseRole> roles) {
        List<Long> ids = findUserIdsByLoginOrNameInCourseWithRoles(loginOrName, courseId, roles, withStableOrder(pageable));
        if (ids.isEmpty()) {
            return Page.empty(pageable);
        }
        Map<Long, Map<Long, Set<CourseRole>>> rolesByCourseByUser = findCourseRoleRowsByUserIds(ids).stream()
                .collect(Collectors.groupingBy(CourseRoleRow::userId, Collectors.groupingBy(CourseRoleRow::courseId, Collectors.mapping(CourseRoleRow::role, Collectors.toSet()))));
        List<UserDTO> users = findAccountRowsByIdsOrdered(ids).stream().map(row -> {
            var user = new UserDTO(row);
            user.setCourseRoles(rolesByCourseByUser.getOrDefault(row.id(), Map.of()).entrySet().stream()
                    .map(courseRoles -> new CourseAccessRightsDTO(courseRoles.getKey(), courseRoles.getValue())).toList());
            return user;
        }).toList();
        long total = countUsersByLoginOrNameInCourseWithRoles(loginOrName, courseId, roles);
        return new PageImpl<>(users, pageable, total);
    }

    // --- courseRoles-based search variants ---

    @Query("""
            SELECT user.id
            FROM User user
            WHERE user.deleted = FALSE
                AND user.id <> :idOfUser
                AND EXISTS (
                    SELECT 1
                    FROM UserCourseRole ucr
                    WHERE ucr.user.id = user.id AND ucr.course.id = :courseId AND ucr.role IN :roles
                )
                AND (
                    LOWER(user.login) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    Page<Long> findUserIdsByLoginOrNameInCourseWithRolesNotUserId(@Param("loginOrName") String loginOrName, @Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles,
            @Param("idOfUser") long idOfUser, Pageable pageable);

    @Query("""
            SELECT user.id, user.login, user.firstName, user.lastName, user.email, user.registrationNumber, user.imageUrl, user.activated, user.langKey, user.internal,
                user.isTestUser, user.createdBy, user.createdDate, user.lastModifiedBy, user.lastModifiedDate
            FROM User user
            WHERE user.id IN :ids
            ORDER BY user.firstName, user.lastName, user.id
            """)
    List<UserDTO.AccountRowDTO> findAccountRowsByIdsOrdered(@Param("ids") List<Long> ids);

    /** One role that a user holds in one course. */
    record CourseRoleRow(long userId, long courseId, CourseRole role) {
    }

    @Query("""
            SELECT ucr.user.id, ucr.course.id, ucr.role
            FROM UserCourseRole ucr
            WHERE ucr.user.id IN :userIds
            """)
    List<CourseRoleRow> findCourseRoleRowsByUserIds(@Param("userIds") List<Long> userIds);

    /**
     * Applies a confirmed e-mail change, as one statement that only matches while the request still exists, is the one identified by the two keys and has been confirmed from both
     * addresses, and while the account is active. Cancelling, replacing or recovering the account before this statement runs therefore stops the change, and no stale copy of the
     * request that was read earlier can apply it afterwards. It also matches only while the account still has the address it had when the request was made, null for an
     * account that had none: the confirmation of the current address proves that mailbox and no other, so an address that was assigned in between is never replaced. It
     * matches likewise only while the credentials have not changed since the request was made, null-safe: a password change ends a pending request, but a request that is stored
     * late, after that change, would otherwise survive it. The address is written straight to the column, bypassing {@code User.setEmail}, so the caller has to pass the canonical
     * address, see {@code User.canonicalEmail}. It
     * matches only once: when two confirmations complete the request at the same moment, the second finds the address already changed and applies nothing.
     *
     * @param userId       the id of the account
     * @param email        the canonical new address
     * @param currentKeyId the id of the key that was mailed to the current address
     * @param newKeyId     the id of the key that was mailed to the new address
     * @return 1 if the address was changed, 0 if there was nothing left to apply
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE User user
            SET user.email = :email
            WHERE user.id = :userId
                AND user.activated = TRUE
                AND user.deleted = FALSE
                AND (user.email IS NULL OR user.email <> :email)
                AND EXISTS (
                    SELECT recoveryKey.userId
                    FROM UserRecoveryKey recoveryKey
                    WHERE recoveryKey.userId = :userId
                        AND recoveryKey.pendingEmailChange.currentKeyId = :currentKeyId
                        AND recoveryKey.pendingEmailChange.newKeyId = :newKeyId
                        AND recoveryKey.pendingEmailChange.currentConfirmedAt IS NOT NULL
                        AND recoveryKey.pendingEmailChange.newConfirmedAt IS NOT NULL
                        AND (user.email = recoveryKey.pendingEmailChange.originalEmail
                            OR (user.email IS NULL AND recoveryKey.pendingEmailChange.originalEmail IS NULL))
                        AND (EXISTS (
                                SELECT activity.userId
                                FROM UserActivity activity
                                WHERE activity.userId = user.id
                                    AND activity.credentialsChangedDate = recoveryKey.pendingEmailChange.credentialsChangedAt
                            )
                            OR (recoveryKey.pendingEmailChange.credentialsChangedAt IS NULL AND NOT EXISTS (
                                SELECT activity.userId
                                FROM UserActivity activity
                                WHERE activity.userId = user.id
                                    AND activity.credentialsChangedDate IS NOT NULL
                            )))
                )
            """)
    int applyConfirmedEmailChange(@Param("userId") long userId, @Param("email") String email, @Param("currentKeyId") String currentKeyId, @Param("newKeyId") String newKeyId);

    /**
     * Writes the stored profile picture reference straight to the column, bypassing {@code User.setImageUrl}. The caller therefore has to pass the filename, never the URL the
     * picture is served under.
     *
     * @param userId   the id of the user whose picture changed
     * @param filename the filename of the stored picture, or null to remove it
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE User user
            SET user.imageUrl = :filename
            WHERE user.id = :userId
            """)
    void updateUserImageUrl(@Param("userId") long userId, @Param("filename") String filename);

    /**
     * Writes the fields of the settings form and nothing else on the account, as a single statement. Saving the entity that was read instead writes every column back as it was
     * read, so an address that a confirmation applied in the meantime would be replaced by the old one.
     *
     * @param userId     the account
     * @param firstName  the first name
     * @param lastName   the last name
     * @param langKey    the language key
     * @param modifiedBy who changed the account, which saving the entity would record through auditing
     * @param modifiedAt when the account was changed
     * @return 1 if the account was changed
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE User user
            SET user.firstName = :firstName,
                user.lastName = :lastName,
                user.langKey = :langKey,
                user.lastModifiedBy = :modifiedBy,
                user.lastModifiedDate = :modifiedAt
            WHERE user.id = :userId
            """)
    int updateBasicInformation(@Param("userId") long userId, @Param("firstName") String firstName, @Param("lastName") String lastName, @Param("langKey") String langKey,
            @Param("modifiedBy") String modifiedBy, @Param("modifiedAt") Instant modifiedAt);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE User user
            SET user.langKey = :languageKey
            WHERE user.id = :userId
            """)
    void updateUserLanguageKey(@Param("userId") long userId, @Param("languageKey") String languageKey);

    /**
     * Stores the password an account is given when it completes its first LTI launch, and makes the account usable.
     * <p>
     * A single guarded statement rather than saving the entity the caller read: {@code save} writes every field of an
     * instance loaded before the request, so a deactivation or soft delete that landed in between would be written back
     * out again. The guard also means a deleted account receives no password at all.
     *
     * @param userId       the account
     * @param passwordHash the hashed password to store
     * @return the number of updated rows, 0 if the account was deleted in the meantime
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE User user
            SET user.password = :passwordHash,
                user.activated = TRUE
            WHERE user.id = :userId
                AND user.deleted = FALSE
            """)
    int storeInitialPasswordAndActivate(@Param("userId") long userId, @Param("passwordHash") String passwordHash);

    @Query("""
            SELECT DISTINCT team.students AS student
            FROM Team team
                JOIN team.students st
            WHERE st.deleted = FALSE
                AND team.exercise.course.id = :courseId
                AND team.shortName = :teamShortName
            """)
    Set<User> findAllInTeam(@Param("courseId") long courseId, @Param("teamShortName") String teamShortName);

    /**
     * Get all logins of users that are not enrolled in any course,
     * without administrators or the Iris bot which are normally not enrolled in any course.
     *
     * @return all logins of not enrolled users as a sorted list (not admins or the Iris bot)
     */
    @Query("""
            SELECT user.login
            FROM User user
            WHERE NOT user.deleted
                AND NOT EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user)
                AND NOT :#{T(de.tum.cit.aet.artemis.account.domain.Authority).ADMIN_AUTHORITY} MEMBER OF user.authorities
                AND NOT :#{T(de.tum.cit.aet.artemis.account.domain.Authority).SUPER_ADMIN_AUTHORITY} MEMBER OF user.authorities
                AND user.login <> :#{T(de.tum.cit.aet.artemis.account.domain.User).IRIS_BOT_LOGIN}
            ORDER BY user.login
            """)
    List<String> findAllNotEnrolledUsers();

    /**
     * Finds all not-enrolled, inactive users who have NOT yet been warned about an upcoming deletion. This is phase 1 of
     * the two-phase not-enrolled-user cleanup: these users are emailed a warning and then stamped with a
     * {@code deletionWarningSentDate}. Administrators and the Iris bot are excluded.
     *
     * @param inactiveBefore only users whose last activity (last login, or creation date if never logged in) is strictly
     *                           before this are returned
     * @return the users to warn (with their scalar fields needed to send the email)
     */
    @Query("""
            SELECT user
            FROM User user
                LEFT JOIN UserActivity activity ON activity.userId = user.id
            WHERE NOT EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user) AND NOT user.deleted
                AND activity.deletionWarningSentDate IS NULL
                AND COALESCE(activity.lastLoginDate, user.createdDate) < :inactiveBefore
                AND NOT :#{T(de.tum.cit.aet.artemis.account.domain.Authority).ADMIN_AUTHORITY} MEMBER OF user.authorities
                AND NOT :#{T(de.tum.cit.aet.artemis.account.domain.Authority).SUPER_ADMIN_AUTHORITY} MEMBER OF user.authorities
                AND user.login <> :#{T(de.tum.cit.aet.artemis.account.domain.User).IRIS_BOT_LOGIN}
            ORDER BY user.login
            """)
    List<User> findNotEnrolledUsersToWarn(@Param("inactiveBefore") Instant inactiveBefore);

    /**
     * Finds the logins of not-enrolled users who are due for deletion: they were warned, their grace period has elapsed,
     * they are still enrolled in no course, and they have NOT logged in since the warning (so they did not "come back").
     * This is phase 2 of the two-phase not-enrolled-user cleanup. Administrators and the Iris bot are excluded.
     *
     * @param warnedBefore only users whose warning was sent strictly before this (i.e. the grace period has elapsed) are
     *                         returned
     * @return the logins of the users to evaluate for permanent deletion, sorted
     */
    @Query("""
            SELECT user.login
            FROM User user
                LEFT JOIN UserActivity activity ON activity.userId = user.id
            WHERE NOT EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user) AND NOT user.deleted
                AND activity.deletionWarningSentDate IS NOT NULL
                AND activity.deletionWarningSentDate < :warnedBefore
                AND (activity.lastLoginDate IS NULL OR activity.lastLoginDate < activity.deletionWarningSentDate)
                AND NOT :#{T(de.tum.cit.aet.artemis.account.domain.Authority).ADMIN_AUTHORITY} MEMBER OF user.authorities
                AND NOT :#{T(de.tum.cit.aet.artemis.account.domain.Authority).SUPER_ADMIN_AUTHORITY} MEMBER OF user.authorities
                AND user.login <> :#{T(de.tum.cit.aet.artemis.account.domain.User).IRIS_BOT_LOGIN}
            ORDER BY user.login
            """)
    List<String> findNotEnrolledUserLoginsToDelete(@Param("warnedBefore") Instant warnedBefore);

    /**
     * The same condition as {@link #findNotEnrolledUserLoginsToDelete(Instant)} for a single login, so that the answer
     * can be taken again immediately before the account is destroyed. A login that arrives after the batch was
     * resolved updates {@code lastLoginDate} without clearing the warning, and the deletion service itself only checks
     * authorities and reference counts, so without this a user who has just come back would still be deleted.
     *
     * @param login        the account to re-check
     * @param warnedBefore only a warning sent strictly before this counts as elapsed
     * @return 1 if the account is still due for deletion, 0 otherwise
     */
    @Query("""
            SELECT COUNT(user)
            FROM User user
                LEFT JOIN UserActivity activity ON activity.userId = user.id
            WHERE user.login = :login
                AND NOT EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user) AND NOT user.deleted
                AND activity.deletionWarningSentDate IS NOT NULL
                AND activity.deletionWarningSentDate < :warnedBefore
                AND (activity.lastLoginDate IS NULL OR activity.lastLoginDate < activity.deletionWarningSentDate)
                AND NOT :#{T(de.tum.cit.aet.artemis.account.domain.Authority).ADMIN_AUTHORITY} MEMBER OF user.authorities
                AND NOT :#{T(de.tum.cit.aet.artemis.account.domain.Authority).SUPER_ADMIN_AUTHORITY} MEMBER OF user.authorities
                AND user.login <> :#{T(de.tum.cit.aet.artemis.account.domain.User).IRIS_BOT_LOGIN}
            """)
    long countNotEnrolledUserStillDueForDeletion(@Param("login") String login, @Param("warnedBefore") Instant warnedBefore);

    /**
     * Get all managed users
     *
     * @param userSearch used to find users
     * @return all users
     * @throws BadRequestAlertException if the page or page size is out of range or the sorted column is missing or not sortable
     */
    // Reviewed false positive (Sonar S7186): the page index, page size and sort are part of the search DTO, and the Pageable is built inside from them.
    default Page<UserDTO> getAllManagedUsers(UserPageableSearchDTO userSearch) { // NOSONAR
        // Prepare filter
        final var searchTerm = userSearch.getSearchTerm();
        if (userSearch.getPage() < 0 || userSearch.getPageSize() < 1) {
            throw new BadRequestAlertException("The page must not be negative and the page size must be at least 1", "userManagement", "invalidPage");
        }
        if (userSearch.getSortedColumn() == null || !SORTABLE_USER_COLUMNS.contains(userSearch.getSortedColumn())) {
            throw new BadRequestAlertException("The sorted column of a user search is missing or not supported", "userManagement", "invalidSortedColumn");
        }
        var sorting = Sort.by(userSearch.getSortedColumn());
        sorting = userSearch.getSortingOrder() == SortingOrder.ASCENDING ? sorting.ascending() : sorting.descending();
        final var sorted = PageRequest.of(userSearch.getPage(), userSearch.getPageSize(), sorting);

        // List of authorities that a user should match at least one
        Set<String> authorities = userSearch.getAuthorities();
        var modifiedAuthorities = authorities.stream().map(auth -> Role.ROLE_PREFIX + auth).collect(Collectors.toSet());

        // Internal or external users or both
        final var internal = userSearch.getOrigins().contains(FILTER_INTERNAL);
        final var external = userSearch.getOrigins().contains(FILTER_EXTERNAL);

        // Activated or deactivated users or both
        var activated = userSearch.getStatus().contains(FILTER_ACTIVATED);
        var deactivated = userSearch.getStatus().contains(FILTER_DEACTIVATED);

        // Users without registration numbers or with registration numbers
        var noRegistrationNumber = userSearch.getRegistrationNumbers().contains(FILTER_WITHOUT_REG_NO);
        var withRegistrationNumber = userSearch.getRegistrationNumbers().contains(FILTER_WITH_REG_NO);

        Specification<User> specification = distinct().and(notSoftDeleted()).and(getSearchTermSpecification(searchTerm)).and(getInternalOrExternalSpecification(internal, external))
                .and(getActivatedOrDeactivatedSpecification(activated, deactivated)).and(getAuthoritySpecification(modifiedAuthorities))
                .and(getWithOrWithoutRegistrationNumberSpecification(noRegistrationNumber, withRegistrationNumber));

        if (userSearch.isFindWithoutCourseEnrollment()) {
            specification = specification.and(getAllUsersWithoutCourseEnrollment());
        }

        return findBy(specification, query -> query.as(UserDTO.AccountRowDTO.class).page(sorted)).map(UserDTO::ofWithRegistrationNumber);
    }

    /**
     * Search for all users by login or name
     *
     * @param pageable    Pageable configuring paginated access (e.g. to limit the number of records returned)
     * @param loginOrName Search query that will be searched for in login and name field
     * @return all users matching search criteria
     */
    default Page<UserDTO> searchAllUsersByLoginOrName(Pageable pageable, String loginOrName) {
        return searchAccountRowsByLoginOrName(pageable, loginOrName).map(UserDTO::new);
    }

    /**
     * @return existing user object by current user login
     */
    @NonNull
    default User getUser() {
        String currentUserLogin = getCurrentUserLogin();
        return getValueElseThrow(findOneByLogin(currentUserLogin));
    }

    /**
     * Finds user id by login
     *
     * @param login the login of the user to search
     * @return optional of the user id if it exists, empty otherwise
     */
    @Query("""
            SELECT u.id
            FROM User u
            WHERE u.login = :login
            """)
    Optional<Long> findIdByLogin(@Param("login") String login);

    /**
     * Get the user id of the currently logged-in user
     *
     * @return the user id of the currently logged-in user
     */
    default long getUserIdElseThrow() {
        String currentUserLogin = getCurrentUserLogin();
        return getArbitraryValueElseThrow(findIdByLogin(currentUserLogin), currentUserLogin);
    }

    @Query("""
            SELECT u.id, u.isTestUser
            FROM User u
            WHERE u.login = :login
            """)
    Optional<NotificationSettingsUserDTO> findNotificationSettingsUserByLogin(@Param("login") String login);

    /**
     * @return the current account ID and the test account flag used to choose notification defaults
     */
    default NotificationSettingsUserDTO getCurrentNotificationSettingsUser() {
        return getArbitraryValueElseThrow(findNotificationSettingsUserByLogin(getCurrentUserLogin()));
    }

    /**
     * Retrieve a user by its login, or else throw exception
     *
     * @param login the login of the user to search
     * @return the user entity if it exists
     */
    @NonNull
    default User getUserByLoginElseThrow(String login) {
        return getValueElseThrow(findOneByLogin(login));
    }

    /**
     * Retrieve a user by its email (ignoring case), or else throw exception
     *
     * @param email the email of the user to search
     * @return the user entity if it exists
     */
    @NonNull
    default User getUserByEmailElseThrow(String email) {
        return getValueElseThrow(findOneByEmailIgnoreCase(email));
    }

    /**
     * Get the login of the currently logged-in user.
     * If no user is logged in, an exception is thrown.
     *
     * @return the login of the currently logged-in user
     * @throws EntityNotFoundException if no user is logged in
     */
    default String getCurrentUserLogin() {
        Optional<String> currentUserLogin = SecurityUtils.getCurrentUserLogin();
        if (currentUserLogin.isPresent()) {
            return currentUserLogin.get();
        }
        throw new EntityNotFoundException("ERROR: No current user login found!");
    }

    @NonNull
    default User getUserWithAuthorities() {
        String currentUserLogin = getCurrentUserLogin();
        return getValueElseThrow(findOneWithAuthoritiesByLogin(currentUserLogin));
    }

    @NonNull
    default User getUserWithAuthorities(@NonNull String login) {
        return getValueElseThrow(findOneWithAuthoritiesByLogin(login));
    }

    /**
     * Get the currently logged-in user with authorities and course roles loaded. Use this for any request that performs
     * course-membership authorization checks, so the checks can be resolved in memory from a single load.
     *
     * @return currently logged-in user with authorities and course roles
     */
    @NonNull
    default User getUserWithCourseRolesAndAuthorities() {
        String currentUserLogin = getCurrentUserLogin();
        return getValueElseThrow(findOneWithCourseRolesAndAuthoritiesByLogin(currentUserLogin));
    }

    /**
     * Get the user with the given login with authorities and course roles loaded.
     *
     * @param login the login of the user
     * @return the user with authorities and course roles
     */
    @NonNull
    default User getUserWithCourseRolesAndAuthorities(@NonNull String login) {
        return getValueElseThrow(findOneWithCourseRolesAndAuthoritiesByLogin(login));
    }

    /**
     * Get user with authorities and organizations of currently logged-in user (no courseRoles loaded).
     * Use this when the caller needs org-membership checks but not courseRoles (e.g. enrollment eligibility).
     *
     * @return currently logged-in user with authorities and organizations
     */
    @NonNull
    default User getUserWithAuthoritiesAndOrganizations() {
        String currentUserLogin = getCurrentUserLogin();
        return getValueElseThrow(findOneWithAuthoritiesAndOrganizationsByLogin(currentUserLogin));
    }

    /**
     * Get the currently logged-in user with authorities, organizations and course roles loaded. Use this for enrollment
     * paths that both check org membership and perform course-membership authorization checks over many courses.
     *
     * @return currently logged-in user with authorities, organizations and course roles
     */
    @NonNull
    default User getUserWithCourseRolesAndAuthoritiesAndOrganizations() {
        String currentUserLogin = getCurrentUserLogin();
        return getValueElseThrow(findOneWithCourseRolesAndAuthoritiesAndOrganizationsByLogin(currentUserLogin));
    }

    default Optional<User> findUserWithAuthoritiesByRegistrationNumber(String registrationNumber) {
        if (!StringUtils.hasText(registrationNumber)) {
            return Optional.empty();
        }
        return findOneWithAuthoritiesByRegistrationNumber(registrationNumber);
    }

    /**
     * Finds a single user with authorities using the login name.
     * Returns {@link Optional#empty()} if the login is null or blank.
     *
     * @param login user login string
     * @return the user with authorities, or empty if login is blank or user not found
     */
    default Optional<User> findUserWithAuthoritiesByLogin(String login) {
        if (!StringUtils.hasText(login)) {
            return Optional.empty();
        }
        return findOneWithAuthoritiesByLogin(login);
    }

    /**
     * Finds a single user with authorities using the email address.
     * Returns {@link Optional#empty()} if the email is null or blank.
     *
     * @param email user email string
     * @return the user with authorities, or empty if email is blank or user not found
     */
    default Optional<User> findUserWithAuthoritiesByEmail(String email) {
        if (!StringUtils.hasText(email)) {
            return Optional.empty();
        }
        return findOneWithAuthoritiesByEmail(email);
    }

    @NonNull
    default User findByIdWithCourseRolesAndAuthoritiesElseThrow(long userId) {
        return getValueElseThrow(findOneWithCourseRolesAndAuthoritiesById(userId), userId);
    }

    @NonNull
    default User findByIdWithAuthoritiesElseThrow(long userId) {
        return getValueElseThrow(findOneWithAuthoritiesById(userId), userId);
    }

    /**
     * Find user with eagerly loaded course roles, authorities and organizations by its id
     *
     * @param userId the id of the user to find
     * @return the user with course roles, authorities and organizations if it exists, else throw exception
     */
    @NonNull
    default User findByIdWithCourseRolesAndAuthoritiesAndOrganizationsElseThrow(long userId) {
        return getValueElseThrow(findOneWithCourseRolesAndAuthoritiesAndOrganizationsById(userId), userId);
    }

    /**
     * Get students by given course
     *
     * @param course object
     * @return students for given course
     */
    default Set<User> getStudents(Course course) {
        return findAllByCourseIdAndCourseRolesIn(course.getId(), Set.of(CourseRole.STUDENT));
    }

    /**
     * Get students by given course
     *
     * @param course object
     * @return students for given course
     */
    default Set<User> getStudentsWithAuthorities(Course course) {
        return findAllWithAuthoritiesByCourseIdAndRole(course.getId(), CourseRole.STUDENT);
    }

    /**
     * Get tutors by given course
     *
     * @param course object
     * @return tutors for given course
     */
    default Set<User> getTutors(Course course) {
        return findAllByCourseIdAndCourseRolesIn(course.getId(), Set.of(CourseRole.TEACHING_ASSISTANT));
    }

    /**
     * Get editors by given course
     *
     * @param course object
     * @return editors for given course
     */
    default Set<User> getEditors(Course course) {
        return findAllByCourseIdAndCourseRolesIn(course.getId(), Set.of(CourseRole.EDITOR));
    }

    /**
     * Get all instructors for a given course
     *
     * @param course The course for which to fetch all instructors
     * @return instructors for the given course
     */
    default Set<User> getInstructors(Course course) {
        return findAllByCourseIdAndCourseRolesIn(course.getId(), Set.of(CourseRole.INSTRUCTOR));
    }

    /**
     * Select only the fields needed by the notification channels. An account with multiple matching roles receives one notification.
     *
     * @param courseId the course to notify
     * @param roles    the course roles eligible for the notification
     * @return the delivery details of the non-deleted recipients
     */
    @Query("""
            SELECT DISTINCT u.id, u.login, u.email, u.langKey, u.firstName, u.lastName, u.isTestUser
            FROM UserCourseRole r
                JOIN r.user u
            WHERE r.course.id = :courseId
                AND r.role IN :roles
                AND u.deleted = FALSE
            """)
    List<CourseNotificationRecipientDTO> findCourseNotificationRecipients(@Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles);

    /**
     * @param courseId the course to notify
     * @return delivery details for all course members
     */
    default List<CourseNotificationRecipientDTO> findAllCourseNotificationRecipients(long courseId) {
        return findCourseNotificationRecipients(courseId, Set.of(CourseRole.STUDENT, CourseRole.TEACHING_ASSISTANT, CourseRole.EDITOR, CourseRole.INSTRUCTOR));
    }

    /**
     * Get all users for a given course
     *
     * @param course The course for which to fetch all users
     * @return all users in the course
     */
    default Set<User> getUsersInCourse(Course course) {
        return findAllByCourseIdAndCourseRolesIn(course.getId(), Set.of(CourseRole.STUDENT, CourseRole.TEACHING_ASSISTANT, CourseRole.EDITOR, CourseRole.INSTRUCTOR));
    }

    /**
     * Batch-counts non-deleted users with the given role across multiple courses.
     *
     * @param courseIds the course ids to count for
     * @param role      the role to count
     * @return list of (courseId, role, count) triples — courses with zero members are omitted
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.core.dto.CourseRoleCountDTO(ucr.course.id, ucr.role, COUNT(DISTINCT ucr.user))
            FROM UserCourseRole ucr
            WHERE ucr.course.id IN :courseIds
                AND ucr.role = :role
                AND ucr.user.deleted = FALSE
            GROUP BY ucr.course.id, ucr.role
            """)
    List<CourseRoleCountDTO> countByCourseIdsAndRole(@Param("courseIds") Set<Long> courseIds, @Param("role") CourseRole role);

    /**
     * Counts non-deleted users for every role across multiple courses in a single query.
     *
     * @param courseIds the course ids to count for
     * @return list of (courseId, role, count) triples — courses/roles with zero members are omitted
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.core.dto.CourseRoleCountDTO(ucr.course.id, ucr.role, COUNT(DISTINCT ucr.user))
            FROM UserCourseRole ucr
            WHERE ucr.course.id IN :courseIds
                AND ucr.user.deleted = FALSE
            GROUP BY ucr.course.id, ucr.role
            """)
    List<CourseRoleCountDTO> countAllRolesByCourseIds(@Param("courseIds") Set<Long> courseIds);

    /**
     * Counts the non-deleted users of a course per role, with a single query for all roles.
     *
     * @param courseId the id of the course
     * @return the number of users per role, 0 for a role that nobody has
     */
    default CourseMemberCountsDTO countMembersByCourseId(long courseId) {
        Map<CourseRole, Long> countByRole = countAllRolesByCourseIds(Set.of(courseId)).stream().collect(Collectors.toMap(CourseRoleCountDTO::role, CourseRoleCountDTO::count));
        return new CourseMemberCountsDTO(countByRole.getOrDefault(CourseRole.STUDENT, 0L), countByRole.getOrDefault(CourseRole.TEACHING_ASSISTANT, 0L),
                countByRole.getOrDefault(CourseRole.EDITOR, 0L), countByRole.getOrDefault(CourseRole.INSTRUCTOR, 0L));
    }

    @Query(value = """
            SELECT *
            FROM jhi_user u
            WHERE is_deleted = FALSE
                AND REGEXP_LIKE(u.email, :emailPattern)
            """, nativeQuery = true)
    List<User> findAllMatchingEmailPattern(@Param("emailPattern") String emailPattern);

    /**
     * Add organization to user, if not contained already
     *
     * @param userId       the id of the user to add to the organization
     * @param organization the organization to add to the user
     */
    default void addOrganizationToUser(Long userId, Organization organization) {
        User user = findByIdWithCourseRolesAndAuthoritiesAndOrganizationsElseThrow(userId);
        if (!user.getOrganizations().contains(organization)) {
            user.getOrganizations().add(organization);
            save(user);
        }
    }

    /**
     * Remove organization from user, if currently contained
     *
     * @param userId       the id of the user to remove from the organization
     * @param organization the organization to remove from the user
     */
    default void removeOrganizationFromUser(Long userId, Organization organization) {
        User user = findByIdWithCourseRolesAndAuthoritiesAndOrganizationsElseThrow(userId);
        if (user.getOrganizations().contains(organization)) {
            user.getOrganizations().remove(organization);
            save(user);
        }
    }

    /**
     * Return true if the current users' login matches the provided login
     *
     * @param login user login
     * @return true if both logins match
     */
    default boolean isCurrentUser(String login) {
        return SecurityUtils.getCurrentUserLogin().map(currentLogin -> currentLogin.equals(login)).orElse(false);
    }

    @Query("""
            SELECT user.login
            FROM User user
            WHERE (:#{T(de.tum.cit.aet.artemis.account.domain.Authority).ADMIN_AUTHORITY} MEMBER OF user.authorities
                OR :#{T(de.tum.cit.aet.artemis.account.domain.Authority).SUPER_ADMIN_AUTHORITY} MEMBER OF user.authorities)
                AND user.activated = TRUE
                AND user.deleted = FALSE
            """)
    Set<String> findAllActiveAdminLogins();

    @Query("""
            SELECT EXISTS (
                FROM User user
                WHERE user.login = :login
                    AND user.activated = TRUE
                    AND user.deleted = FALSE
                    AND (:#{T(de.tum.cit.aet.artemis.account.domain.Authority).ADMIN_AUTHORITY} MEMBER OF user.authorities
                        OR :#{T(de.tum.cit.aet.artemis.account.domain.Authority).SUPER_ADMIN_AUTHORITY} MEMBER OF user.authorities)
            )
            """)
    boolean isAdmin(@Param("login") String login);

    @Query("""
            SELECT EXISTS (
                FROM User user
                WHERE user.login = :login
                    AND user.activated = TRUE
                    AND user.deleted = FALSE
                    AND :#{T(de.tum.cit.aet.artemis.account.domain.Authority).SUPER_ADMIN_AUTHORITY} MEMBER OF user.authorities
            )
            """)
    boolean isSuperAdmin(@Param("login") String login);

    @Query("""
            SELECT EXISTS (
                FROM User user
                WHERE user.login = :login
                    AND EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user AND ucr.course.id = :courseId AND ucr.role IN :roles)
            )
            """)
    boolean existsByLoginInCourseWithMinRole(@Param("login") String login, @Param("courseId") long courseId, @Param("roles") Collection<CourseRole> roles);

    @Query("""
            SELECT u.id, u.login, COUNT(r.role) > 0
            FROM User u
                LEFT JOIN UserCourseRole r ON r.user = u AND r.course.id = :courseId AND r.role IN :roles
            WHERE u.login = :login
            GROUP BY u.id, u.login
            """)
    Optional<UserCourseAccessDTO> findCourseAccessByLogin(@Param("login") String login, @Param("courseId") long courseId, @Param("roles") Collection<CourseRole> roles);

    default boolean isAtLeastStudentInCourse(String login, long courseId) {
        return existsByLoginInCourseWithMinRole(login, courseId, CourseRole.valuesAtLeast(CourseRole.STUDENT));
    }

    default boolean isAtLeastTeachingAssistantInCourse(String login, long courseId) {
        return existsByLoginInCourseWithMinRole(login, courseId, CourseRole.valuesAtLeast(CourseRole.TEACHING_ASSISTANT));
    }

    default boolean isAtLeastEditorInCourse(String login, long courseId) {
        return existsByLoginInCourseWithMinRole(login, courseId, CourseRole.valuesAtLeast(CourseRole.EDITOR));
    }

    default boolean isAtLeastInstructorInCourse(String login, long courseId) {
        return existsByLoginInCourseWithMinRole(login, courseId, CourseRole.valuesAtLeast(CourseRole.INSTRUCTOR));
    }

    @Query("""
            SELECT EXISTS (
                FROM User user
                    INNER JOIN Exercise exercise ON user.login = :login AND exercise.id = :exerciseId
                    LEFT JOIN exercise.course course
                    LEFT JOIN exercise.exerciseGroup.exam.course examCourse
                WHERE (course IS NOT NULL AND EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user AND ucr.course = course AND ucr.role IN :roles))
                    OR (examCourse IS NOT NULL AND EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user AND ucr.course = examCourse AND ucr.role IN :roles))
            )
            """)
    boolean existsByLoginInExerciseWithMinRole(@Param("login") String login, @Param("exerciseId") long exerciseId, @Param("roles") Collection<CourseRole> roles);

    default boolean isAtLeastStudentInExercise(String login, long exerciseId) {
        return existsByLoginInExerciseWithMinRole(login, exerciseId, CourseRole.valuesAtLeast(CourseRole.STUDENT));
    }

    default boolean isAtLeastTeachingAssistantInExercise(String login, long exerciseId) {
        return existsByLoginInExerciseWithMinRole(login, exerciseId, CourseRole.valuesAtLeast(CourseRole.TEACHING_ASSISTANT));
    }

    default boolean isAtLeastEditorInExercise(String login, long exerciseId) {
        return existsByLoginInExerciseWithMinRole(login, exerciseId, CourseRole.valuesAtLeast(CourseRole.EDITOR));
    }

    default boolean isAtLeastInstructorInExercise(String login, long exerciseId) {
        return existsByLoginInExerciseWithMinRole(login, exerciseId, CourseRole.valuesAtLeast(CourseRole.INSTRUCTOR));
    }

    @Query("""
            SELECT EXISTS (
                FROM User user
                    INNER JOIN StudentParticipation participation ON user.login = :login AND participation.id = :participationId
                    LEFT JOIN participation.exercise exercise
                    LEFT JOIN exercise.course course
                    LEFT JOIN exercise.exerciseGroup.exam.course examCourse
                WHERE (course IS NOT NULL AND EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user AND ucr.course = course AND ucr.role IN :roles))
                    OR (examCourse IS NOT NULL AND EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user AND ucr.course = examCourse AND ucr.role IN :roles))
            )
            """)
    boolean existsByLoginInParticipationWithMinRole(@Param("login") String login, @Param("participationId") long participationId, @Param("roles") Collection<CourseRole> roles);

    default boolean isAtLeastStudentInParticipation(String login, long participationId) {
        return existsByLoginInParticipationWithMinRole(login, participationId, CourseRole.valuesAtLeast(CourseRole.STUDENT));
    }

    default boolean isAtLeastTeachingAssistantInParticipation(String login, long participationId) {
        return existsByLoginInParticipationWithMinRole(login, participationId, CourseRole.valuesAtLeast(CourseRole.TEACHING_ASSISTANT));
    }

    default boolean isAtLeastEditorInParticipation(String login, long participationId) {
        return existsByLoginInParticipationWithMinRole(login, participationId, CourseRole.valuesAtLeast(CourseRole.EDITOR));
    }

    default boolean isAtLeastInstructorInParticipation(String login, long participationId) {
        return existsByLoginInParticipationWithMinRole(login, participationId, CourseRole.valuesAtLeast(CourseRole.INSTRUCTOR));
    }

    /**
     * Checks whether the user has at least one of the roles in the course of the lecture unit.
     * <p>
     * This is one plain join that starts at the lecture unit, so that PostgreSQL looks up the single role row of the user by its primary key. The same check written
     * as a user joined to the lecture without a join condition plus a correlated {@code EXISTS} was planned as a semi-join that sorted and de-duplicated the whole
     * {@code user_course_role} table (2.2 s on 2.5 million rows, against 0.1 ms for this form).
     *
     * @param login         the login of the user
     * @param lectureUnitId the id of the lecture unit
     * @param roles         the roles that grant access, normally the given role and all roles above it
     * @return true if the user has one of the roles in the course of the lecture unit
     */
    @Query("""
            SELECT EXISTS (
                FROM LectureUnit lectureUnit
                    INNER JOIN lectureUnit.lecture lecture
                    INNER JOIN UserCourseRole ucr ON ucr.course.id = lecture.course.id
                    INNER JOIN ucr.user user
                WHERE lectureUnit.id = :lectureUnitId
                    AND user.login = :login
                    AND ucr.role IN :roles
            )
            """)
    boolean existsByLoginInLectureUnitWithMinRole(@Param("login") String login, @Param("lectureUnitId") long lectureUnitId, @Param("roles") Collection<CourseRole> roles);

    default boolean isAtLeastStudentInLectureUnit(String login, long lectureUnitId) {
        return existsByLoginInLectureUnitWithMinRole(login, lectureUnitId, CourseRole.valuesAtLeast(CourseRole.STUDENT));
    }

    default boolean isAtLeastTeachingAssistantInLectureUnit(String login, long lectureUnitId) {
        return existsByLoginInLectureUnitWithMinRole(login, lectureUnitId, CourseRole.valuesAtLeast(CourseRole.TEACHING_ASSISTANT));
    }

    default boolean isAtLeastEditorInLectureUnit(String login, long lectureUnitId) {
        return existsByLoginInLectureUnitWithMinRole(login, lectureUnitId, CourseRole.valuesAtLeast(CourseRole.EDITOR));
    }

    default boolean isAtLeastInstructorInLectureUnit(String login, long lectureUnitId) {
        return existsByLoginInLectureUnitWithMinRole(login, lectureUnitId, CourseRole.valuesAtLeast(CourseRole.INSTRUCTOR));
    }

    /**
     * Checks whether the user has at least one of the roles in the course of the lecture, with the same single join as {@link #existsByLoginInLectureUnitWithMinRole}.
     *
     * @param login     the login of the user
     * @param lectureId the id of the lecture
     * @param roles     the roles that grant access, normally the given role and all roles above it
     * @return true if the user has one of the roles in the course of the lecture
     */
    @Query("""
            SELECT EXISTS (
                FROM Lecture lecture
                    INNER JOIN UserCourseRole ucr ON ucr.course.id = lecture.course.id
                    INNER JOIN ucr.user user
                WHERE lecture.id = :lectureId
                    AND user.login = :login
                    AND ucr.role IN :roles
            )
            """)
    boolean existsByLoginInLectureWithMinRole(@Param("login") String login, @Param("lectureId") long lectureId, @Param("roles") Collection<CourseRole> roles);

    default boolean isAtLeastStudentInLecture(String login, long lectureId) {
        return existsByLoginInLectureWithMinRole(login, lectureId, CourseRole.valuesAtLeast(CourseRole.STUDENT));
    }

    default boolean isAtLeastTeachingAssistantInLecture(String login, long lectureId) {
        return existsByLoginInLectureWithMinRole(login, lectureId, CourseRole.valuesAtLeast(CourseRole.TEACHING_ASSISTANT));
    }

    default boolean isAtLeastEditorInLecture(String login, long lectureId) {
        return existsByLoginInLectureWithMinRole(login, lectureId, CourseRole.valuesAtLeast(CourseRole.EDITOR));
    }

    default boolean isAtLeastInstructorInLecture(String login, long lectureId) {
        return existsByLoginInLectureWithMinRole(login, lectureId, CourseRole.valuesAtLeast(CourseRole.INSTRUCTOR));
    }

    /** The owner of a calendar subscription. The administrator flag classifies the account and does not depend on the current request. */
    record CalendarSubscriber(long id, String login, boolean administrator) {
    }

    @Query("""
            SELECT subscriber.id, subscriber.login,
                CASE WHEN :#{T(de.tum.cit.aet.artemis.account.domain.Authority).ADMIN_AUTHORITY} MEMBER OF subscriber.authorities
                    OR :#{T(de.tum.cit.aet.artemis.account.domain.Authority).SUPER_ADMIN_AUTHORITY} MEMBER OF subscriber.authorities THEN TRUE ELSE FALSE END
            FROM CalendarSubscriptionTokenStore store
                JOIN store.user subscriber
            WHERE store.token = :token
            """)
    Optional<CalendarSubscriber> findCalendarSubscriberByToken(@Param("token") String token);

    /**
     * Get the IDs of all users flagged as test users.
     * <p>
     * Statistics that count active users have to ignore test users. Joining {@code jhi_user} into those aggregations
     * only to evaluate the flag makes the optimizer abandon the selective {@code submission_date} range scan, so the
     * (small) set of test user ids is fetched separately and applied in Java instead. Soft-deleted test users are
     * included: they must never be counted as active either.
     *
     * @return the ids of all users whose {@code isTestUser} flag is set
     */
    @Query("""
            SELECT u.id
            FROM User u
            WHERE u.isTestUser = TRUE
            """)
    Set<Long> findAllTestUserIds();

    /**
     * Get the IDs of users who have submitted at least one submission since the given date.
     * Excludes users flagged as test users, i.e. those whose {@code isTestUser} flag is set. That flag is managed
     * explicitly (admins can set or clear it independently of the login), so this no longer depends on the login
     * containing 'test'.
     * <p>
     * This is used as the first step in the optimized active students count:
     * 1. Get active user IDs (this query)
     * 2. Count users by group, filtering to only active user IDs
     *
     * @param activeSince the date after which a submission counts as active
     * @return a set of user IDs who have submitted since activeSince
     */
    @Query("""
            SELECT DISTINCT p.student.id
            FROM StudentParticipation p
                JOIN p.submissions s
                JOIN p.student u
            WHERE s.submissionDate >= :activeSince
                AND u.isTestUser = FALSE
            """)
    Set<Long> findActiveUserIdsSince(@Param("activeSince") ZonedDateTime activeSince);

    /**
     * Count non-deleted students per course, filtering to only the specified user IDs.
     * Used as the second step in the optimized active students count,
     * after getting active user IDs via {@link #findActiveUserIdsSince}.
     *
     * @param courseIds the set of course ids to count students for
     * @param userIds   the set of user IDs to count (typically active users)
     * @return a list of CourseRoleCountDTO with course id and count of matching students
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.core.dto.CourseRoleCountDTO(ucr.course.id, ucr.role, COUNT(DISTINCT ucr.user))
            FROM UserCourseRole ucr
            WHERE ucr.course.id IN :courseIds
                AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
                AND ucr.user.id IN :userIds
                AND ucr.user.deleted = FALSE
            GROUP BY ucr.course.id, ucr.role
            """)
    List<CourseRoleCountDTO> countStudentsByCourseIdsAndUserIds(@Param("courseIds") Set<Long> courseIds, @Param("userIds") Set<Long> userIds);

    /**
     * Returns a page of users in the given course that have the given role, matching the search term and sort from {@code search}.
     *
     * @param pageable the page to return; must be unsorted, since the sort comes from {@code search}
     * @param search   search term and sort info (its page fields are not read)
     * @param courseId the ID of the course
     * @param role     the {@link CourseRole} to filter by
     * @return page of matching users
     */
    default Page<UserContactDTO> searchUsersInCourseRole(Pageable pageable, PagedSearchDTO search, long courseId, CourseRole role) {
        // orderByColumn() applies the sort as a query.orderBy() side effect, so the Pageable itself stays unsorted.
        Specification<User> spec = notSoftDeleted().and(inCourseWithRole(courseId, role)).and(searchByLoginNameEmailOrRegistrationNumber(search.searchTerm()))
                .and(orderByColumn(search.sortedColumn(), search.sortingOrder()));
        return findBy(spec, query -> query.as(UserContactDTO.class).page(pageable));
    }

    @Query("""
            SELECT u.id, COUNT(r.role) > 0, COUNT(r.role) FILTER (WHERE r.role IN :staffRoles) > 0,
                   COUNT(r.role) FILTER (WHERE r.role = de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR) > 0
            FROM User u
                LEFT JOIN UserCourseRole r ON r.user = u AND r.course.id = :courseId
            WHERE u.login = :login
            GROUP BY u.id
            """)
    Optional<CourseViewerDTO> findCourseViewer(String login, long courseId, Collection<CourseRole> staffRoles);
}
