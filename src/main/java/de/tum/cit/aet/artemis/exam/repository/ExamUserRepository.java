package de.tum.cit.aet.artemis.exam.repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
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

import de.tum.cit.aet.artemis.core.dto.PagedSearchDTO;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.dto.UserForRegistrationDTO;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.core.util.StringUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.dto.ExamStudentDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamUserAttendanceCheckDTO;
import de.tum.cit.aet.artemis.exam.dto.ExportExamUserDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamSeatDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamUserAttendanceDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionStudentLocationDTO;

@Conditional(ExamEnabled.class)
@Lazy
@Repository
public interface ExamUserRepository extends ArtemisJpaRepository<ExamUser, Long>, JpaSpecificationExecutor<ExamUser> {

    /**
     * Sets the planned room and seat of a registration and nothing else. Saving the registration instead would write all its columns, including those of the attendance check,
     * from a copy that may be outdated by the time it is written.
     *
     * @param examUserId the id of the registration
     * @param room       the planned room, or null to keep the current room
     * @param seat       the planned seat, or null to keep the current seat
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE ExamUser eu
            SET eu.plannedRoom = COALESCE(:room, eu.plannedRoom),
                eu.plannedSeat = COALESCE(:seat, eu.plannedSeat)
            WHERE eu.id = :examUserId
            """)
    void updatePlannedRoomAndSeat(@Param("examUserId") long examUserId, @Param("room") String room, @Param("seat") String seat);

    @Query("""
            SELECT eu
            FROM ExamUser eu
            WHERE eu.exam.id = :examId
                AND eu.user.id = :userId
            """)
    Optional<ExamUser> findByExamIdAndUserId(@Param("examId") long examId, @Param("userId") long userId);

    @EntityGraph(attributePaths = "user")
    List<ExamUser> findByExamIdAndUserIdIn(long examId, List<Long> userIds);

    @EntityGraph(type = LOAD, attributePaths = { "exam" })
    Optional<ExamUser> findWithExamById(long examUserId);

    List<ExamUser> findAllByExamId(long examId);

    /**
     * Get the ids of the users registered for an exam, without loading the users themselves.
     * <p>
     * Generating student exams only needs to know which students to create one for. Reading it through
     * {@code exam.getExamUsers()} instead loads an {@link ExamUser} per student, and its {@code user} association is
     * eager, so a 4000 student exam issued 4000 selects to assemble a set of ids.
     *
     * @param examId the exam to query for
     * @return the ids of the registered users
     */
    @Query("""
            SELECT eu.user.id
            FROM ExamUser eu
            WHERE eu.exam.id = :examId
                AND eu.user.id IS NOT NULL
            """)
    Set<Long> findUserIdsByExamId(@Param("examId") long examId);

    @Query("""
            SELECT eu.id, u.login, u.firstName, u.lastName, u.registrationNumber, eu.studentImagePath, eu.didCheckImage,
                   eu.didCheckName, eu.didCheckRegistrationNumber, eu.didCheckLogin, eu.signingImagePath,
                   eu.plannedRoom, eu.plannedSeat, eu.actualRoom, eu.actualSeat
            FROM ExamUser eu
                JOIN eu.user u
            WHERE eu.exam.id = :examId
            """)
    List<ExamUserAttendanceDTO> findForAttendanceByExamId(long examId);

