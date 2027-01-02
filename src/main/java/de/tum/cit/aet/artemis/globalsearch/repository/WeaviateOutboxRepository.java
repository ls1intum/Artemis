package de.tum.cit.aet.artemis.globalsearch.repository;

import java.time.ZonedDateTime;
import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.globalsearch.config.WeaviateEnabled;
import de.tum.cit.aet.artemis.globalsearch.domain.WeaviateOutboxEntry;
import de.tum.cit.aet.artemis.globalsearch.domain.WeaviateOutboxOrigin;
import de.tum.cit.aet.artemis.globalsearch.dto.WeaviateOutboxBacklogDTO;

/**
 * Spring Data JPA repository for {@link WeaviateOutboxEntry}.
 * <p>
 * The enqueue side ({@code SearchableEntityWeaviateService}) only calls {@code save}. The dispatcher on the
 * scheduling node reads due rows with {@link #findDueLiveForDispatch(ZonedDateTime, int)} and deletes them once
 * their Weaviate write is confirmed.
 */
@Conditional(WeaviateEnabled.class)
@Lazy
@Repository
public interface WeaviateOutboxRepository extends ArtemisJpaRepository<WeaviateOutboxEntry, Long> {

    /**
     * Reads due outbox rows written for user actions ({@code LIVE}), oldest enqueue first. The dispatcher applies these
     * before any background row. This is a plain read with no {@code FOR UPDATE}: the dispatcher runs on the single
     * scheduling node, so there is no concurrent claimer to lock rows against, and the read is not held in a transaction
     * across the Weaviate write. Rows whose backoff has not elapsed ({@code next_attempt_at > now}) are excluded.
     *
     * @param now   the current time; rows with {@code next_attempt_at <= now} are eligible
     * @param limit the maximum number of rows to read in one batch
     * @return the due rows, detached
     */
    @Query(value = """
            SELECT *
            FROM weaviate_outbox
            WHERE next_attempt_at <= :now
                AND origin = 'LIVE'
            ORDER BY id ASC
            LIMIT :limit
            """, nativeQuery = true)
    List<WeaviateOutboxEntry> findDueLiveForDispatch(@Param("now") ZonedDateTime now, @Param("limit") int limit);

    /**
     * Reads due outbox rows written by reconcile passes, oldest enqueue first. The dispatcher applies them in small,
     * budgeted steps after all due {@code LIVE} rows. See {@link #findDueLiveForDispatch} for the read semantics.
     *
     * @param now   the current time; rows with {@code next_attempt_at <= now} are eligible
     * @param limit the maximum number of rows to read in one step
     * @return the due rows, detached
     */
    @Query(value = """
            SELECT *
            FROM weaviate_outbox
            WHERE next_attempt_at <= :now
                AND origin <> 'LIVE'
            ORDER BY id ASC
            LIMIT :limit
            """, nativeQuery = true)
    List<WeaviateOutboxEntry> findDueBackgroundForDispatch(@Param("now") ZonedDateTime now, @Param("limit") int limit);

    /**
     * Whether a row is already queued for {@code (entityType, entityId)}. Rows are deleted once their write is
     * confirmed, so any row that exists is still pending.
     * <p>
     * A reconcile pass checks this before enqueueing so it does not pile duplicates onto an entity that is
     * already waiting, which matters most while a large backlog drains slowly. The check is best effort: two
     * passes can race and both enqueue. That is harmless, because the dispatcher re-derives current state at
     * apply time and a duplicate simply writes the same thing twice.
     *
     * @param entityType the {@code SearchableEntitySchema.TypeValues} discriminator
     * @param entityId   the database id of the entity
     * @return {@code true} if a row for this entity is already queued
     */
    boolean existsByEntityTypeAndEntityId(String entityType, Long entityId);

    /**
     * Counts the queued rows of one origin, due or backing off, and finds the enqueue time of the oldest. The dispatcher uses it to notice a queue that does not shrink.
     * One query reads both, so the rows of the origin are visited once.
     *
     * @param origin the origin of the rows
     * @return the number of queued rows and the enqueue time of the oldest, which is {@code null} if no row is queued
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.globalsearch.dto.WeaviateOutboxBacklogDTO(COUNT(e), MIN(e.createdAt))
            FROM WeaviateOutboxEntry e
            WHERE e.origin = :origin
            """)
    WeaviateOutboxBacklogDTO findBacklogByOrigin(@Param("origin") WeaviateOutboxOrigin origin);

    /**
     * Deletes outbox rows for {@code (entityType, entityId)} with an id below {@code appliedId}. Called after a
     * per-entity write is confirmed so an older row deferred by backoff cannot retry and overwrite it
     * (latest-wins). {@code flushAutomatically} writes any pending same-entity change before the delete runs.
     *
     * @param entityType the {@code SearchableEntitySchema.TypeValues} discriminator
     * @param entityId   the database id of the entity
     * @param appliedId  the id of the row just applied; rows with a smaller id are removed
     */
    @Transactional // ok because of the modifying delete
    @Modifying(flushAutomatically = true)
    @Query("""
            DELETE FROM WeaviateOutboxEntry e
            WHERE e.entityType = :entityType AND e.entityId = :entityId AND e.id < :appliedId
            """)
    void deleteSupersededByEntity(@Param("entityType") String entityType, @Param("entityId") Long entityId, @Param("appliedId") Long appliedId);

    /**
     * Deletes one row, once its write is confirmed or a newer write replaced it. Does nothing if the row is already gone.
     *
     * @param id the id of the row
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM WeaviateOutboxEntry e
            WHERE e.id = :id
            """)
    void deleteRow(@Param("id") long id);
}
