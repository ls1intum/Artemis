package de.tum.cit.aet.artemis.admin.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.admin.domain.PersistentAuditEvent;
import de.tum.cit.aet.artemis.admin.dto.AuditLogEventDTO;
import de.tum.cit.aet.artemis.admin.dto.AuditLogEventRowDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA repository for the PersistentAuditEvent entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface PersistenceAuditEventRepository extends ArtemisJpaRepository<PersistentAuditEvent, Long> {

    @Query("""
            SELECT event.id, event.auditEventDate, event.principal, event.auditEventType, KEY(dataEntry), dataEntry
            FROM PersistentAuditEvent event
                LEFT JOIN event.data dataEntry
            WHERE event.principal = :principal
                AND event.auditEventDate > :after
                AND event.auditEventType = :type
            """)
    List<AuditLogEventRowDTO> findRowsByPrincipalAndAuditEventDateAfterAndAuditEventType(@Param("principal") String principal, @Param("after") Instant after,
            @Param("type") String type);

    default List<AuditLogEventDTO> findByPrincipalAndAuditEventDateAfterAndAuditEventType(String principal, Instant after, String type) {
        return AuditLogEventDTO.of(findRowsByPrincipalAndAuditEventDateAfterAndAuditEventType(principal, after, type));
    }

    @Query("""
            SELECT event.id, event.auditEventDate, event.principal, event.auditEventType, KEY(dataEntry), dataEntry
            FROM PersistentAuditEvent event
                LEFT JOIN event.data dataEntry
            WHERE event.principal = :principal
                AND event.auditEventDate > :after
            """)
    List<AuditLogEventRowDTO> findRowsByPrincipalAndAuditEventDateAfter(@Param("principal") String principal, @Param("after") Instant after);

    default List<AuditLogEventDTO> findByPrincipalAndAuditEventDateAfter(String principal, Instant after) {
        return AuditLogEventDTO.of(findRowsByPrincipalAndAuditEventDateAfter(principal, after));
    }

    /**
     * Finds a bounded page of expired event ids, oldest first, so pruning can run in batches. Batching matters because
     * the log was never pruned before, so the first run has to clear a backlog that may span years; deleting all of it in
     * one transaction would hold locks for a long time and bloat the undo log. Oldest first so that repeated runs make
     * monotonic progress instead of revisiting the same rows.
     * <p>
     * No type filter is needed: after the audit log split this table holds only authentication events, all of which share
     * the general retention period.
     *
     * @param before   only events strictly older than this are returned
     * @param pageable bounds the batch size
     * @return ids of expired events, oldest first
     */
    @Query("""
            SELECT event.id
            FROM PersistentAuditEvent event
            WHERE event.auditEventDate < :before
            ORDER BY event.auditEventDate ASC
            """)
    List<Long> findExpiredIds(@Param("before") Instant before, Pageable pageable);

    @Query("""
            SELECT p.id
            FROM PersistentAuditEvent p
            WHERE p.auditEventDate BETWEEN :fromDate AND :toDate
            """)
    List<Long> findIdsByAuditEventDateBetween(@Param("fromDate") Instant fromDate, @Param("toDate") Instant toDate, Pageable pageable);

    @Query("""
            SELECT event.id, event.auditEventDate, event.principal, event.auditEventType, KEY(dataEntry), dataEntry
            FROM PersistentAuditEvent event
                LEFT JOIN event.data dataEntry
            WHERE event.id IN :ids
            """)
    List<AuditLogEventRowDTO> findRowsByIdIn(@Param("ids") Collection<Long> ids);

    /**
     * Finds the given events with their data.
     *
     * @param ids the ids of the events
     * @return the events in the order of the ids
     */
    default List<AuditLogEventDTO> findWithDataByIdIn(List<Long> ids) {
        List<AuditLogEventDTO> events = AuditLogEventDTO.of(findRowsByIdIn(ids));
        events.sort(Comparator.comparing(event -> ids.indexOf(event.id())));
        return events;
    }

    long countByAuditEventDateBetween(Instant fromDate, Instant toDate);

    /**
     * Retrieves a paginated list of audit events that have an audit event date between the specified fromDate and toDate.
     *
     * @param fromDate the start date of the audit event date range (inclusive).
     * @param toDate   the end date of the audit event date range (inclusive).
     * @param pageable the pagination information.
     * @return a paginated list of audit events within the specified date range. If no events are found, returns an empty page.
     */
    default Page<AuditLogEventDTO> findAllWithDataByAuditEventDateBetween(Instant fromDate, Instant toDate, Pageable pageable) {
        List<Long> ids = findIdsByAuditEventDateBetween(fromDate, toDate, pageable);
        if (ids.isEmpty()) {
            // a page after the last one is empty, but the total still counts the events before it
            return pageable.isUnpaged() || pageable.getOffset() == 0 ? Page.empty(pageable) : new PageImpl<>(List.of(), pageable, countByAuditEventDateBetween(fromDate, toDate));
        }
        return new PageImpl<>(findWithDataByIdIn(ids), pageable, countByAuditEventDateBetween(fromDate, toDate));
    }

    @Query("""
            SELECT p.id
            FROM PersistentAuditEvent p
            """)
    List<Long> findAllIds(Pageable pageable);

    /**
     * Retrieves a paginated list of audit events.
     *
     * @param pageable the pagination information.
     * @return a paginated list of audit events. If no events are found, returns an empty page.
     */
    default Page<AuditLogEventDTO> findAllWithData(@NonNull Pageable pageable) {
        List<Long> ids = findAllIds(pageable);
        if (ids.isEmpty()) {
            // a page after the last one is empty, but the total still counts the events before it
            return pageable.isUnpaged() || pageable.getOffset() == 0 ? Page.empty(pageable) : new PageImpl<>(List.of(), pageable, count());
        }
        return new PageImpl<>(findWithDataByIdIn(ids), pageable, count());
    }

    @Query("""
            SELECT p.id
            FROM PersistentAuditEvent p
            WHERE p.principal IN :principals
                AND p.auditEventDate BETWEEN :fromDate AND :toDate
            """)
    List<Long> findIdsByPrincipalInAndAuditEventDateBetween(@Param("principals") Collection<String> principals, @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate, Pageable pageable);

    long countByPrincipalInAndAuditEventDateBetween(Collection<String> principals, Instant fromDate, Instant toDate);

    /**
     * Retrieves a page of the events of a principal whose date lies in the given range. The principal is matched exactly, so the query is served by the index on principal and
     * date.
     *
     * @param principals the spellings of the principal (login) to read the events of
     * @param fromDate   the start of the date range (inclusive)
     * @param toDate     the end of the date range
     * @param pageable   the pagination information
     * @return a page of events with their data, or an empty page if there are none
     */
    default Page<AuditLogEventDTO> findAllWithDataByPrincipalInAndAuditEventDateBetween(Collection<String> principals, Instant fromDate, Instant toDate, Pageable pageable) {
        List<Long> ids = findIdsByPrincipalInAndAuditEventDateBetween(principals, fromDate, toDate, pageable);
        if (ids.isEmpty()) {
            // a page after the last one is empty, but the total still counts the events before it
            return pageable.isUnpaged() || pageable.getOffset() == 0 ? Page.empty(pageable)
                    : new PageImpl<>(List.of(), pageable, countByPrincipalInAndAuditEventDateBetween(principals, fromDate, toDate));
        }
        return new PageImpl<>(findWithDataByIdIn(ids), pageable, countByPrincipalInAndAuditEventDateBetween(principals, fromDate, toDate));
    }

    @Query("""
            SELECT p.id
            FROM PersistentAuditEvent p
            WHERE p.principal IN :principals
            """)
    List<Long> findIdsByPrincipalIn(@Param("principals") Collection<String> principals, Pageable pageable);

    long countByPrincipalIn(Collection<String> principals);

    /**
     * Retrieves a page of the events of a principal. The principal is matched exactly, so the query is served by the index on principal and date.
     *
     * @param principals the spellings of the principal (login) to read the events of
     * @param pageable   the pagination information
     * @return a page of events with their data, or an empty page if there are none
     */
    default Page<AuditLogEventDTO> findAllWithDataByPrincipalIn(Collection<String> principals, Pageable pageable) {
        List<Long> ids = findIdsByPrincipalIn(principals, pageable);
        if (ids.isEmpty()) {
            // a page after the last one is empty, but the total still counts the events before it
            return pageable.isUnpaged() || pageable.getOffset() == 0 ? Page.empty(pageable) : new PageImpl<>(List.of(), pageable, countByPrincipalIn(principals));
        }
        return new PageImpl<>(findWithDataByIdIn(ids), pageable, countByPrincipalIn(principals));
    }

    /**
     * Finds one event with its data.
     *
     * @param auditEventId the id of the event
     * @return the event, or empty if there is none with this id in this log
     */
    default Optional<AuditLogEventDTO> findWithDataById(long auditEventId) {
        return findWithDataByIdIn(List.of(auditEventId)).stream().findFirst();
    }
}