    /**
     * Gets the identifiers and the planned and actual room and seat of every student registered for an exam, without loading the entities.
     *
     * @param examId the exam to query for
     * @return one location per registered student
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionStudentLocationDTO(
                u.login,
                u.firstName,
                u.lastName,
                u.registrationNumber,
                eu.plannedRoom,
                eu.plannedSeat,
                eu.actualRoom,
                eu.actualSeat
            )
            FROM ExamUser eu
                JOIN eu.user u
            WHERE eu.exam.id = :examId
            """)
    List<ExamSupervisionStudentLocationDTO> findSupervisionLocationsByExamId(@Param("examId") long examId);

    /**
     * Gets the identifiers and the planned and actual room and seat of the students whose planned or actual room of an exam contains the given key, without loading the
     * entities. The result is a superset of the students seated in that room: SQL trims only spaces, so the caller decides the effective room with the same rule as for
     * the room counts.
     *
     * @param examId      the id of the exam to query for
     * @param roomPattern the trimmed, lowercased room number between two {@code %}, with {@code \}, {@code %} and {@code _} escaped by a backslash
     * @return one location per student whose planned or actual room matches the pattern
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionStudentLocationDTO(
                u.login,
                u.firstName,
                u.lastName,
                u.registrationNumber,
                eu.plannedRoom,
                eu.plannedSeat,
                eu.actualRoom,
                eu.actualSeat
            )
            FROM ExamUser eu
                JOIN eu.user u
            WHERE eu.exam.id = :examId
                AND (LOWER(eu.actualRoom) LIKE :roomPattern ESCAPE '\\' OR LOWER(eu.plannedRoom) LIKE :roomPattern ESCAPE '\\')
            """)
    List<ExamSupervisionStudentLocationDTO> findSupervisionLocationCandidatesByExamIdAndRoomPattern(@Param("examId") long examId, @Param("roomPattern") String roomPattern);

    List<ExamUser> findAllByUserId(long userId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.ExamUserAttendanceCheckDTO(
                examUser.id,
                examUser.studentImagePath,
                examUser.user.login,
                examUser.user.registrationNumber,
                examUser.signingImagePath,
                studentExams.started,
                studentExams.submitted,
                examUser.didCheckImage,
                examUser.didCheckName,
                examUser.didCheckLogin,
                examUser.didCheckRegistrationNumber,
                CASE WHEN examUser.didCheckImage = TRUE AND examUser.didCheckLogin = TRUE
                    AND examUser.didCheckRegistrationNumber = TRUE AND examUser.didCheckName = TRUE
                    AND ((examUser.signingImagePath IS NOT NULL AND examUser.signingImagePath <> '')
                        OR exam.endDate <= CURRENT_TIMESTAMP)
                    THEN TRUE ELSE FALSE END
            )
            FROM ExamUser examUser
                LEFT JOIN examUser.exam exam
                LEFT JOIN exam.studentExams studentExams ON studentExams.user.id = examUser.user.id
                AND (studentExams.testRun IS NULL OR studentExams.testRun = FALSE)
            WHERE exam.id = :examId
                AND (:includeAll = TRUE OR (studentExams.started = TRUE
                    AND NOT (examUser.didCheckImage = TRUE AND examUser.didCheckLogin = TRUE
                        AND examUser.didCheckRegistrationNumber = TRUE AND examUser.didCheckName = TRUE
                        AND ((examUser.signingImagePath IS NOT NULL AND examUser.signingImagePath <> '')
                            OR exam.endDate <= CURRENT_TIMESTAMP))))
            """)
    Set<ExamUserAttendanceCheckDTO> findForAttendanceCheck(@Param("examId") long examId, @Param("includeAll") boolean includeAll);

    @Query("""
            SELECT COUNT(examUser) > 0
            FROM ExamUser examUser
            WHERE examUser.exam.id = :examId
                AND examUser.user.login = :login
                AND examUser.didCheckImage = TRUE AND examUser.didCheckLogin = TRUE
                AND examUser.didCheckRegistrationNumber = TRUE AND examUser.didCheckName = TRUE
                AND ((examUser.signingImagePath IS NOT NULL AND examUser.signingImagePath <> '')
                    OR examUser.exam.endDate <= CURRENT_TIMESTAMP)
            """)
    boolean isAttendanceChecked(@Param("examId") long examId, @Param("login") String login);

    @Query("""
            SELECT COUNT (DISTINCT eu)
            FROM ExamUser eu
            WHERE eu.exam.id = :examId
            """)
    long countByExamId(@Param("examId") long examId);

    boolean existsByIdAndExamId(long id, long examId);

    // Seat assignment only needs the registration rows. Do not initialize a user or an exam for each seat.
    @EntityGraph(attributePaths = { "plannedRoom", "plannedSeat" })
    Set<ExamUser> findForSeatAssignmentByExamId(long examId);

    /**
     * Apply the rooms and seats in the selected order. Keep the registrations managed so Hibernate can batch
     * the changed rows without merging each detached registration or saving the parent exam.
     *
     * @param examId      the exam being seated
     * @param seatsByRoom the usable seats in room order
     */
    @Transactional // ok because the registration read and the seat changes must share a persistence context
    default void assignPlannedSeats(long examId, SequencedMap<String, List<ExamSeatDTO>> seatsByRoom) {
        var examUsers = findForSeatAssignmentByExamId(examId);
        // Students may have registered since the layouts were chosen. Reject the entire plan in that case.
        int capacity = seatsByRoom.values().stream().mapToInt(List::size).sum();
        if (examUsers.size() > capacity) {
            throw new BadRequestAlertException("Not enough seats available in the selected rooms", "examRoomDistributionService", "notEnoughExamSeats",
                    Map.of("numberOfUsableSeats", capacity, "numberOfExamUsers", examUsers.size()));
        }
        var registrations = examUsers.iterator();
        for (var room : seatsByRoom.entrySet()) {
            for (var seat : room.getValue()) {
                if (!registrations.hasNext()) {
                    return;
                }
                var registration = registrations.next();
                registration.setPlannedRoom(room.getKey());
                registration.setPlannedSeat(seat.name());
            }
        }
    }

