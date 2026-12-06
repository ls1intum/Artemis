package de.tum.cit.aet.artemis.exam.service;

import static de.tum.cit.aet.artemis.core.util.TimeLogUtil.formatDurationFrom;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.actuate.audit.AuditEvent;
import org.springframework.boot.actuate.audit.AuditEventRepository;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.account.service.user.UserService;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.UserCourseRoleRepository;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.ExamRegistrationResultDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamUserDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRepository;
import de.tum.cit.aet.artemis.exam.repository.ExamUserRepository;
import de.tum.cit.aet.artemis.exam.repository.StudentExamRepository;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationDeletionService;

/**
 * Service Implementation for registering students in the exam.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamRegistrationService {

    private static final Logger log = LoggerFactory.getLogger(ExamRegistrationService.class);

    private final UserRepository userRepository;

    private final ExamUserRepository examUserRepository;

    private final UserService userService;

    private final ParticipationDeletionService participationDeletionService;

    private final StudentExamRepository studentExamRepository;

    private final AuditEventRepository auditEventRepository;

    private final ExamRepository examRepository;

    private final CourseRepository courseRepository;

    private final StudentParticipationRepository studentParticipationRepository;

    private final AuthorizationCheckService authorizationCheckService;

    private final UserCourseRoleRepository userCourseRoleRepository;

    private final ExamUserService examUserService;

    private static final boolean IS_TEST_RUN = false;

    private final StudentExamService studentExamService;

    public ExamRegistrationService(ExamUserRepository examUserRepository, ExamRepository examRepository, UserService userService,
            ParticipationDeletionService participationDeletionService, UserRepository userRepository, AuditEventRepository auditEventRepository, CourseRepository courseRepository,
            StudentExamRepository studentExamRepository, StudentParticipationRepository studentParticipationRepository, AuthorizationCheckService authorizationCheckService,
            UserCourseRoleRepository userCourseRoleRepository, ExamUserService examUserService, StudentExamService studentExamService) {
        this.examRepository = examRepository;
        this.userService = userService;
        this.userRepository = userRepository;
        this.participationDeletionService = participationDeletionService;
        this.auditEventRepository = auditEventRepository;
        this.courseRepository = courseRepository;
        this.studentExamRepository = studentExamRepository;
        this.studentParticipationRepository = studentParticipationRepository;
        this.authorizationCheckService = authorizationCheckService;
        this.userCourseRoleRepository = userCourseRoleRepository;
        this.examUserRepository = examUserRepository;
        this.examUserService = examUserService;
        this.studentExamService = studentExamService;
    }

    /**
     * Add multiple users to the students of the exam so that they can access the exam.
     * The passed list of UserDTOs must include at least one unique user identifier (i.e. registration number OR email OR login).
     * <p>
     * This method first tries to find the user in the internal Artemis user database (because the user is probably already using Artemis).
     * In case the user cannot be found, it additionally searches the connected LDAP in case it is configured.
     * <p>
     * Users who hold a staff role (instructor, editor, tutor, or admin) in the course are rejected and reported back
     * in {@link ExamRegistrationResultDTO#rejectedStaffUsers()}. Such users do NOT get the student role in the course,
     * so a failed registration leaves no side effect on the user's course membership.
     *
     * @param courseId     the id of the course
     * @param examId       the id of the exam
     * @param examUserDTOs the list of students (with at least one unique identifier) who should get access to the exam
     * @return a result containing the students who could not be found and the staff members who were rejected
     */
    public ExamRegistrationResultDTO registerStudentsForExam(Long courseId, Long examId, List<ExamUserDTO> examUserDTOs) {
        var course = courseRepository.findByIdElseThrow(courseId);
        var exam = examRepository.findByIdWithExamUsersExerciseGroupsAndExercisesElseThrow(examId);

        if (exam.isTestOrPractice(ZonedDateTime.now())) {
            throw new AccessForbiddenException("Registration of students is only allowed for real exams");
        }

        checkRegistrationOpen(exam);

        // Pre-fetch the ids of all course staff once to avoid one isStaffMemberOfCourse EXISTS query per submitted student.
        Set<Long> staffUserIds = userCourseRoleRepository.findUsersByCourse_IdAndRoleIn(course.getId(), CourseRole.valuesAtLeast(CourseRole.TEACHING_ASSISTANT)).stream()
                .map(User::getId).collect(Collectors.toSet());

        List<ExamUserDTO> notFoundStudentsDTOs = new ArrayList<>();
        List<ExamUserDTO> rejectedStaffDTOs = new ArrayList<>();
        List<String> usersAddedToExamForLogging = new ArrayList<>();

        record ResolvedStudent(User student, String room, String seat) {
        }
        // A CSV can list a student more than once. Merge the room and seat before writing the unique registration:
        // the last non-blank value wins for each field. Insertion order keeps the audit log stable.
        Map<Long, ResolvedStudent> resolvedStudentsByUserId = new LinkedHashMap<>();
        for (var examUserDto : examUserDTOs) {
            // Resolve the user WITHOUT enrolling them in the course yet, so that rejected staff leave no side effect
            Optional<User> optionalStudent = userService.findUser(examUserDto.registrationNumber(), examUserDto.login(), examUserDto.email());
            if (optionalStudent.isEmpty()) {
                notFoundStudentsDTOs.add(examUserDto);
                continue;
            }

            User student = optionalStudent.get();

            // Reject staff (instructor, editor, tutor, admin) BEFORE granting any course access
            if (staffUserIds.contains(student.getId()) || authorizationCheckService.isAdmin(student)) {
                rejectedStaffDTOs.add(examUserDto);
                continue;
            }

            resolvedStudentsByUserId.merge(student.getId(), new ResolvedStudent(student, examUserDto.room(), examUserDto.seat()),
                    (existingEntry, incoming) -> new ResolvedStudent(existingEntry.student(), StringUtils.hasText(incoming.room()) ? incoming.room() : existingEntry.room(),
                            StringUtils.hasText(incoming.seat()) ? incoming.seat() : existingEntry.seat()));
        }
        Collection<ResolvedStudent> resolvedStudents = resolvedStudentsByUserId.values();

        // Only users who will actually be registered get enrolled. Batching them keeps this to a single round trip
        // instead of one existsBy query + insert per student.
        userService.addUsersToCourse(resolvedStudents.stream().map(ResolvedStudent::student).toList(), course, CourseRole.STUDENT);

        // exam.getExamUsers() is already eagerly loaded, so this avoids one findByExamIdAndUserId query per student.
        Map<Long, ExamUser> existingExamUsersByUserId = exam.getExamUsers().stream().collect(Collectors.toMap(eu -> eu.getUser().getId(), eu -> eu));

        List<ExamUser> examUsersToCreate = new ArrayList<>();
        List<ExamUser> examUsersToUpdate = new ArrayList<>();

        for (var resolved : resolvedStudents) {
            User student = resolved.student();
            ExamUser existing = existingExamUsersByUserId.get(student.getId());

            if (existing == null) {
                ExamUser registeredExamUser = new ExamUser();
                registeredExamUser.setUser(student);
                registeredExamUser.setExam(exam);

                if (StringUtils.hasText(resolved.room())) {
                    registeredExamUser.setPlannedRoom(resolved.room());
                }
                if (StringUtils.hasText(resolved.seat())) {
                    registeredExamUser.setPlannedSeat(resolved.seat());
                }
                examUsersToCreate.add(registeredExamUser);
                usersAddedToExamForLogging.add(student.getLogin());
            }
            else {
                // Update room/seat of an already registered exam user
                if (StringUtils.hasText(resolved.room())) {
                    existing.setPlannedRoom(resolved.room());
                }
                if (StringUtils.hasText(resolved.seat())) {
                    existing.setPlannedSeat(resolved.seat());
                }
                examUsersToUpdate.add(existing);
                usersAddedToExamForLogging.add(existing.getUser().getLogin());
            }
        }

        // Batch-insert/update all exam users in two round trips instead of one INSERT/UPDATE per student.
        saveNewExamUsers(exam, examUsersToCreate).forEach(exam::addExamUser);
        examUserRepository.saveAll(examUsersToUpdate);

        examRepository.save(exam);

        try {
            User currentUser = userRepository.getUserWithAuthorities();
            Map<String, Object> userData = new HashMap<>();
            userData.put("exam", exam.getTitle());
            for (var i = 0; i < examUserDTOs.size(); i++) {
                var studentDTO = examUserDTOs.get(i);
                userData.put("student" + i, studentDTO.login() + " (" + studentDTO.registrationNumber() + ")");
            }
            AuditEvent auditEvent = new AuditEvent(currentUser.getLogin(), Constants.ADD_USER_TO_EXAM, userData);
            auditEventRepository.add(auditEvent);
            log.info("User {} has added multiple users {} to the exam {} with id {}", currentUser.getLogin(), usersAddedToExamForLogging, exam.getTitle(), exam.getId());
        }
        catch (Exception ex) {
            log.warn("Could not add audit event to audit log", ex);
        }

        generateAndPrepareMissingExams(exam);
        return new ExamRegistrationResultDTO(notFoundStudentsDTOs, rejectedStaffDTOs);
    }

    /**
     * Returns <code>true</code> if the current user is registered for the exam
     *
     * @param examId the id of the exam
     * @return <code>true</code> if the user is registered for the exam, false if this is not the case or the exam does not exist
     */
    public boolean isCurrentUserRegisteredForExam(Long examId) {
        return isUserRegisteredForExam(examId, userRepository.getUser().getId());
    }

    /**
     * Returns <code>true</code> if the user with the given id is registered for the exam
     *
     * @param examId the id of the exam
     * @param userId the id of the user to check
     * @return <code>true</code> if the user is registered for the exam, false if this is not the case or the exam does not exist
     */
    public boolean isUserRegisteredForExam(Long examId, Long userId) {
        return examRepository.isUserRegisteredForExam(examId, userId);
    }

    /**
     * Checks if the current User is registered for the practice exam, otherwise the User is registered to the practice exam.
     * The calling user must be registered in the respective course
     *
     * @param course      the course containing the exam
     * @param examId      the examId for which we want to register a student
     * @param currentUser the user to be registered in the exam
     */
    public void checkRegistrationOrRegisterStudentToPracticeExam(Course course, long examId, User currentUser) {
        Exam exam = examRepository.findByIdWithExamUsersElseThrow(examId);

        if (exam.getExamMode().isReal()) {
            throw new BadRequestAlertException("Self-Registration is only allowed for practice exams", "ExamRegistrationService", "SelfRegistrationOnlyForRealExams");
        }

        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, currentUser);
        Optional<ExamUser> registeredExamUserOptional = examUserRepository.findByExamIdAndUserId(exam.getId(), currentUser.getId());
        ExamUser registeredExamUser = null;
        if (registeredExamUserOptional.isEmpty()) {
            try {
                registeredExamUser = createExamUser(exam, currentUser);
            }
            catch (DataIntegrityViolationException e) {
                // A second request of the same user, for example a double click, may have registered the user first. Only then the user is registered, which is what this
                // method ensures. Any other violation, for example an exam that was deleted in the meantime, is an error.
                if (examUserRepository.findByExamIdAndUserId(exam.getId(), currentUser.getId()).isEmpty()) {
                    throw e;
                }
                log.debug("User {} was registered for the practice exam with id {} by a request at the same time", currentUser.getLogin(), exam.getId());
                return;
            }
        }

        // We only need to update the registered exam users, if the user is not yet registered for the practice exam
        if (registeredExamUser != null && !exam.getExamUsers().contains(registeredExamUser)) {
            exam.addExamUser(registeredExamUser);
            examRepository.save(exam);

            AuditEvent auditEvent = new AuditEvent(currentUser.getLogin(), Constants.ADD_USER_TO_EXAM, "PracticeExam=" + exam.getTitle());
            auditEventRepository.add(auditEvent);
            log.info("User {} has self-registered to the practice exam {} with id {}", currentUser.getLogin(), exam.getTitle(), exam.getId());
        }
    }

    /**
     * @param exam                              the exam with eagerly loaded registered users for which a student should be unregistered
     * @param deleteParticipationsAndSubmission whether the participations and submissions of the student should be deleted
     * @param student                           the user object that should be unregistered
     */
    public void unregisterStudentFromExam(Exam exam, boolean deleteParticipationsAndSubmission, User student) {
        ExamUser registeredExamUser = examUserRepository.findByExamIdAndUserId(exam.getId(), student.getId())
                .orElseThrow(() -> new EntityNotFoundException("User with login: \"" + student.getLogin() + "\" is not registered to the exam with id: \"" + exam.getId() + "\""));
        exam.removeExamUser(registeredExamUser);

        // Note: we intentionally do not remove the user from the course, because the student might just have "unregistered" from the exam, but should
        // still have access to the course.
        examRepository.save(exam);
        examUserRepository.delete(registeredExamUser);

        examUserService.deleteAvailableExamUserImages(registeredExamUser);

        // The student exam(s) might already be generated, then we need to delete them.
        // In practice exams with a supervised session, a student can have multiple attempts, so we must handle a list.
        List<StudentExam> studentExams = studentExamRepository.findAllWithExercisesByUserIdAndExamId(student.getId(), exam.getId(), IS_TEST_RUN);
        studentExams.forEach(studentExam -> removeStudentExam(studentExam, deleteParticipationsAndSubmission));
        studentExamService.invalidateExerciseStartStatus(exam.getId());

        User currentUser = userRepository.getUserWithAuthorities();
        AuditEvent auditEvent = new AuditEvent(currentUser.getLogin(), Constants.REMOVE_USER_FROM_EXAM, "exam=" + exam.getTitle(), "user=" + student.getLogin());
        auditEventRepository.add(auditEvent);
        log.info("User {} has removed user {} from the exam {} with id {}. This also deleted a potentially existing student exam with all its participations and submissions.",
                currentUser.getLogin(), student.getLogin(), exam.getTitle(), exam.getId());
    }

    private void removeStudentExam(StudentExam studentExam, boolean deleteParticipationsAndSubmission) {

        // Optionally delete participations and submissions
        if (deleteParticipationsAndSubmission) {
            List<StudentParticipation> participations = studentParticipationRepository.findByStudentExamWithEagerSubmissions(studentExam);
            for (var participation : participations) {
                participationDeletionService.delete(participation.getId(), true);
            }
        }

        // Delete the student exam
        studentExamRepository.deleteById(studentExam.getId());
    }

    /**
     * Unregisters all students from the exam
     *
     * @param exam                              the exam with eagerly loaded registered users for which all students should be unregistered
     * @param deleteParticipationsAndSubmission whether the participations and submissions of the student should be deleted
     */
    public void unregisterAllStudentFromExam(Exam exam, boolean deleteParticipationsAndSubmission) {
        // remove all registered students
        List<ExamUser> registeredExamUsers = examUserRepository.findAllByExamId(exam.getId());
        registeredExamUsers.forEach(exam::removeExamUser);
        examRepository.save(exam);
        examUserRepository.deleteAllById(registeredExamUsers.stream().map(ExamUser::getId).toList());

        registeredExamUsers.forEach(examUserService::deleteAvailableExamUserImages);

        // remove all students exams
        Set<StudentExam> studentExams = studentExamRepository.findAllWithoutTestRunsWithExercisesByExamId(exam.getId());
        studentExams.forEach(studentExam -> removeStudentExam(studentExam, deleteParticipationsAndSubmission));
        studentExamService.invalidateExerciseStartStatus(exam.getId());

        User currentUser = userRepository.getUserWithAuthorities();
        AuditEvent auditEvent = new AuditEvent(currentUser.getLogin(), Constants.REMOVE_ALL_USERS_FROM_EXAM, "exam=" + exam.getTitle());
        auditEventRepository.add(auditEvent);
        log.info("User {} has removed all users from the exam {} with id {}. This also deleted potentially existing student exams with all its participations and submissions.",
                currentUser.getLogin(), exam.getTitle(), exam.getId());
    }

    /**
     * Adds all students registered in the course to the given exam
     *
     * @param courseId Id of the course
     * @param exam     the exam with eagerly loaded registered users to which the course students should be added
     */
    public void addAllStudentsOfCourseToExam(Long courseId, Exam exam) {
        checkRegistrationOpen(exam);
        Course course = courseRepository.findByIdElseThrow(courseId);
        // Load students with their authorities eagerly so that isAdmin() can access
        // user.getAuthorities() without triggering a LazyInitializationException on
        // the detached entity after the Hibernate session has been closed.
        var students = new ArrayList<>(userRepository.findAllByCourseIdAndCourseRolesInWithAuthorities(course.getId(), Set.of(CourseRole.STUDENT)));

        // Pre-fetch already-registered user IDs from the eagerly loaded exam users to avoid one per-student DB query.
        Set<Long> registeredUserIds = exam.getExamUsers() != null ? exam.getExamUsers().stream().map(eu -> eu.getUser().getId()).collect(Collectors.toSet()) : Set.of();
        // Pre-fetch the ids of all course staff once to avoid one isStaffMemberOfCourse EXISTS query per student.
        Set<Long> staffUserIds = userCourseRoleRepository.findUsersByCourse_IdAndRoleIn(course.getId(), CourseRole.valuesAtLeast(CourseRole.TEACHING_ASSISTANT)).stream()
                .map(User::getId).collect(Collectors.toSet());

        Map<String, Object> userData = new HashMap<>();
        userData.put("exam", exam.getTitle());
        List<ExamUser> newExamUsers = new ArrayList<>();
        for (int i = 0; i < students.size(); i++) {
            var student = students.get(i);
            if (!registeredUserIds.contains(student.getId()) && !staffUserIds.contains(student.getId()) && !authorizationCheckService.isAdmin(student)) {
                ExamUser examUser = new ExamUser();
                examUser.setExam(exam);
                examUser.setUser(student);
                newExamUsers.add(examUser);
                userData.put("student " + i, student.toDatabaseString());
            }
        }

        // Batch-insert all new exam users in one round trip instead of one INSERT per student.
        saveNewExamUsers(exam, newExamUsers).forEach(exam::addExamUser);

        examRepository.save(exam);
        AuditEvent auditEvent = new AuditEvent(userRepository.getUser().getLogin(), Constants.ADD_USER_TO_EXAM, userData);
        auditEventRepository.add(auditEvent);
        generateAndPrepareMissingExams(exam);
    }

    private void checkRegistrationOpen(Exam exam) {
        if (!ZonedDateTime.now(ZoneOffset.UTC).isBefore(exam.getEndDate())) {
            throw new BadRequestAlertException("Registration is closed because the exam has ended", "exam", "registrationClosed");
        }
    }

    private boolean hasExercisePreparationStarted(Exam exam) {
        if (exam.isStarted() || studentExamService.getExerciseStartStatusOfExam(exam.getId()).isPresent()) {
            return true;
        }
        // Failed first preparations can leave only uninitialized participations after the progress cache expires.
        return studentParticipationRepository.existsParticipationByExamIdIgnoreTestRuns(exam.getId());
    }

    private void generateAndPrepareMissingExams(Exam exam) {
        if (!exam.isStarted() && examRepository.countGeneratedStudentExamsByExamWithoutTestRuns(exam.getId()) == 0) {
            return;
        }
        boolean prepareExercises = hasExercisePreparationStarted(exam);
        studentExamService.generateMissingStudentExams(exam);
        if (prepareExercises) {
            long start = System.nanoTime();
            studentExamService.startExercises(exam.getId()).thenAccept(numberOfGeneratedParticipations -> log.info("Generated {} participations in {} for student exams of exam {}",
                    numberOfGeneratedParticipations, formatDurationFrom(start), exam.getId()));
        }
    }

    /**
     * Stores the registrations of students that are not registered yet, in one round trip if possible.
     * <p>
     * A registration that was written by a request at the same time, for example a second instructor importing the same list, violates the unique constraint on exam and student.
     * The batch is then rolled back as a whole, so one student who is registered already would fail the registration of all others. Each student is stored on its own instead, and
     * the one whose registration exists already keeps it: that is what registering ensures. Any other violation, for example an exam that was deleted in the meantime, is an
     * error.
     *
     * @param exam         the exam the students are registered for
     * @param examUsersNew the registrations to store, none of them stored yet
     * @return the stored registrations, including those that existed already
     */
    private List<ExamUser> saveNewExamUsers(Exam exam, List<ExamUser> examUsersNew) {
        try {
            return examUserRepository.saveAll(examUsersNew);
        }
        catch (DataIntegrityViolationException batchFailure) {
            log.info("Registering {} students for exam {} in one batch violated a constraint, so each student is registered on its own", examUsersNew.size(), exam.getId());
            List<ExamUser> saved = new ArrayList<>();
            for (ExamUser rejected : examUsersNew) {
                // The rolled back batch may have given the instances an id, so a fresh instance is stored instead of the same one again
                ExamUser fresh = new ExamUser();
                fresh.setExam(exam);
                fresh.setUser(rejected.getUser());
                fresh.setPlannedRoom(rejected.getPlannedRoom());
                fresh.setPlannedSeat(rejected.getPlannedSeat());
                try {
                    saved.add(examUserRepository.save(fresh));
                }
                catch (DataIntegrityViolationException e) {
                    ExamUser registeredAtTheSameTime = examUserRepository.findByExamIdAndUserId(exam.getId(), rejected.getUser().getId()).orElseThrow(() -> e);
                    log.debug("User {} was registered for exam {} by a request at the same time", rejected.getUser().getLogin(), exam.getId());
                    // Blank values of the list leave the stored ones alone. Only the room and seat are written: the registration may have been checked in at the same time too,
                    // and saving this copy would reset that.
                    String room = StringUtils.hasText(rejected.getPlannedRoom()) ? rejected.getPlannedRoom() : registeredAtTheSameTime.getPlannedRoom();
                    String seat = StringUtils.hasText(rejected.getPlannedSeat()) ? rejected.getPlannedSeat() : registeredAtTheSameTime.getPlannedSeat();
                    examUserRepository.updatePlannedRoomAndSeat(registeredAtTheSameTime.getId(), room, seat);
                    registeredAtTheSameTime.setPlannedRoom(room);
                    registeredAtTheSameTime.setPlannedSeat(seat);
                    saved.add(registeredAtTheSameTime);
                }
            }
            return saved;
        }
    }

    private ExamUser createExamUser(Exam exam, User user) {
        ExamUser examUser = new ExamUser();
        examUser.setExam(exam);
        examUser.setUser(user);
        return examUserRepository.save(examUser);
    }

    /**
     * Checks whether the given user holds a staff role (instructor, editor, tutor, or admin) in the course
     * and therefore must not be registered as an exam student.
     *
     * @param course the course the exam belongs to
     * @param user   the user to check
     * @return true if the user is course staff and may not be registered as an exam student
     */
    public boolean isStaffMemberOfCourse(Course course, User user) {
        return authorizationCheckService.isAtLeastTeachingAssistantInCourse(course, user);
    }
}
