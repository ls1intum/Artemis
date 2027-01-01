package de.tum.cit.aet.artemis.account.test_repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.transaction.Transactional;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;

@Lazy
@Repository
@Primary
public interface UserTestRepository extends UserRepository {

    @Query("""
            SELECT user.id
            FROM User user
            WHERE user.deleted = FALSE
            """)
    List<Long> findUserIdsByDeletedIsFalse(Pageable pageable);

    @Query("""
            SELECT COUNT(user)
            FROM User user
            WHERE user.deleted = FALSE
            """)
    long countUsersByDeletedIsFalse();

    /**
     * Retrieves a paginated list of {@link User} entities that are not marked as deleted,
     * with their associated course roles.
     *
     * @param pageable the pagination information.
     * @return a paginated list of {@link User} entities that are not marked as deleted. If no entities are found, returns an empty page.
     */
    default Page<User> findAllWithCourseRolesByDeletedIsFalse(Pageable pageable) {
        List<Long> ids = findUserIdsByDeletedIsFalse(pageable);
        if (ids.isEmpty()) {
            return Page.empty(pageable);
        }
        List<User> users = findUsersByIdsWithCourseRolesOrdered(ids);
        long total = countUsersByDeletedIsFalse();
        return new PageImpl<>(users, pageable, total);
    }

    @Query("""
            SELECT DISTINCT user
            FROM User user
                LEFT JOIN FETCH user.courseRoles
            WHERE user.id IN :ids
            ORDER BY user.firstName, user.lastName, user.id
            """)
    List<User> findUsersByIdsWithCourseRolesOrdered(@Param("ids") List<Long> ids);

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

    @EntityGraph(type = LOAD, attributePaths = { "learningPaths" })
    Optional<User> findOneWithLearningPathsByLogin(String login);

    @EntityGraph(type = LOAD, attributePaths = { "learningPaths" })
    Optional<User> findWithLearningPathsById(long userId);

    /**
     * Find user with eagerly loaded learning paths by its id
     *
     * @param userId the id of the user to find
     * @return the user with learning paths if it exists, else throw exception
     */
    @NonNull
    default User findWithLearningPathsByIdElseThrow(long userId) {
        return getValueElseThrow(findWithLearningPathsById(userId), userId);
    }

    @Query("""
            SELECT user
            FROM User user
            WHERE user.login LIKE CONCAT(:userPrefix, '%')
            """)
    Set<User> findAllByUserPrefix(String userPrefix);

    @Query("""
            SELECT user
            FROM User user
                LEFT JOIN FETCH user.examUsers
            WHERE user.login = :login
            """)
    Optional<User> findOneWithExamUsersByLogin(@Param("login") String login);

    /**
     * Loads users with every collection of {@link User} in a single query, for {@link #saveAllOrUpdate(List, List)}. Without a collection in this list, saving the users again
     * reads it with one query per user, which nobody notices except in the duration of the tests: almost every integration test resets its users before each test method.
     * <p>
     * Unlike the production queries, this one also finds soft-deleted users, which tests need to reset as well.
     *
     * @param logins the logins of the users to load
     * @return the stored users with all collections initialized
     */
    @EntityGraph(type = LOAD, attributePaths = { "authorities", "courseRoles", "organizations", "savedPosts", "tutorialGroupRegistrations", "completedLectureUnits",
            "competencyProgresses", "learningPaths", "examUsers", "pushNotificationDeviceConfigurations" })
    @Query("""
            SELECT user
            FROM User user
            WHERE user.login IN :logins
            """)
    Set<User> findAllWithAllCollectionsByLoginIn(@Param("logins") Set<String> logins);

    /**
     * Records the decision for cloud AI for all given users who have not decided yet. A decision that a test recorded on purpose is kept.
     *
     * @param userIds the ids of the stored users
     */
    @Transactional
    @Modifying
    @Query(value = """
            INSERT INTO user_ai_preference (user_id, selection_decision, selection_decision_date)
            SELECT id, 'CLOUD_AI', CURRENT_TIMESTAMP
            FROM jhi_user
            WHERE id IN (:userIds)
                AND id NOT IN (SELECT user_id FROM user_ai_preference)
            """, nativeQuery = true)
    void allowCloudAiForUndecidedUsers(@Param("userIds") List<Long> userIds);

    /**
     * Batch-saves new users and resets existing ones to the state of the passed-in object, see {@link #saveAllOrUpdate(List, List)}.
     *
     * @param users the list of users to persist or reset
     * @return the list of saved managed users, in input order
     */
    @Transactional
    default List<User> saveAllOrUpdate(List<User> users) {
        return saveAllOrUpdate(users, List.of());
    }

    /**
     * Batch-saves new users and resets existing ones to the state of the passed-in object. Shared accounts are only created if they are missing.
     * <p>
     * Test users are fresh Java objects with plain {@code HashSet}s for their collections. A user whose login is already stored gets the id of the stored account.
     * Saving it delegates to JPA {@code merge()}, which needs the managed entity's lazy collections to be initialised — otherwise
     * replacing an uninitialised {@code PersistentSet} queues a {@code CollectionUpdateAction} whose {@code compareTo}
     * calls {@code hasDeletes()} on a {@code null} snapshot and throws an NPE.
     * <p>
     * Warming the persistence context with those collections initialised is therefore enough, and {@code merge()} then
     * copies every field by itself. Do NOT replace this with a hand-written field-by-field copy: such a list silently
     * goes stale whenever a field is added to {@link User}, which already caused test users to keep a stale
     * {@code isTestUser} flag and disappear from statistics queries.
     *
     * @param users  the list of users to persist or reset
     * @param shared accounts that all tests share, such as the administrators; an existing one stays as it is
     * @return the list of saved managed users in input order, followed by the shared accounts that were missing
     */
    @Transactional
    default List<User> saveAllOrUpdate(List<User> users, List<User> shared) {
        Set<String> logins = Stream.concat(users.stream(), shared.stream()).map(User::getLogin).collect(Collectors.toSet());
        Map<String, User> stored = findAllWithAllCollectionsByLoginIn(logins).stream().collect(Collectors.toMap(User::getLogin, Function.identity()));
        users.stream().filter(user -> stored.containsKey(user.getLogin())).forEach(user -> adoptIdentity(user, stored.get(user.getLogin())));
        return saveAll(Stream.concat(users.stream(), shared.stream().filter(user -> !stored.containsKey(user.getLogin()))).toList());
    }

    /** Also takes over who changed the stored user and when. Otherwise, every reset would write the user, even if nothing else has changed. */
    private static void adoptIdentity(User user, User stored) {
        user.setId(stored.getId());
        ReflectionTestUtils.setField(user, "lastModifiedBy", stored.getLastModifiedBy());
        ReflectionTestUtils.setField(user, "lastModifiedDate", stored.getLastModifiedDate());
    }
}
