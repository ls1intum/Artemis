package de.tum.cit.aet.artemis.exam.repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.List;
import java.util.Optional;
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
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.dto.PagedSearchDTO;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.dto.ExamUserAttendanceCheckDTO;

@Conditional(ExamEnabled.class)
@Lazy
@Repository
public interface ExamUserRepository extends ArtemisJpaRepository<ExamUser, Long>, JpaSpecificationExecutor<ExamUser> {

    /**
     * Counts every registration, so a student registered for several exams is counted once per exam. Which exams are real is defined like in
     * {@link ExamRepository#countRealExamsInCourses}.
     *
     * @param courseIds the courses
     * @return the number of registrations for the real exams of these courses, without deleted users and test users
     */
    @Query("""
            SELECT COUNT(eu.id)
            FROM ExamUser eu
            WHERE eu.exam.course.id IN :courseIds
                AND eu.exam.examMode = de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL
                AND LOWER(eu.exam.title) NOT LIKE 'test%'
                AND LOWER(eu.exam.title) NOT LIKE 'mock%'
                AND eu.user.deleted = FALSE
                AND eu.user.isTestUser = FALSE
            """)
    long countRegistrationsForRealExamsInCourses(@Param("courseIds") Set<Long> courseIds);

    /**
     * Finds the registration of a user for an exam.
     * <p>
     * {@code exam_user} has no unique constraint on the exam and the user, so a registration that was created twice, for example by two requests at the same time, leaves two
     * rows. Failing on them would make the user unreachable for every operation on the registration, so the first one is used, like in
     * {@link StudentExamRepository#findByExamIdAndUserId}.
     *
     * @param examId the exam
     * @param userId the registered user
     * @return the oldest registration of the user for the exam
     */
    @Query("""
            SELECT eu
            FROM ExamUser eu
            WHERE eu.exam.id = :examId
               AND eu.user.id = :userId
            ORDER BY eu.id ASC
            LIMIT 1
            """)
    Optional<ExamUser> findByExamIdAndUserId(@Param("examId") long examId, @Param("userId") long userId);

    /**
     * Finds every registration of a user for an exam, which is more than one if the registration was created twice (see {@link #findByExamIdAndUserId}).
     *
     * @param examId the exam
     * @param userId the registered user
     * @return all registrations of the user for the exam, empty if the user is not registered
     */
    List<ExamUser> findAllByExamIdAndUserId(long examId, long userId);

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
            """)
    Set<Long> findUserIdsByExamId(@Param("examId") long examId);

    List<ExamUser> findAllByUserId(long userId);

    /**
     * Lists the attendance of the registered students of an exam. A student that is registered twice (see {@link #findByExamIdAndUserId}) is listed once, with the oldest
     * registration, which is the one that the attendance check updates.
     *
     * @param examId     the exam
     * @param includeAll whether to include the students with a complete attendance check, otherwise only the students who started the exam and still have to be checked
     * @return the attendance of the students
     */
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
                AND examUser.id = (
                    SELECT MIN(registration.id)
                    FROM ExamUser registration
                    WHERE registration.exam.id = examUser.exam.id
                        AND registration.user.id = examUser.user.id
                )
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

    @EntityGraph(type = LOAD, attributePaths = { "exam", "exam.examUsers" })
    Optional<ExamUser> findWithExamWithExamUsersById(long examUserId);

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

    /**
     * Returns the IDs of users who are already registered as exam users for the given exam, filtered to the provided user IDs.
     * Used to mark users as already registered in the user-registration modal.
     *
     * @param examId  the exam to check registrations against
     * @param userIds the user IDs to check; must not be empty
     * @return the subset of {@code userIds} that are registered for the exam
     */
    @Query("""
            SELECT eu.user.id
            FROM ExamUser eu
            WHERE eu.exam.id = :examId
                AND eu.user.id IN :userIds
            """)
    Set<Long> findRegisteredUserIdsByExamIdAndUserIds(@Param("examId") long examId, @Param("userIds") List<Long> userIds);

    /**
     * Returns a page of {@link ExamUser} IDs for the given exam, filtered and searched according to {@link PagedSearchDTO}.
     * Sorting is applied via {@code query.orderBy} inside the specification rather than through {@link Pageable#getSort()}
     * because the working-time sort requires a correlated subquery that {@link Sort} cannot express.
     *
     * @param examId the exam whose registered students are queried
     * @param search search term, page index, page size, sort column, sort direction, and an optional filter value
     * @return a page of {@link ExamUser} IDs in the requested order
     */
    // Reviewed false positive (Sonar S7186): the page index, page size and sort are part of the search DTO, and the Pageable is built inside because the sort needs a
    // specification.
    default Page<Long> findExamUserIdsForExam(long examId, PagedSearchDTO search) { // NOSONAR
        SortingOrder sortOrder = search.sortingOrder() != null ? search.sortingOrder() : SortingOrder.ASCENDING;
        Specification<ExamUser> spec = Specification.where(ExamUserSpecs.forExam(examId)).and(ExamUserSpecs.searchByUserFields(search.searchTerm()))
                .and(ExamUserSpecs.filteredBy(search.filterProp())).and(ExamUserSpecs.ordered(search.sortedColumn(), sortOrder));

        Pageable unsortedPageable = PageRequest.of(search.page(), search.pageSize(), Sort.unsorted());
        return findAll(spec, unsortedPageable).map(ExamUser::getId);
    }

    /**
     * Loads {@link ExamUser} entities for the given IDs with their associated {@link de.tum.cit.aet.artemis.core.domain.User} eagerly fetched.
     *
     * @param ids the {@link ExamUser} IDs to load
     * @return the matching exam users in unspecified order
     */
    @Query("""
            SELECT eu
            FROM ExamUser eu
                LEFT JOIN FETCH eu.user
            WHERE eu.id IN :ids
            """)
    List<ExamUser> findByIdsWithUser(@Param("ids") List<Long> ids);
}