    // Only the occupied-seat error needs a login.
    @Query("""
            SELECT eu.user.login
            FROM ExamUser eu
            WHERE eu.id = :examUserId
            """)
    String findStudentLoginByExamUserId(long examUserId);

    /**
     * Finds the course of the exam an exam user is registered for, without loading the exam user or the exam.
     *
     * @param examUserId the id of the exam user
     * @return the course of the exam, or empty if the exam user does not exist
     */
    @Query("""
            SELECT c
            FROM ExamUser eu
                JOIN eu.exam e
                JOIN e.course c
            WHERE eu.id = :examUserId
            """)
    Optional<Course> findCourseByExamUserId(@Param("examUserId") long examUserId);

    @Query("""
            SELECT u.registrationNumber, u.login, u.firstName, u.lastName, u.email, eu.plannedRoom, eu.plannedSeat
            FROM ExamUser eu
                JOIN eu.user u
            WHERE eu.exam.id = :examId
            """)
    List<ExportExamUserDTO.ExportRowDTO> findStudentsForExport(@Param("examId") long examId);

    /**
     * Searches for users whose login, full name, email or registration number contains the search term, excluding users
     * who hold a staff role (teaching assistant, editor, instructor) in the given course or have
     * admin/super-admin authority.
     * Escapes LIKE wildcard characters ({@code %}, {@code _}, {@code \}) in {@code searchTerm} before querying.
     *
     * @param page       Pageable controlling page index and size
     * @param searchTerm the search string entered by the user
     * @param courseId   the id of the course whose staff members should be excluded
     * @param examId     the exam whose registration status to include
     * @return a page of matching non-staff users with their registration status
     */
    default Page<UserForRegistrationDTO> searchRegistrationCandidates(Pageable page, String searchTerm, long courseId, long examId) {
        if (!StringUtils.hasText(searchTerm)) {
            return Page.empty(page);
        }
        String escaped = StringUtil.escapeForLikeLowerCase(searchTerm);
        return findRegistrationCandidates(page, escaped, courseId, examId);
    }

    @Query("""
            SELECT user.id, user.login, user.firstName, user.lastName, user.email, user.registrationNumber, user.imageUrl,
                EXISTS (SELECT 1 FROM ExamUser eu WHERE eu.user = user AND eu.exam.id = :examId)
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
            ORDER BY user.id
            """)
    Page<UserForRegistrationDTO> findRegistrationCandidates(Pageable page, @Param("searchTerm") String searchTerm, @Param("courseId") long courseId, @Param("examId") long examId);

    /**
     * Returns a page of registrations for the given exam, filtered and searched according to {@link PagedSearchDTO}.
     * Sorting is applied via {@code query.orderBy} inside the specification rather than through {@link Pageable#getSort()}
     * because the working-time sort requires a correlated subquery that {@link Sort} cannot express.
     *
     * @param examId the exam whose registered students are queried
     * @param search search term, page index, page size, sort column, sort direction, and an optional filter value
     * @return a page of registrations in the requested order
     */
    // Reviewed false positive (Sonar S7186): the page index, page size and sort are part of the search DTO, and the Pageable is built inside because the sort needs a
    // specification.
    default Page<ExamStudentDTO.RegistrationDTO> findRegistrationsForExam(long examId, PagedSearchDTO search) { // NOSONAR
        SortingOrder sortOrder = search.sortingOrder() != null ? search.sortingOrder() : SortingOrder.ASCENDING;
        Specification<ExamUser> spec = Specification.where(ExamUserSpecs.forExam(examId)).and(ExamUserSpecs.searchByUserFields(search.searchTerm()))
                .and(ExamUserSpecs.filteredBy(search.filterProp())).and(ExamUserSpecs.ordered(search.sortedColumn(), sortOrder));

        Pageable unsortedPageable = PageRequest.of(search.page(), search.pageSize(), Sort.unsorted());
        return findBy(spec, query -> query.as(ExamStudentDTO.RegistrationDTO.class).page(unsortedPageable));
    }
}
