package de.tum.cit.aet.artemis.course.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.CourseRequest;
import de.tum.cit.aet.artemis.course.domain.CourseRequestStatus;
import de.tum.cit.aet.artemis.course.dto.CourseRequestDTO;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface CourseRequestRepository extends ArtemisJpaRepository<CourseRequest, Long> {

    @EntityGraph(type = LOAD, attributePaths = { "requester" })
    Optional<CourseRequest> findOneWithEagerRelationshipsById(long id);

    Optional<CourseRequest> findOneByShortNameIgnoreCase(String shortName);

    long countByRequesterIdAndStatus(long requesterId, CourseRequestStatus status);

    @Query(value = """
            SELECT id
            FROM course_request_name_lock
            WHERE id = 1 FOR UPDATE
            """, nativeQuery = true)
    int lockShortNames();

    @Query("""
            SELECT COUNT(r) > 0
            FROM CourseRequest r
            WHERE r.id <> :excludedId AND (LOWER(r.shortName) IN (LOWER(:primaryName), LOWER(:companionName))
                OR (r.additionalTestCourse = TRUE AND LOWER(CONCAT(:prefix, r.shortName)) = LOWER(:primaryName)))
            """)
    boolean overlapsReservedNames(@Param("excludedId") long excludedId, @Param("primaryName") String primaryName, @Param("companionName") String companionName,
            @Param("prefix") String prefix);

    /**
     * Serializes creation and renaming across users so both reserved names and the pending limit are checked before the same commit.
     *
     * @param courseRequest          the pending request to create or rename
     * @param maximumPendingRequests the number of pending requests a user may have
     * @return the saved request
     */
    @Transactional
    default CourseRequest savePendingWithReservedNames(CourseRequest courseRequest, int maximumPendingRequests) {
        lockShortNames();
        String shortName = courseRequest.getShortName();
        String companionName = courseRequest.isAdditionalTestCourse() ? CourseRequest.TEST_COURSE_SHORT_NAME_PREFIX + shortName : shortName;
        Long id = courseRequest.getId();
        if (overlapsReservedNames(id == null ? -1 : id, shortName, companionName, CourseRequest.TEST_COURSE_SHORT_NAME_PREFIX)) {
            throw new ConflictException("Another course request already reserves this short name", CourseRequest.ENTITY_NAME, "courseRequestShortNameExists");
        }
        if (id == null && countByRequesterIdAndStatus(courseRequest.getRequester().getId(), CourseRequestStatus.PENDING) >= maximumPendingRequests) {
            throw new BadRequestAlertException("There are too many course requests waiting for a decision, please wait for a decision before you send another one",
                    CourseRequest.ENTITY_NAME, "courseRequestTooManyPending");
        }
        return save(courseRequest);
    }

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CourseRequest courseRequest
            WHERE courseRequest.createdCourseId = :courseId
            """)
    void deleteAllByCreatedCourseId(@Param("courseId") long courseId);

    /**
     * Finds all course requests with the given status and their requester, ordered by creation date descending.
     *
     * @param status the status to filter by
     * @return list of course requests with the given status
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.CourseRequestDTO(cr.id, cr.title, cr.shortName, cr.semester, cr.startDate, cr.endDate, cr.testCourse, cr.gradeRelevant,
                cr.additionalTestCourse, cr.reason, cr.status, cr.createdDate, cr.processedDate, cr.decisionReason, cr.createdCourseId, cr.previousCourseId,
                requester.id, requester.login, requester.firstName, requester.lastName, requester.email)
            FROM CourseRequest cr
                JOIN cr.requester requester
            WHERE cr.status = :status
            ORDER BY cr.createdDate DESC
            """)
    List<CourseRequestDTO> findAllByStatusOrderByCreatedDateDesc(@Param("status") CourseRequestStatus status);

    /**
     * Finds all decided (non-pending) course requests with pagination, ordered by processed date descending.
     *
     * @param status   the status to exclude (PENDING)
     * @param pageable pagination information
     * @return page of decided course requests with their requester
     */
    @Query(value = """
            SELECT new de.tum.cit.aet.artemis.course.dto.CourseRequestDTO(cr.id, cr.title, cr.shortName, cr.semester, cr.startDate, cr.endDate, cr.testCourse, cr.gradeRelevant,
                cr.additionalTestCourse, cr.reason, cr.status, cr.createdDate, cr.processedDate, cr.decisionReason, cr.createdCourseId, cr.previousCourseId,
                requester.id, requester.login, requester.firstName, requester.lastName, requester.email)
            FROM CourseRequest cr
                JOIN cr.requester requester
            WHERE cr.status <> :status
            ORDER BY cr.processedDate DESC
            """, countQuery = """
            SELECT COUNT(cr)
            FROM CourseRequest cr
            WHERE cr.status <> :status
            """)
    Page<CourseRequestDTO> findAllByStatusNotOrderByProcessedDateDesc(@Param("status") CourseRequestStatus status, Pageable pageable);
}
