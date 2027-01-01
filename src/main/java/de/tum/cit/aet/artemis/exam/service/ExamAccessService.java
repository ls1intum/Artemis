package de.tum.cit.aet.artemis.exam.service;

import static de.tum.cit.aet.artemis.core.config.Constants.EXAM_START_WAIT_TIME_MINUTES;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenAlertException;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.exception.ErrorConstants;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.ExamContentScheduleDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoreAccessDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRepository;
import de.tum.cit.aet.artemis.exam.repository.StudentExamRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.dto.ExamGroupRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationContextDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationRowDTO;

/**
 * Service implementation to check exam access.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamAccessService {

    private static final String ENTITY_NAME = "Exam";

    private final AuthorizationCheckService authorizationCheckService;

    private final UserRepository userRepository;

    private final ExamRepository examRepository;

    private final StudentExamRepository studentExamRepository;

    private final CourseRepository courseRepository;

    private final ExamRegistrationService examRegistrationService;

    private final StudentExamService studentExamService;

    private final ExamDateService examDateService;

    public ExamAccessService(ExamRepository examRepository, StudentExamRepository studentExamRepository, AuthorizationCheckService authorizationCheckService,
            UserRepository userRepository, CourseRepository courseRepository, ExamRegistrationService examRegistrationService, StudentExamService studentExamService,
            ExamDateService examDateService) {
        this.examRepository = examRepository;
        this.studentExamRepository = studentExamRepository;
        this.authorizationCheckService = authorizationCheckService;
        this.userRepository = userRepository;
        this.courseRepository = courseRepository;
        this.examRegistrationService = examRegistrationService;
        this.studentExamService = studentExamService;
        this.examDateService = examDateService;
    }

    /**
     * Checks if the user is allowed to see the exam result if:
     * - the current user is at least teaching assistant in the course
     * - OR if the examExercise is not part of an exam
     * - OR if the exam is a practice exam
     * - OR if the exam has not ended (including individual working time extensions)
     * - OR if the exam has already ended and the results were published
     * Otherwise, throws a {@link AccessForbiddenException}.
     *
     * @param context - participation in the exam exercise that the result is requested for
     * @param login   - login of the user that requests the result
     * @throws ConflictException if the exercise does not belong to an exam
     */
    public void checkIfAllowedToGetExamResult(ParticipationContextDTO context, String login) {
        ExamGroupRowDTO examGroup = getExamGroupElseThrow(context);
        if (!authorizationCheckService.isAtLeastTeachingAssistantInExercise(login, context.exercise().id())) {
            checkExamResultPublishedElseThrow(examGroup, context.participation());
        }
    }

    /**
     * Applies exam result timing to an owner view, including when the owner teaches the course.
     *
     * @param context the participation of the owner in the exam exercise
     */
    public void checkIfOwnerAllowedToGetExamResult(ParticipationContextDTO context) {
        // also withholds the content from an attempt that was handed in or whose time is over until the summary is published, like the conduction
        checkExamContentReleasedToOwnerElseThrow(context);
        checkExamResultPublishedElseThrow(getExamGroupElseThrow(context), context.participation());
    }

    private void checkExamResultPublishedElseThrow(ExamGroupRowDTO examGroup, ParticipationRowDTO participation) {
        if (!examDateService.isExerciseWorkingPeriodOver(examGroup, participation)) {
            // students can always see their results during the exam.
            return;
        }
        if (!examGroup.schedule().examMode().isReal()) {
            // results for practice exams are always visible
            return;
        }
        if (examGroup.resultsPublished()) {
            return;
        }
        throw new AccessForbiddenException();
    }

    /**
     * Checks that the owner of a participation in an exam exercise may already read the exercise. As in the conduction, the content is available from
     * {@code EXAM_START_WAIT_TIME_MINUTES} minutes before the exam start. Test runs are not bound to the exam start.
     *
     * @param context the participation of the owner in the exam exercise
     * @throws AccessForbiddenException if the exam content is not available yet
     */
    public void checkExamContentReleasedToOwnerElseThrow(ParticipationContextDTO context) {
        ExamGroupRowDTO examGroup = getExamGroupElseThrow(context);
        ParticipationRowDTO participation = context.participation();
        if (participation.testRun()) {
            return;
        }
        checkExamContentStartedElseThrow(examGroup.schedule().startDate());
        // only a real exam with a later date for the submission overview withholds content, so the attempt is not loaded for any other exam
        if (participation.studentId() != null && examGroup.schedule().examMode().isReal() && !examGroup.isExamSummaryPublished()) {
            studentExamRepository.findByExamIdAndUserId(examGroup.examId(), participation.studentId()).filter(StudentExam::isContentWithheldUntilSummary).ifPresent(_ -> {
                throw new AccessForbiddenException("The exam content is not available after submission or after the end of the exam until the summary is published");
            });
        }
    }

    private static ExamGroupRowDTO getExamGroupElseThrow(ParticipationContextDTO context) {
        if (!context.exercise().isExamExercise()) {
            throw new ConflictException("Given examExercise does not belong to an exam", "Exercise", "notExamExercise");
        }
        return context.exercise().examGroup();
    }

    private static void checkExamContentStartedElseThrow(@Nullable ZonedDateTime examStartDate) {
        if (examStartDate == null || ZonedDateTime.now().plusMinutes(EXAM_START_WAIT_TIME_MINUTES).isBefore(examStartDate)) {
            throw new AccessForbiddenException("The exam content is not available yet");
        }
    }

    /**
     * TODO: we should distinguish the whole method between practice exam and real exam to improve the readability of the code
     * Real Exams: Checks if the current user is allowed to see the requested exam. If they are allowed the student exam will be returned (Fallback: create a new one)
     * Test Exams: Either retrieves an existing StudentExam from the Database or generates a new StudentExam
     *
     * @param courseId The id of the course
     * @param examId   The id of the exam
     * @return a ResponseEntity with the exam
     */
    public StudentExam getOrCreateStudentExamElseThrow(Long courseId, Long examId) {
        User currentUser = userRepository.getUserWithCourseRolesAndAuthorities();

        // Check that the current user is at least student in the course.
        Course course = courseRepository.findByIdElseThrow(courseId);
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, currentUser);

        // Only generation needs exercise groups, and it reloads them to get the current assignments.
        Exam exam = examRepository.findByIdElseThrow(examId);
        checkExamBelongsToCourseElseThrow(courseId, exam);

        // Check that the exam is visible
        if (exam.getVisibleDate() != null && exam.getVisibleDate().isAfter(ZonedDateTime.now())) {
            throw new AccessForbiddenException(ENTITY_NAME, examId);
        }

        StudentExam studentExam;

        final ZonedDateTime now = ZonedDateTime.now();
        if (exam.isTestOrPractice(now)) {
            studentExam = getOrCreatePracticeExam(exam, course, currentUser, now);
        }
        else if (this.authorizationCheckService.isAtLeastInstructorInCourse(course, currentUser)) {
            throw new AccessForbiddenAlertException(ErrorConstants.DEFAULT_TYPE, "Instructors or administrators cannot participate in exams.", ENTITY_NAME,
                    "cannotParticipateInExams", true);
        }
        else {
            studentExam = getOrCreateNormalExam(exam, currentUser, now);
        }

        if (!examId.equals(studentExam.getExam().getId())) {
            throw new ConflictException("The provided examId does not match with the examId of the studentExam", ENTITY_NAME, "examIdMismatch");
        }

        return studentExam;
    }

    private StudentExam getOrCreateNormalExam(Exam exam, User currentUser, final ZonedDateTime now) {
        // Check that the student exam exists
        Optional<StudentExam> optionalStudentExam = studentExamRepository.findByExamIdAndUserId(exam.getId(), currentUser.getId());

        StudentExam studentExam;
        // If an studentExam can be found, we can immediately proceed
        if (optionalStudentExam.isPresent()) {
            studentExam = optionalStudentExam.get();
        }
        else {

            ZonedDateTime unlockDate = ExamDateService.getExamProgrammingExerciseUnlockDate(exam);

            // An exam can be started 5 minutes before the start time, which is when programming exercises are unlocked
            boolean canExamBeStarted = now.isAfter(unlockDate);
            boolean isUserRegistered = examRegistrationService.isUserRegisteredForExam(exam.getId(), currentUser.getId());
            boolean isExamEnded = ZonedDateTime.now().isAfter(exam.getEndDate());
            // Generate a student exam if the following conditions are met:
            // 1. The exam has not ended.
            // 2. User is registered and can click the start button.
            // Allowing student exams to be generated only when students can click the start button prevents inconsistencies.
            // For example, this avoids a scenario where a student generates an exam and an instructor adds an exercise group afterward.

            if (isExamEnded) {
                throw new BadRequestAlertException("The exam has already ended. Cannot generate student exam.", ENTITY_NAME, "examEnded", true);
            }
            if (!isUserRegistered) {
                throw new AccessForbiddenException("User is not registered for the exam. Cannot generate student exam.");
            }
            if (!canExamBeStarted) {
                throw new AccessForbiddenException("The exam cannot be started yet. Cannot generate student exam.");
            }
            // Proceed only if the exam has not ended and the user meets the conditions
            else {
                studentExam = studentExamService.generateIndividualStudentExam(exam, currentUser);
                studentExam.setExercises(null);
            }
        }
        return studentExam;
    }

    private StudentExam getOrCreatePracticeExam(Exam exam, Course course, User currentUser, final ZonedDateTime now) {
        StudentExam studentExam;

        if (exam.getEndDate().isBefore(now)) {
            throw new AccessForbiddenAlertException("Practice exam has already ended", ENTITY_NAME, "examHasAlreadyEnded", true);
        }

        List<StudentExam> studentExams = studentExamRepository.findStudentExamsForPracticeExamsByUserIdAndExamId(currentUser.getId(), exam.getId());
        List<StudentExam> unfinishedStudentExams = studentExams.stream().filter(attempt -> !attempt.isFinished()).toList();

        if (unfinishedStudentExams.isEmpty()) {
            ZonedDateTime unlockDate = ExamDateService.getExamProgrammingExerciseUnlockDate(exam);

            // An exam can be started 5 minutes before the start time, which is when programming exercises are unlocked
            boolean canExamBeStarted = now.isAfter(unlockDate);
            if (!canExamBeStarted) {
                throw new AccessForbiddenAlertException("The exam cannot be started yet. Cannot generate student exam.", ENTITY_NAME, "examCannotBeStarted");
            }

            studentExam = studentExamService.generateIndividualStudentExam(exam, currentUser);
            // For the start of the exam, the exercises are not needed. They are later loaded via StudentExamResource
            studentExam.setExercises(null);
        }
        else if (unfinishedStudentExams.size() == 1) {
            studentExam = unfinishedStudentExams.getFirst();
        }
        else {
            throw new IllegalStateException("User " + currentUser.getId() + " has " + unfinishedStudentExams.size() + " unfinished practice exams for exam " + exam.getId()
                    + " in course " + course.getId());
        }
        // Check that the current user is registered for the practice exam. Otherwise, the student can self-register
        examRegistrationService.checkRegistrationOrRegisterStudentToPracticeExam(course, exam.getId(), currentUser);
        return studentExam;
    }

    /**
     * Checks if the current user is allowed to manage exams of the given course.
     *
     * @param courseId The id of the course
     */
    public void checkCourseAccessForEditorElseThrow(Long courseId) {
        checkCourseExistsElseThrow(courseId);
        if (!authorizationCheckService.isAtLeastEditorInCourse(courseId)) {
            throw new AccessForbiddenException("You are not allowed to manage exams in this course!");
        }
    }

    /**
     * Checks if the current user is allowed to manage exams of the given course.
     *
     * @param courseId The id of the course
     */
    public void checkCourseAccessForInstructorElseThrow(Long courseId) {
        checkCourseExistsElseThrow(courseId);
        if (!authorizationCheckService.isAtLeastInstructorInCourse(courseId)) {
            throw new AccessForbiddenException("You are not allowed to manage exams in this course!");
        }
    }

    /**
     * Check instructor access before reporting a missing or misassigned exam, even for cached pages.
     *
     * @param courseId course from the request
     * @param examId   exam from the request
     * @return authorized viewer and score settings
     */
    public ExamScoreAccessDTO checkScoreAccess(long courseId, long examId) {
        var access = examRepository.findScoreAccess(courseId, examId, userRepository.getCurrentUserLogin()).orElseThrow(() -> new EntityNotFoundException("Course", courseId));
        if (!access.instructor() && !authorizationCheckService.isCurrentUserAdminAccessEnabled()) {
            throw new AccessForbiddenException("You are not allowed to manage exams in this course!");
        }
        if (access.examCourseId() == null) {
            throw new EntityNotFoundException(ENTITY_NAME, examId);
        }
        checkCourseId(courseId, access.examCourseId());
        return access;
    }

    /**
     * Checks if the current user is allowed to access the exam as teaching assistant.
     *
     * @param courseId The id of the course
     */
    public void checkCourseAccessForTeachingAssistantElseThrow(Long courseId) {
        checkCourseExistsElseThrow(courseId);
        if (!authorizationCheckService.isAtLeastTeachingAssistantInCourse(courseId)) {
            throw new AccessForbiddenException("You are not allowed to access exams in this course!");
        }
    }

    /**
     * Checks if the current user is allowed to manage exams of the given course, that the exam exists and that the exam
     * belongs to the given course.
     *
     * @param courseId The id of the course
     * @param examId   The id of the exam
     */
    public void checkCourseAndExamAccessForEditorElseThrow(Long courseId, Long examId) {
        checkCourseAccessForEditorElseThrow(courseId);
        checkExamBelongsToCourseElseThrow(courseId, examId);
    }

    /**
     * Checks if the current user is allowed to manage exams of the given course, that the exam exists and that the exam
     * belongs to the given course.
     *
     * @param courseId The id of the course
     * @param examId   The id of the exam
     */
    public void checkCourseAndExamAccessForInstructorElseThrow(Long courseId, Long examId) {
        checkCourseAccessForInstructorElseThrow(courseId);
        checkExamBelongsToCourseElseThrow(courseId, examId);
    }

    /**
     * Checks if the current user is allowed to manage exams of the given course, that the exam exists and that the exam
     * belongs to the given course.
     *
     * @param courseId The id of the course
     * @param exam     The exam
     */
    public void checkCourseAndExamAccessForInstructorElseThrow(Long courseId, Exam exam) {
        checkCourseAccessForInstructorElseThrow(courseId);
        checkExamBelongsToCourseElseThrow(courseId, exam);
    }

    /**
     * Checks if the current user is allowed to manage exams of the given course, that the exam exists and that the exam
     * belongs to the given course.
     *
     * @param courseId The id of the course
     * @param examId   The id of the exam
     */
    public void checkCourseAndExamAccessForTeachingAssistantElseThrow(Long courseId, Long examId) {
        checkCourseAccessForTeachingAssistantElseThrow(courseId);
        checkExamBelongsToCourseElseThrow(courseId, examId);
    }

    /**
     * Checks if the current user is has a student exam in the given exam of the given course and that the exam
     * belongs to the given course.
     *
     * @param courseId The id of the course
     * @param examId   The id of the exam
     */
    public void checkCourseAndExamAccessForStudentElseThrow(Long courseId, Long examId) {
        checkCourseExistsElseThrow(courseId);
        authorizationCheckService.checkIsAtLeastRoleInCourseElseThrow(Role.STUDENT, courseId);
        if (authorizationCheckService.isAtLeastInstructorInCourse(courseId)) {
            checkExamBelongsToCourseElseThrow(courseId, examId);
        }
        else if (!studentExamRepository.existsByExam_CourseIdAndExamIdAndUserId(courseId, examId, userRepository.getUserIdElseThrow())) {
            throw new AccessForbiddenException("You are not allowed to access this exam!");
        }
    }

    /**
     * Checks that the current user may read the content of an exam exercise that is shown during the exam, for example the pictures of a quiz question.
     * Teaching assistants and above always may. Students need the exercise in their own student exam and the exam content must already be available to them,
     * which is the case from {@code EXAM_START_WAIT_TIME_MINUTES} minutes before the exam start. After handing in, the summary must be published.
     *
     * @param exerciseId the id of the exam exercise
     * @param user       the current user, loaded with its course roles so that the role checks need no query
     */
    public void checkExamContentAvailableForStudentElseThrow(long exerciseId, User user) {
        ExamContentScheduleDTO exam = examRepository.findContentScheduleByExerciseId(exerciseId)
                .orElseThrow(() -> new ConflictException("Given exercise does not belong to an exam", "Exercise", "notExamExercise"));
        if (authorizationCheckService.isAtLeastTeachingAssistantInCourse(exam.courseId(), user)) {
            return;
        }
        if (!authorizationCheckService.isAtLeastStudentInCourse(exam.courseId(), user)) {
            throw new AccessForbiddenException("You are not allowed to access this exam!");
        }
        // only the exercises of the own student exam are readable, other variants of the same exercise group are not
        List<Boolean> submittedFlags = studentExamRepository.findSubmittedFlagsOfAttemptsContainingExercise(exam.examId(), user.getId(), exerciseId);
        if (submittedFlags.isEmpty()) {
            throw new AccessForbiddenException("You are not allowed to access this exercise of the exam!");
        }
        // like the conduction, the content of an attempt that was handed in or whose time is over is only available once the summary is published
        if (!exam.isExamSummaryPublished() && (submittedFlags.stream().allMatch(Boolean.TRUE::equals) || isWorkingTimeOfEveryAttemptOver(exam, user, exerciseId))) {
            throw new AccessForbiddenException("The exam content is not available after submission or after the end of the exam until the summary is published");
        }
        checkExamContentStartedElseThrow(exam.startDate());
    }

    private boolean isWorkingTimeOfEveryAttemptOver(ExamContentScheduleDTO exam, User user, long exerciseId) {
        // the summary of an exam that is not a real one always counts as published, so the end of an attempt follows from the start of the exam and its working time
        ZonedDateTime now = ZonedDateTime.now();
        int gracePeriod = exam.gracePeriod() == null ? 0 : exam.gracePeriod();
        return studentExamRepository.findWorkingTimesOfAttemptsContainingExercise(exam.examId(), user.getId(), exerciseId).stream()
                .allMatch(workingTime -> workingTime != null && now.isAfter(exam.startDate().plusSeconds((long) workingTime + gracePeriod)));
    }

    /**
     * Checks that the example solutions of an exam are not read by a student whose own working time is still running, as with an individual extension. The grace period counts
     * as working time, because answers can still be handed in during it.
     */
    private void checkOwnWorkingTimeOverElseThrow(Exam exam, User user) {
        if (!exam.getExamMode().isReal()) {
            return;
        }
        ZonedDateTime now = ZonedDateTime.now();
        boolean stillWriting = studentExamRepository.findByExamIdAndUserId(exam.getId(), user.getId()).filter(studentExam -> !studentExam.isTestRun()).map(studentExam -> {
            ZonedDateTime end = studentExam.getWorkingTime() == null ? null : studentExam.getIndividualEndDateWithGracePeriod();
            return end != null && !now.isAfter(end);
        }).orElse(false);
        if (stillWriting) {
            throw new AccessForbiddenException("Example solution for exam is not published yet!");
        }
    }

    /**
     * Checks the fixed student example-solution audience without a staff enrollment exemption.
     *
     * @param exercise the exam exercise
     */
    public void checkStudentExampleSolutionAccessElseThrow(Exercise exercise) {
        if (!exercise.isExamExercise()) {
            throw new ConflictException("Given exercise does not belong to an exam", "Exercise", "notExamExercise");
        }
        Exam exam = exercise.getExerciseGroup().getExam();
        User user = userRepository.getUserWithAuthorities();
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, exam.getCourse(), user);
        if (!studentExamRepository.existsByExam_CourseIdAndExamIdAndUserId(exam.getCourse().getId(), exam.getId(), user.getId())) {
            throw new AccessForbiddenException("You are not allowed to access this exam!");
        }
        if (!exercise.isExampleSolutionPublished()) {
            throw new AccessForbiddenException("Example solution for exam is not published yet!");
        }
        checkOwnWorkingTimeOverElseThrow(exam, user);
    }

    /**
     * Checks whether the user may view an exam exercise's example solution. Course tutors can view test exam
     * solutions before publication when the instructor has enabled access.
     *
     * @param examExercise The exercise which must belong to an exam
     */
    public void checkExamExerciseForExampleSolutionAccessElseThrow(Exercise examExercise) {
        if (!examExercise.isExamExercise()) {
            throw new ConflictException("Given exercise does not belong to an exam", "Exercise", "notExamExercise");
        }
        Exam exam = examExercise.getExerciseGroup().getExam();
        boolean isTutor = authorizationCheckService.isAtLeastTeachingAssistantInCourse(exam.getCourse(), null);
        if (isTutor && !exam.getExamMode().isReal() && exam.isExampleSolutionsVisibleToTutors()) {
            return;
        }
        if (!isTutor) {
            checkCourseAndExamAccessForStudentElseThrow(exam.getCourse().getId(), exam.getId());
            checkOwnWorkingTimeOverElseThrow(exam, userRepository.getUser());
        }
        if (!examExercise.isExampleSolutionPublished()) {
            throw new AccessForbiddenException("Example solution for exam is not published yet!");
        }
    }

    private void checkCourseExistsElseThrow(long courseId) {
        if (!courseRepository.existsById(courseId)) {
            throw new EntityNotFoundException("Course", courseId);
        }
    }

    /**
     * Checks that the exam exists and belongs to the given course. This check does not verify any role.
     *
     * @param courseId The id of the course
     * @param examId   The id of the exam
     */
    public void checkExamBelongsToCourseElseThrow(Long courseId, Long examId) {
        Long storedCourseId = examRepository.findCourseIdById(examId).orElseThrow(() -> new EntityNotFoundException(ENTITY_NAME, examId));
        checkCourseId(courseId, storedCourseId);
    }

    /**
     * Checks that an exam belongs to the given course and has enabled tutor access to test exam solutions.
     * The caller must enforce the course role.
     *
     * @param courseId the course id from the request
     * @param examId   the exam id from the request
     */
    public void checkTutorSolutionAccessElseThrow(long courseId, long examId) {
        var access = examRepository.findTestExamSolutionAccessById(examId).orElseThrow(() -> new EntityNotFoundException(ENTITY_NAME, examId));
        checkCourseId(courseId, access.courseId());
        if (access.examMode().isReal() || !access.exampleSolutionsVisibleToTutors()) {
            throw new AccessForbiddenException("Tutor access to example solutions is disabled for this exam");
        }
    }

    private void checkExamBelongsToCourseElseThrow(Long courseId, Exam exam) {
        checkCourseId(courseId, exam.getCourse().getId());
    }

    private void checkCourseId(Long courseId, Long storedCourseId) {
        if (!storedCourseId.equals(courseId)) {
            throw new ConflictException("Exercise course id does not match the stored course id", ENTITY_NAME, "cannotChangeCourseId");
        }
    }

    /**
     * Checks if the current user is allowed to manage exams of the given course, that the exam exists,
     * that the exam belongs to the given course and the exercise group belongs to the given exam.
     *
     * @param role          The role of the callee
     * @param courseId      The id of the course
     * @param examId        The id of the exam
     * @param exerciseGroup The exercise group
     */
    public void checkCourseAndExamAndExerciseGroupAccessElseThrow(Role role, Long courseId, Long examId, ExerciseGroup exerciseGroup) {
        switch (role) {
            case INSTRUCTOR -> checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
            case EDITOR -> checkCourseAndExamAccessForEditorElseThrow(courseId, examId);
            default -> throw new AccessForbiddenException(ENTITY_NAME, examId);
        }

        Exam exam = exerciseGroup.getExam();
        if (exam == null || !exam.getId().equals(examId)) {
            throw new ConflictException("Invalid exam id", ENTITY_NAME, "noIdMatch");
        }
        checkExamBelongsToCourseElseThrow(courseId, exam);
    }

    /**
     * Checks if the current user is allowed to manage exams of the given course, that the exam exists,
     * that the exam belongs to the given course and the student exam belongs to the given exam.
     *
     * @param courseId      The id of the course
     * @param examId        The id of the exam
     * @param studentExamId The id of the student exam
     */
    public void checkCourseAndExamAndStudentExamAccessElseThrow(Long courseId, Long examId, Long studentExamId) {
        checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
        checkStudentExamExistsAndBelongsToExamElseThrow(studentExamId, examId);
    }

    /**
     * Checks if the given student exam exists and belongs to the given exam.
     *
     * @param studentExamId The id of the student exam
     * @param examId        The id of the exam
     */
    public void checkStudentExamExistsAndBelongsToExamElseThrow(Long studentExamId, Long examId) {
        Long examIdOfStudentExam = studentExamRepository.findExamIdById(studentExamId).orElseThrow(() -> new EntityNotFoundException("StudentExam", studentExamId));
        if (!examIdOfStudentExam.equals(examId)) {
            throw new ConflictException("Invalid exam id", ENTITY_NAME, "noIdMatch");
        }
    }
}
