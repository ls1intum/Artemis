package de.tum.cit.aet.artemis.account.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.UserSession;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface UserSessionRepository extends ArtemisJpaRepository<UserSession, String> {

    boolean existsByIdAndEndedAtIsNullAndExpiresAtAfter(String id, Instant now);

    /**
     * The same legacy cookie can be renewed on several nodes. Only the first renewal may create a row.
     * A later one must leave any recorded logout intact.
     *
     * @param id         the digest of the original token
     * @param userId     the account that owns the session
     * @param createdAt  the original login time
     * @param expiresAt  when the renewed token expires
     * @param clientName the browser or app, or {@code null} if it was not recognised
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            INSERT INTO UserSession (id, userId, createdAt, expiresAt, clientName)
                VALUES (:id, :userId, :createdAt, :expiresAt, :clientName)
                ON CONFLICT (id) DO NOTHING
            """)
    void insertLegacySessionIfAbsent(@Param("id") String id, @Param("userId") long userId, @Param("createdAt") Instant createdAt, @Param("expiresAt") Instant expiresAt,
            @Nullable @Param("clientName") String clientName);

    List<UserSession> findAllByUserIdAndEndedAtIsNullAndExpiresAtAfterOrderByCreatedAtDesc(long userId, Instant now);

    /**
     * Keeps a session until a renewed token expires. Several requests can renew the same token, so this never shortens the session.
     *
     * @param id        the session
     * @param expiresAt when the renewed token expires
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE UserSession session
            SET session.expiresAt = :expiresAt
            WHERE session.id = :id
                AND session.expiresAt < :expiresAt
            """)
    void extendById(@Param("id") String id, @Param("expiresAt") Instant expiresAt);

    /**
     * Ends a session. A session that has already ended keeps its original end.
     *
     * @param id  the session
     * @param now the moment it ends
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE UserSession session
            SET session.endedAt = :now
            WHERE session.id = :id
                AND session.endedAt IS NULL
            """)
    void endById(@Param("id") String id, @Param("now") Instant now);

    /**
     * Ends all sessions of a user.
     *
     * @param userId the user
     * @param now    the moment they end
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE UserSession session
            SET session.endedAt = :now
            WHERE session.userId = :userId
                AND session.endedAt IS NULL
            """)
    void endAllByUserId(@Param("userId") long userId, @Param("now") Instant now);

    /**
     * Ends all sessions of a user except one.
     *
     * @param userId        the user
     * @param keptSessionId the session that stays active
     * @param now           the moment the others end
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE UserSession session
            SET session.endedAt = :now
            WHERE session.userId = :userId
                AND session.id <> :keptSessionId
                AND session.endedAt IS NULL
            """)
    void endOthersByUserId(@Param("userId") long userId, @Param("keptSessionId") String keptSessionId, @Param("now") Instant now);

    @Query("""
            SELECT session.id
            FROM UserSession session
            WHERE session.userId = :userId
                AND session.endedAt IS NOT NULL
            """)
    Set<String> findIdsOfEndedByUserId(@Param("userId") long userId);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            DELETE FROM UserSession session
            WHERE session.userId = :userId
            """)
    void deleteAllByUserId(@Param("userId") long userId);

    /**
     * Finds the sessions that ended or expired.
     *
     * @param now the current time
     * @return the ids of the sessions
     */
    @Query("""
            SELECT session.id
            FROM UserSession session
            WHERE session.expiresAt < :now
                OR session.endedAt IS NOT NULL
            """)
    Set<String> findIdsOfEndedOrExpired(@Param("now") Instant now);

    /**
     * Deletes the sessions whose tokens have all expired.
     *
     * @param now the current time
     * @return the number of deleted sessions
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            DELETE FROM UserSession session
            WHERE session.expiresAt < :now
            """)
    int deleteExpired(@Param("now") Instant now);
}
