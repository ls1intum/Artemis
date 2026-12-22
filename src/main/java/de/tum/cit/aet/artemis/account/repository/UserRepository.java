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
import de.tum.cit.aet.artemis.assessment.dto.UserNameAndLoginDTO;
import de.tum.cit.aet.artemis.communication.domain.ConversationNotificationRecipientSummary;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.dto.CourseRoleCountDTO;
import de.tum.cit.aet.artemis.core.dto.PagedSearchDTO;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.dto.UserDTO;
import de.tum.cit.aet.artemis.core.dto.UserRoleDTO;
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

    @EntityGraph(type = LOAD, attributePaths = { "authorities" })
    Optional<User> findOneWithAuthoritiesByLoginAndInternal(String login, boolean internal);

    @EntityGraph(type = LOAD, attributePaths = { "authorities" })
    Optional<User> findOneWithAuthoritiesByEmailAndInternal(String email, boolean internal);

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
                CASE WHEN EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user AND ucr.course.id = :courseId
                    AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT,
                        de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                        de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)) THEN TRUE ELSE FALSE END
            )
            FROM User user
                JOIN user.courseRoles memberRole ON memberRole.course.id = :courseId
                LEFT JOIN ConversationParticipant cp ON cp.user = user AND cp.conversation.id = :conversationId
            WHERE user.deleted = FALSE
            """)
    Set<ConversationNotificationRecipientSummary> findAllNotificationRecipientsInCourseForConversation(@Param("conversationId") long conversationId,
            @Param("courseId") long courseId);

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
     * Searches for users in a course with a specific role by their login or full name.
     *
     * @param courseId    ID of the course to search within
     * @param role        the {@link CourseRole} to filter by
     * @param loginOrName Either a login (e.g. ga12abc) or name (e.g. Max Mustermann) by which to search
     * @return list of found users that match the search criteria
     */
    @Query("""
            SELECT DISTINCT user
            FROM User user
                JOIN UserCourseRole ucr ON ucr.user.id = user.id
                AND ucr.course.id = :courseId
                AND ucr.role = :role
            WHERE user.deleted = FALSE
                AND (
                    LOWER(user.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    List<User> searchByLoginOrNameInCourseWithRole(@Param("courseId") long courseId, @Param("role") CourseRole role, @Param("loginOrName") String loginOrName);

    /**
     * Searches for users by their full name in a course (any role).
     *
     * @param courseId   ID of the course in which to search
     * @param nameOfUser name (e.g. Max Mustermann) by which to search
     * @return list of found users that match the search criteria
     */
    @Query("""
            SELECT user
            FROM User user
            WHERE user.deleted = FALSE
                AND EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = user AND ucr.course.id = :courseId)
                AND LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:nameOfUser AS string)), '%')
            ORDER BY CONCAT(user.firstName, ' ', user.lastName)
            """)
    List<User> searchByNameInCourse(@Param("courseId") long courseId, @Param("nameOfUser") String nameOfUser);

    @Query("""
            SELECT DISTINCT user
            FROM User user
                JOIN ConversationParticipant conversationParticipant ON conversationParticipant.user.id = user.id
                JOIN Conversation conversation ON conversation.id = conversationParticipant.conversation.id
            WHERE user.deleted = FALSE
                AND conversation.id = :conversationId
                AND (
                    :loginOrName = ''
                    OR LOWER(user.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    List<User> findUsersByLoginOrNameInConversation(@Param("loginOrName") String loginOrName, @Param("conversationId") long conversationId, Pageable pageable);

    @Query("""
            SELECT COUNT(DISTINCT user)
            FROM User user
                JOIN ConversationParticipant conversationParticipant ON conversationParticipant.user.id = user.id
                JOIN Conversation conversation ON conversation.id = conversationParticipant.conversation.id
            WHERE user.deleted = FALSE
                AND conversation.id = :conversationId
                AND (
                    :loginOrName = ''
                    OR LOWER(user.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    long countUsersByLoginOrNameInConversation(@Param("loginOrName") String loginOrName, @Param("conversationId") long conversationId);

    /**
     * Searches for {@link User} entities by login or name within a specific conversation.
     * The results are paginated.
     *
     * @param pageable       the pagination information.
     * @param loginOrName    the login or name to search for.
     * @param conversationId the ID of the conversation to limit the search within.
     * @return a paginated list of {@link User} entities matching the search criteria. If no entities are found, returns an empty page.
     */
    default Page<User> searchAllWithCourseRolesByLoginOrNameInConversation(Pageable pageable, String loginOrName, long conversationId) {
        List<Long> ids = findUsersByLoginOrNameInConversation(loginOrName, conversationId, pageable).stream().map(DomainObject::getId).toList();
        if (ids.isEmpty()) {
            return Page.empty(pageable);
        }
        List<User> users = findUsersByIdsWithCourseRolesOrdered(ids);
        long total = countUsersByLoginOrNameInConversation(loginOrName, conversationId);
        return new PageImpl<>(users, pageable, total);
    }

    @Query("""
            SELECT user.id
            FROM User user
                JOIN ConversationParticipant cp ON cp.user.id = user.id AND cp.conversation.id = :conversationId
            WHERE user.deleted = FALSE
                AND EXISTS (
                    SELECT 1
                    FROM UserCourseRole ucr
                    WHERE ucr.user.id = user.id AND ucr.course.id = :courseId AND ucr.role IN :roles
                )
                AND (
                    :loginOrName = ''
                    OR LOWER(user.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    List<Long> findUserIdsByLoginOrNameInConversationWithCourseRoles(@Param("loginOrName") String loginOrName, @Param("conversationId") long conversationId,
            @Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles, Pageable pageable);

    @Query("""
            SELECT COUNT(DISTINCT user)
            FROM User user
                JOIN ConversationParticipant cp ON cp.user.id = user.id AND cp.conversation.id = :conversationId
                JOIN UserCourseRole ucr ON ucr.user.id = user.id AND ucr.course.id = :courseId AND ucr.role IN :roles
            WHERE user.deleted = FALSE
                AND (
                    :loginOrName = ''
                    OR LOWER(user.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    long countUsersByLoginOrNameInConversationWithCourseRoles(@Param("loginOrName") String loginOrName, @Param("conversationId") long conversationId,
            @Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles);

    /**
     * Searches for {@link User} entities by login or name within a specific conversation, filtered by their course roles.
     * The results are paginated.
     *
     * @param pageable       the pagination information.
     * @param loginOrName    the login or name to search for.
     * @param conversationId the ID of the conversation to limit the search within.
     * @param courseId       the ID of the course to filter by.
     * @param roles          the set of course roles to filter by.
     * @return a paginated list of {@link User} entities matching the search criteria. If no entities are found, returns an empty page.
     */
    default Page<User> searchAllWithCourseRolesByLoginOrNameInConversation(Pageable pageable, String loginOrName, long conversationId, long courseId, Set<CourseRole> roles) {
        // The final result ordering is applied by findUsersByIdsWithCourseRolesOrdered.
        List<Long> ids = findUserIdsByLoginOrNameInConversationWithCourseRoles(loginOrName, conversationId, courseId, roles, withStableOrder(pageable));
        if (ids.isEmpty()) {
            return Page.empty(pageable);
        }
        List<User> users = findUsersByIdsWithCourseRolesOrdered(ids);
        long total = countUsersByLoginOrNameInConversationWithCourseRoles(loginOrName, conversationId, courseId, roles);
        return new PageImpl<>(users, pageable, total);
    }

    @Query("""
            SELECT DISTINCT user
            FROM User user
                JOIN ConversationParticipant conversationParticipant ON conversationParticipant.user.id = user.id
                JOIN Conversation conversation ON conversation.id = conversationParticipant.conversation.id
            WHERE user.deleted = FALSE
                AND conversation.id = :conversationId
                AND (
                    :loginOrName = ''
                    OR LOWER(user.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                ) AND conversationParticipant.isModerator = TRUE
            """)
    List<User> findModeratorsByLoginOrNameInConversation(@Param("loginOrName") String loginOrName, @Param("conversationId") long conversationId, Pageable pageable);

    @Query("""
            SELECT COUNT(DISTINCT user)
            FROM User user
                JOIN ConversationParticipant conversationParticipant ON conversationParticipant.user.id = user.id
                JOIN Conversation conversation ON conversation.id = conversationParticipant.conversation.id
            WHERE user.deleted = FALSE
                AND conversation.id = :conversationId
                AND (
                    :loginOrName = ''
                    OR LOWER(user.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                ) AND conversationParticipant.isModerator = TRUE
            """)
    long countModeratorsByLoginOrNameInConversation(@Param("loginOrName") String loginOrName, @Param("conversationId") long conversationId);

    /**
     * Searches for channel moderator {@link User} entities by login or name within a specific conversation.
     * The results are paginated.
     *
     * @param pageable       the pagination information.
     * @param loginOrName    the login or name to search for.
     * @param conversationId the ID of the conversation to limit the search within.
     * @return a paginated list of channel moderator {@link User} entities matching the search criteria. If no entities are found, returns an empty page.
     */
    default Page<User> searchChannelModeratorsWithCourseRolesByLoginOrNameInConversation(Pageable pageable, String loginOrName, long conversationId) {
        List<Long> ids = findModeratorsByLoginOrNameInConversation(loginOrName, conversationId, pageable).stream().map(DomainObject::getId).toList();
        if (ids.isEmpty()) {
            return Page.empty(pageable);
        }
        List<User> users = findUsersByIdsWithCourseRolesOrdered(ids); // these users are moderators
        long total = countModeratorsByLoginOrNameInConversation(loginOrName, conversationId);
        return new PageImpl<>(users, pageable, total);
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

    List<User> findAllByIdIn(Collection<Long> ids);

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
            SELECT user
            FROM User user
            WHERE user.deleted = FALSE
                AND (
                    LOWER(user.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    Page<User> searchAllByLoginOrName(Pageable page, @Param("loginOrName") String loginOrName);

    /**
     * Searches for users whose login, full name, email or registration number contains the search term.
     * Used for the generic user-registration modal to find users that can be added to an entity (e.g. exam).
     * Escapes LIKE wildcard characters ({@code %}, {@code _}, {@code \}) in {@code searchTerm} before querying.
     *
     * @param page       Pageable controlling page index and size
     * @param searchTerm the search string entered by the user
     * @return a page of matching users
     */
    default Page<User> searchAllByLoginOrNameOrEmailOrRegistrationNumber(Pageable page, String searchTerm) {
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
            SELECT user
            FROM User user
            WHERE user.deleted = FALSE
                AND (
                    LOWER(user.login) LIKE %:#{#searchTerm}% ESCAPE '\\'
                    OR LOWER(CONCAT(COALESCE(user.firstName, ''), ' ', COALESCE(user.lastName, ''))) LIKE %:#{#searchTerm}% ESCAPE '\\'
                    OR LOWER(user.email) LIKE %:#{#searchTerm}% ESCAPE '\\'
                    OR LOWER(user.registrationNumber) LIKE %:#{#searchTerm}% ESCAPE '\\'
                )
            """)
    Page<User> findAllByLoginOrNameOrEmailOrRegistrationNumber(Pageable page, @Param("searchTerm") String searchTerm);

    /**
     * Searches for users whose login, full name, email or registration number contains the search term, excluding users
     * who hold a staff role (teaching assistant, editor, instructor) in the given course or have
     * admin/super-admin authority.
     * Escapes LIKE wildcard characters ({@code %}, {@code _}, {@code \}) in {@code searchTerm} before querying.
     *
     * @param page       Pageable controlling page index and size
     * @param searchTerm the search string entered by the user
     * @param courseId   the id of the course whose staff members should be excluded
     * @return a page of matching non-staff users
     */
    default Page<User> searchNonStaffByLoginOrNameOrEmailOrRegistrationNumber(Pageable page, String searchTerm, long courseId) {
        if (!StringUtils.hasText(searchTerm)) {
            return Page.empty(page);
        }
        String escaped = StringUtil.escapeForLikeLowerCase(searchTerm);
        Pageable stablePage = withStableOrder(page);
        return findAllNonStaffByLoginOrNameOrEmailOrRegistrationNumber(stablePage, escaped, courseId);
    }

    @Query("""
            SELECT user
            FROM User user
            WHERE user.deleted = FALSE
                AND (
                    LOWER(user.login) LIKE %:#{#searchTerm}% ESCAPE '\\'
                    OR LOWER(CONCAT(COALESCE(user.firstName, ''), ' ', COALESCE(user.lastName, ''))) LIKE %:#{#searchTerm}% ESCAPE '\\'
                    OR LOWER(user.email) LIKE %:#{#searchTerm}% ESCAPE '\\'
                    OR LOWER(user.registrationNumber) LIKE %:#{#searchTerm}% ESCAPE '\\'
                )
                AND NOT EXISTS (
                    SELECT 1 FROM UserCourseRole ucr
                    WHERE ucr.user.id = user.id AND ucr.course.id = :courseId
                        AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT,
                            de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                            de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
                )
                AND NOT EXISTS (
                    SELECT 1 FROM User u JOIN u.authorities a
                    WHERE u.id = user.id AND a IN (
                        :#{T(de.tum.cit.aet.artemis.account.domain.Authority).ADMIN_AUTHORITY},
                        :#{T(de.tum.cit.aet.artemis.account.domain.Authority).SUPER_ADMIN_AUTHORITY}
                    )
                )
            """)
    Page<User> findAllNonStaffByLoginOrNameOrEmailOrRegistrationNumber(Pageable page, @Param("searchTerm") String searchTerm, @Param("courseId") long courseId);

    /**
     * Appends the id to whatever order the caller asked for, so that the order is total. Two rows a query cannot tell apart are free to swap places between two executions, and
     * a page window cut by such an order can show one of them twice and the other never. The caller's own order is kept ahead of the id, which is what lets a search page
     * alphabetically rather than by id.
     *
     * @param pageable the pageable as it arrives from the caller
     * @return the same page window, ordered by the caller's sort and then by the id
     */
    private static Pageable withStableOrder(Pageable pageable) {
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
    List<Long> findUserIdsByLoginOrNameInCourse(@Param("loginOrName") String loginOrName, @Param("courseId") long courseId, Pageable pageable);

    @Query("""
            SELECT COUNT(DISTINCT user)
            FROM User user
                JOIN UserCourseRole ucr ON ucr.user.id = user.id AND ucr.course.id = :courseId
            WHERE user.deleted = FALSE
                AND (
                    LOWER(user.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    long countUserIdsByLoginOrNameInCourse(@Param("loginOrName") String loginOrName, @Param("courseId") long courseId);

    /**
     * Searches for {@link User} entities by login or name within a specific course, eager-loading their course roles.
     * The results are paginated.
     *
     * @param pageable    the pagination information.
     * @param loginOrName the login or name to search for.
     * @param courseId    the ID of the course to limit the search within.
     * @return a paginated list of {@link User} entities matching the search criteria. If no entities are found, returns an empty page.
     */
    default Page<User> searchAllWithCourseRolesByLoginOrNameInCourseAndReturnPage(Pageable pageable, String loginOrName, long courseId) {
        List<Long> userIds = findUserIdsByLoginOrNameInCourse(loginOrName, courseId, withStableOrder(pageable));
        if (userIds.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, 0);
        }
        List<User> users = findUsersByIdsWithCourseRolesOrdered(userIds);
        long total = countUserIdsByLoginOrNameInCourse(loginOrName, courseId);
        return new PageImpl<>(users, pageable, total);
    }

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
     * Searches for users by login or name within a course filtered by specific roles.
     *
     * @param pageable    the pagination information
     * @param loginOrName the login or name to search for
     * @param courseId    the ID of the course to search within
     * @param roles       the set of {@link CourseRole} values to filter by
     * @return a paginated list of matching {@link User} entities, or an empty page if none found
     */
    default Page<User> searchAllWithCourseRolesByLoginOrNameInCourse(Pageable pageable, String loginOrName, long courseId, Set<CourseRole> roles) {
        List<Long> ids = findUserIdsByLoginOrNameInCourseWithRoles(loginOrName, courseId, roles, withStableOrder(pageable));
        if (ids.isEmpty()) {
            return Page.empty(pageable);
        }
        List<User> users = findUsersByIdsWithCourseRolesOrdered(ids);
        long total = countUsersByLoginOrNameInCourseWithRoles(loginOrName, courseId, roles);
        return new PageImpl<>(users, pageable, total);
    }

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
        List<User> users = findUsersByIdsWithCourseRolesOrdered(ids);
        long total = countUsersByLoginOrNameInCourseWithRoles(loginOrName, courseId, roles);
        return new PageImpl<>(users, pageable, total).map(UserDTO::new);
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
    List<Long> findUserIdsByLoginOrNameInCourseWithRolesNotUserId(@Param("loginOrName") String loginOrName, @Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles,
            @Param("idOfUser") long idOfUser, Pageable pageable);

    @Query("""
            SELECT COUNT(DISTINCT user)
            FROM User user
                JOIN UserCourseRole ucr ON ucr.user.id = user.id
                AND ucr.course.id = :courseId
                AND ucr.role IN :roles
            WHERE user.deleted = FALSE
                AND user.id <> :idOfUser
                AND (
                    LOWER(user.login) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(user.firstName, ' ', user.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    long countUsersByLoginOrNameInCourseWithRolesNotUserId(@Param("loginOrName") String loginOrName, @Param("courseId") long courseId, @Param("roles") Set<CourseRole> roles,
            @Param("idOfUser") long idOfUser);

    @Query("""
            SELECT DISTINCT user
            FROM User user
                LEFT JOIN FETCH user.courseRoles
            WHERE user.id IN :ids
            ORDER BY user.firstName, user.lastName, user.id
            """)
    List<User> findUsersByIdsWithCourseRolesOrdered(@Param("ids") List<Long> ids);

    /**
     * Searches for {@link User} entities by login or name within a specific course, filtered by course roles,
     * excluding a specific user. The results are paginated.
     *
     * @param pageable    the pagination information.
     * @param loginOrName the login or name to search for.
     * @param courseId    the ID of the course to limit the search within.
     * @param roles       the set of course roles to filter by.
     * @param idOfUser    the ID of the user to exclude from the results.
     * @return a paginated list of {@link User} entities matching the search criteria. If no entities are found, returns an empty page.
     */
    default Page<User> searchAllWithCourseRolesByLoginOrNameInCourseNotUserId(Pageable pageable, String loginOrName, long courseId, Set<CourseRole> roles, long idOfUser) {
        List<Long> ids = findUserIdsByLoginOrNameInCourseWithRolesNotUserId(loginOrName, courseId, roles, idOfUser, withStableOrder(pageable));
        if (ids.isEmpty()) {
            return Page.empty(pageable);
        }
        List<User> users = findUsersByIdsWithCourseRolesOrdered(ids);
        return new PageImpl<>(users, pageable, countUsersByLoginOrNameInCourseWithRolesNotUserId(loginOrName, courseId, roles, idOfUser));
    }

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

        return findAll(specification, sorted).map(user -> {
            user.setVisibleRegistrationNumber();
            return new UserDTO(user);
        });
    }

    /**
     * Search for all users by login or name
     *
     * @param pageable    Pageable configuring paginated access (e.g. to limit the number of records returned)
     * @param loginOrName Search query that will be searched for in login and name field
     * @return all users matching search criteria
     */
    default Page<UserDTO> searchAllUsersByLoginOrName(Pageable pageable, String loginOrName) {
        Page<User> users = searchAllByLoginOrName(pageable, loginOrName);
        return users.map(UserDTO::new);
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
            SELECT u.id, u.login, u.email, u.langKey, u.firstName, u.lastName, u.isTestUser
            FROM User u
            WHERE u.deleted = FALSE
                AND EXISTS (
                    SELECT 1 FROM UserCourseRole r
                    WHERE r.user = u AND r.course.id = :courseId AND r.role IN :roles
                )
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
     * Counts non-deleted users for all roles of a course and sets the counts on the course object.
     *
     * @param course the course to set user counts for
     */
    default void setUserCountsForCourse(Course course) {
        setUserCountsForCourses(List.of(course));
    }

    /**
     * Counts non-deleted users for all roles of multiple courses and sets the counts on each course object.
     * Uses a single query for all courses and all roles combined.
     *
     * @param courses the courses to set user counts for
     */
    default void setUserCountsForCourses(List<Course> courses) {
        Set<Long> courseIds = courses.stream().map(Course::getId).collect(Collectors.toSet());
        Map<Long, Map<CourseRole, Long>> countMap = countAllRolesByCourseIds(courseIds).stream()
                .collect(Collectors.groupingBy(CourseRoleCountDTO::courseId, Collectors.toMap(CourseRoleCountDTO::role, CourseRoleCountDTO::count)));

        for (Course course : courses) {
            var roleCounts = countMap.getOrDefault(course.getId(), Map.of());
            course.setNumberOfStudents(roleCounts.getOrDefault(CourseRole.STUDENT, 0L));
            course.setNumberOfTeachingAssistants(roleCounts.getOrDefault(CourseRole.TEACHING_ASSISTANT, 0L));
            course.setNumberOfEditors(roleCounts.getOrDefault(CourseRole.EDITOR, 0L));
            course.setNumberOfInstructors(roleCounts.getOrDefault(CourseRole.INSTRUCTOR, 0L));
        }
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
                    INNER JOIN Participation participation ON user.login = :login AND participation.id = :participationId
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

    @Query("""
            SELECT jhiUser
            FROM CalendarSubscriptionTokenStore store
                JOIN store.user jhiUser
                LEFT JOIN FETCH jhiUser.authorities
            WHERE store.token = :token
            """)
    Optional<User> findOneWithAuthoritiesByCalendarSubscriptionToken(@Param("token") String token);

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
     * @return page of matching {@link User} entities
     */
    default Page<User> searchUsersInCourseRole(Pageable pageable, PagedSearchDTO search, long courseId, CourseRole role) {
        // orderByColumn() applies the sort as a query.orderBy() side effect, so the Pageable itself stays unsorted.
        Specification<User> spec = notSoftDeleted().and(inCourseWithRole(courseId, role)).and(searchByLoginNameEmailOrRegistrationNumber(search.searchTerm()))
                .and(orderByColumn(search.sortedColumn(), search.sortingOrder()));
        return findAll(spec, pageable);
    }
}
