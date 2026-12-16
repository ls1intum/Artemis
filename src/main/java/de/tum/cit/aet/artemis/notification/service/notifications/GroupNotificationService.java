package de.tum.cit.aet.artemis.notification.service.notifications;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.lecture.domain.Attachment;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.AttachmentChangedNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.DuplicateTestCaseNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.ExerciseOpenForPracticeNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.ExerciseUpdatedNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.NewExerciseNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.ProgrammingBuildDownloadsNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.ProgrammingBuildRunUpdateNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.ProgrammingTestCasesChangedNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.QuizExerciseStartedNotification;
import de.tum.cit.aet.artemis.notification.service.CourseNotificationService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class GroupNotificationService {

    private static final Logger log = LoggerFactory.getLogger(GroupNotificationService.class);

    /**
     * The longest message of an editor that a notification delivers. A notification is a short heads-up that links to
     * what changed, and its stored parameter values are bounded, so a longer message is shortened with an ellipsis. The
     * notification text field of the attachment form in the client takes no more than this.
     */
    private static final int MAX_NOTIFICATION_TEXT_LENGTH = 255;

    /**
     * Date, time and time zone of a date shown in a notification, e.g. {@code 11.03.2026 00:30 CET}. The locale only affects the
     * time zone name and is fixed, as a notification is created once for all recipients, independent of their language.
     */
    private static final DateTimeFormatter NOTIFICATION_DATE_FORMATTER = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm z", Locale.ENGLISH);

    private final UserRepository userRepository;

    private final CourseNotificationService courseNotificationService;

    public GroupNotificationService(UserRepository userRepository, CourseNotificationService courseNotificationService) {
        this.userRepository = userRepository;
        this.courseNotificationService = courseNotificationService;
    }

    /**
     * Checks if a notification has to be created for this exercise update and creates one if the situation is appropriate
     *
     * @param exercise         that is updated
     * @param notificationText the message the editor wrote for the update; {@code null} sends no notification, a blank one
     *                             sends a notification without a message
     */
    public void notifyAboutExerciseUpdate(Exercise exercise, @Nullable String notificationText) {
        if (exercise.isExamExercise()) {
            // Do not send an exercise-update notification if it's an exam exercise.
            // Exam exercise updates are handled using exam live events.
            return;
        }

        if (exercise.getReleaseDate() != null && exercise.getReleaseDate().isAfter(ZonedDateTime.now())) {
            // Do not send an exercise-update notification before the release date of the exercise.
            return;
        }

        if (notificationText != null) {
            // sends an exercise-update notification
            notifyStudentAndEditorAndInstructorGroupAboutExerciseUpdate(exercise, notificationText);
        }
    }

    /**
     * Notify students about an attachment change.
     * <p>
     * An attachment belongs to an attachment video unit, and the unit is what knows the lecture, so the caller passes
     * the lecture in rather than the attachment carrying a reference to one. The exercise id of the payload stays
     * {@code null}: an attachment has never belonged to an exercise on any released version.
     *
     * @param attachment       that has been changed
     * @param lecture          the lecture the attachment's unit belongs to, loaded with its course
     * @param notificationText the message the editor wrote for students about the change, delivered with the notification
     *                             unless it is {@code null} or blank
     */
    public void notifyStudentGroupAboutAttachmentChange(Attachment attachment, Lecture lecture, @Nullable String notificationText) {
        // Do not send a notification before the release date of the attachment.
        if (attachment.getReleaseDate() != null && attachment.getReleaseDate().isAfter(ZonedDateTime.now())) {
            return;
        }

        var course = lecture.getCourse();
        var recipients = userRepository.getStudents(course);

        var attachmentChangedNotification = new AttachmentChangedNotification(course.getId(), course.getTitle(), course.getCourseIcon(), attachment.getName(), lecture.getTitle(),
                null, lecture.getId(), normalizeNotificationText(notificationText));

        courseNotificationService.sendCourseNotification(attachmentChangedNotification, recipients.stream().toList());
    }

    /**
     * Notify students about an exercise opened for practice.
     *
     * @param exercise that has been opened for practice
     */
    public void notifyStudentGroupAboutExercisePractice(Exercise exercise) {
        if (exercise.isExamExercise()) {
            // Exam exercises have their own participation flow; do not send practice notifications to students.
            return;
        }

        var course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        var recipients = userRepository.getStudents(course);

        var exerciseOpenForPracticeNotification = new ExerciseOpenForPracticeNotification(course.getId(), course.getTitle(), course.getCourseIcon(), exercise.getId(),
                exercise.getExerciseNotificationTitle());

        courseNotificationService.sendCourseNotification(exerciseOpenForPracticeNotification, recipients.stream().toList());
    }

    /**
     * Notify students about a started quiz exercise, asynchronously on the shared {@code taskExecutor}.
     *
     * <p>
     * The caller must supply pre-resolved primitives rather than the {@link QuizExercise} entity itself so this
     * method does not rely on the caller's Hibernate session (which is closed by the time the async task runs) and
     * does not need to re-fetch the quiz on the async thread. Fan-out to a large student cohort (observed &gt;8 s for
     * 2000 students on staging1) therefore no longer blocks the REST response.
     * </p>
     *
     * <p>
     * Exceptions are caught and logged to the structured log rather than propagated, since the caller is already
     * gone by the time this runs. The WebSocket broadcast, which happens separately from the caller, is unaffected.
     * </p>
     *
     * @param courseId          the id of the course the quiz belongs to
     * @param courseTitle       the human-readable course title used in the notification body
     * @param courseIcon        the course icon URL used in the notification body (may be {@code null})
     * @param quizExerciseId    the id of the quiz that was just started
     * @param notificationTitle the exercise-specific title used in the notification body
     */
    @Async
    public void notifyStudentsAboutQuizExerciseStartAsync(long courseId, String courseTitle, String courseIcon, long quizExerciseId, String notificationTitle) {
        try {
            var recipients = userRepository.findAllByCourseIdAndCourseRolesIn(courseId, Set.of(CourseRole.STUDENT));
            var quizExerciseStartedNotification = new QuizExerciseStartedNotification(courseId, courseTitle, courseIcon, quizExerciseId, notificationTitle);
            courseNotificationService.sendCourseNotification(quizExerciseStartedNotification, recipients.stream().toList());
        }
        catch (Exception e) {
            log.warn("Failed to send quiz-started notification for quiz {}: {}", quizExerciseId, e.getMessage(), e);
        }
    }

    /**
     * Notify all groups but tutors about an exercise update.
     * Tutors will only work on the exercise during the assessment therefore it is not urgent to inform them about changes beforehand.
     * Students, instructors, and editors should be notified about changed as quickly as possible.
     *
     * @param exercise         that has been updated
     * @param notificationText the message the editor wrote for the update, delivered with the notification unless it is
     *                             {@code null} or blank
     */
    public void notifyStudentAndEditorAndInstructorGroupAboutExerciseUpdate(Exercise exercise, @Nullable String notificationText) {
        if (exercise.isExamExercise()) {
            // Do not send exercise update notifications to students for exam exercises.
            // The notification URL points to the course-management page which students cannot access.
            // Use notifyEditorAndInstructorGroupAboutExerciseUpdate instead for exam exercises.
            return;
        }

        // Do not send a notification before the release date of the exercise.
        if (exercise.getReleaseDate() != null && exercise.getReleaseDate().isAfter(ZonedDateTime.now())) {
            return;
        }

        var course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        var recipients = userRepository.findAllByCourseIdAndCourseRolesIn(course.getId(), Set.of(CourseRole.EDITOR, CourseRole.INSTRUCTOR, CourseRole.STUDENT));

        var exerciseUpdatedNotification = new ExerciseUpdatedNotification(course.getId(), course.getTitle(), course.getCourseIcon(), exercise.getId(),
                exercise.getExerciseNotificationTitle(), null, null, exercise.getType(), normalizeNotificationText(notificationText));

        courseNotificationService.sendCourseNotification(exerciseUpdatedNotification, recipients.stream().toList());
    }

    /**
     * Notify all groups about a newly released exercise at the moment of its release date.
     * This notification can be deactivated in the notification settings
     *
     * @param exercise that has been created
     */
    public void notifyAllGroupsAboutReleasedExercise(Exercise exercise) {
        if (exercise.isExamExercise()) {
            // Exam exercises are not individually released; they are part of the exam flow.
            return;
        }

        var course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        var recipients = userRepository.getUsersInCourse(course);

        var newExerciseNotification = new NewExerciseNotification(course.getId(), course.getTitle(), course.getCourseIcon(), exercise.getId(),
                exercise.getExerciseNotificationTitle(), exercise.getDifficulty() == null ? null : exercise.getDifficulty().toString(),
                formatDateInCourseTimeZone(exercise.getReleaseDate(), course), formatDateInCourseTimeZone(exercise.getDueDate(), course), exercise.getMaxPoints().longValue());

        courseNotificationService.sendCourseNotification(newExerciseNotification, recipients.stream().toList());
    }

    /**
     * Notify editors and instructors about an exercise update.
     *
     * @param exercise that has been updated
     */
    public void notifyEditorAndInstructorGroupAboutExerciseUpdate(Exercise exercise) {
        var course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        var recipients = userRepository.findAllByCourseIdAndCourseRolesIn(course.getId(), Set.of(CourseRole.EDITOR, CourseRole.INSTRUCTOR));

        ExerciseGroup exerciseGroup = exercise.isExamExercise() ? exercise.getExerciseGroup() : null;
        var exerciseUpdatedNotification = new ExerciseUpdatedNotification(course.getId(), course.getTitle(), course.getCourseIcon(), exercise.getId(),
                exercise.getExerciseNotificationTitle(), exerciseGroup != null ? exerciseGroup.getExam().getId() : null, exerciseGroup != null ? exerciseGroup.getId() : null,
                exercise.getType(), null);

        courseNotificationService.sendCourseNotification(exerciseUpdatedNotification, recipients.stream().toList());
    }

    /**
     * Notify editors and instructors about changed test cases for a programming exercise.
     *
     * @param exercise that has been updated
     */
    public void notifyEditorAndInstructorGroupsAboutChangedTestCasesForProgrammingExercise(ProgrammingExercise exercise) {
        var course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        var recipients = userRepository.findAllByCourseIdAndCourseRolesIn(course.getId(), Set.of(CourseRole.EDITOR, CourseRole.INSTRUCTOR));

        ExerciseGroup exerciseGroup = exercise.isExamExercise() ? exercise.getExerciseGroup() : null;
        var programmingTestCasesChangedNotification = new ProgrammingTestCasesChangedNotification(course.getId(), course.getTitle(), course.getCourseIcon(), exercise.getId(),
                exercise.getExerciseNotificationTitle(), exerciseGroup != null ? exerciseGroup.getExam().getId() : null, exerciseGroup != null ? exerciseGroup.getId() : null);

        courseNotificationService.sendCourseNotification(programmingTestCasesChangedNotification, recipients.stream().toList());
    }

    /**
     * Notify editors and instructors about started or completed build runs for all participants of an exercise.
     *
     * @param exercise the exercise where the builds status changed
     */
    public void notifyEditorAndInstructorGroupsAboutBuildRunUpdate(ProgrammingExercise exercise) {
        var course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        var recipients = userRepository.findAllByCourseIdAndCourseRolesIn(course.getId(), Set.of(CourseRole.EDITOR, CourseRole.INSTRUCTOR));

        ExerciseGroup exerciseGroup = exercise.isExamExercise() ? exercise.getExerciseGroup() : null;
        var programmingBuildRunUpdateNotification = new ProgrammingBuildRunUpdateNotification(course.getId(), course.getTitle(), course.getCourseIcon(), exercise.getId(),
                exercise.getExerciseNotificationTitle(), exerciseGroup != null ? exerciseGroup.getExam().getId() : null, exerciseGroup != null ? exerciseGroup.getId() : null);

        courseNotificationService.sendCourseNotification(programmingBuildRunUpdateNotification, recipients.stream().toList());
    }

    /**
     * Notify editors and instructors about duplicate test cases.
     *
     * @param exercise that has been updated
     */
    public void notifyEditorAndInstructorGroupAboutDuplicateTestCasesForExercise(Exercise exercise) {
        var course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        var recipients = userRepository.findAllByCourseIdAndCourseRolesIn(course.getId(), Set.of(CourseRole.EDITOR, CourseRole.INSTRUCTOR));
        var formattedReleaseDate = Objects.requireNonNullElse(formatDateInCourseTimeZone(exercise.getReleaseDate(), course), "-");
        var formattedDueDate = Objects.requireNonNullElse(formatDateInCourseTimeZone(exercise.getDueDate(), course), "-");

        ExerciseGroup exerciseGroup = exercise.isExamExercise() ? exercise.getExerciseGroup() : null;
        var duplicateTestCaseNotification = new DuplicateTestCaseNotification(course.getId(), course.getTitle(), course.getCourseIcon(), exercise.getId(),
                exercise.getExerciseNotificationTitle(), formattedReleaseDate, formattedDueDate, exerciseGroup != null ? exerciseGroup.getExam().getId() : null,
                exerciseGroup != null ? exerciseGroup.getId() : null);

        courseNotificationService.sendCourseNotification(duplicateTestCaseNotification, recipients.stream().toList());
    }

    /**
     * Notify editors and instructors that the template or solution build of an exercise downloads dependencies that the Docker image of the build does not contain.
     * Every student build repeats that download, which slows the builds down.
     *
     * @param exercise            the programming exercise, with its course and exam loaded
     * @param dockerImage         the Docker image the build ran in
     * @param downloadedMegabytes the amount that the build container received over the network, in megabytes
     * @param downloadKinds       the kinds of the downloaded dependencies, as the names of the download kinds separated by commas, may be empty
     * @param downloadDetails     the downloaded dependencies as the instructor knows them, may be empty
     */
    public void notifyEditorAndInstructorGroupsAboutBuildDownloads(ProgrammingExercise exercise, String dockerImage, long downloadedMegabytes, String downloadKinds,
            String downloadDetails) {
        var course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        var recipients = userRepository.findAllByCourseIdAndCourseRolesIn(course.getId(), Set.of(CourseRole.EDITOR, CourseRole.INSTRUCTOR));

        ExerciseGroup exerciseGroup = exercise.isExamExercise() ? exercise.getExerciseGroup() : null;
        var buildDownloadsNotification = new ProgrammingBuildDownloadsNotification(course.getId(), course.getTitle(), course.getCourseIcon(), exercise.getId(),
                exercise.getExerciseNotificationTitle(), dockerImage, String.valueOf(downloadedMegabytes), downloadKinds, downloadDetails,
                exerciseGroup != null ? exerciseGroup.getExam().getId() : null, exerciseGroup != null ? exerciseGroup.getId() : null);

        courseNotificationService.sendCourseNotification(buildDownloadsNotification, recipients.stream().toList());
    }

    /**
     * Formats a date for display in a notification with its date, time and time zone, for example {@code 11.03.2026 00:30 CET}.
     * Notifications, and the e-mails built from them, are shared by all recipients of a course, so the date is shown in the
     * time zone of the course, as the client does. Without a (valid) course time zone, the time zone of the server is used.
     *
     * @param date   the date to format, may be {@code null}
     * @param course the course the notification belongs to
     * @return the formatted date, or {@code null} if there is no date
     */
    @Nullable
    private static String formatDateInCourseTimeZone(@Nullable ZonedDateTime date, Course course) {
        if (date == null) {
            return null;
        }
        ZoneId zone = ZoneId.systemDefault();
        if (course.getTimeZone() != null) {
            try {
                zone = ZoneId.of(course.getTimeZone());
            }
            catch (DateTimeException e) {
                log.warn("Course {} has an invalid time zone '{}', using the server time zone for notification dates", course.getId(), course.getTimeZone());
            }
        }
        return date.withZoneSameInstant(zone).format(NOTIFICATION_DATE_FORMATTER);
    }

    /**
     * Turns the text an editor entered into the message a notification delivers.
     * <p>
     * Sending the text at all is what asks for a notification, and the in-place lecture editor sends an empty one to
     * notify students without a message. A blank text therefore delivers no message, and clients show their generic
     * one instead. The message is plain text, which clients render as text and never as markup.
     *
     * @param notificationText the text the editor entered, possibly {@code null} or blank
     * @return the trimmed text, shortened with an ellipsis beyond {@link #MAX_NOTIFICATION_TEXT_LENGTH} characters, or
     *         {@code null} when there is no message to deliver
     */
    @Nullable
    private static String normalizeNotificationText(@Nullable String notificationText) {
        if (notificationText == null || notificationText.isBlank()) {
            return null;
        }
        String text = notificationText.strip();
        if (text.length() <= MAX_NOTIFICATION_TEXT_LENGTH) {
            return text;
        }
        // Leave room for the ellipsis, and do not cut a character that takes two chars, such as an emoji, in half.
        int end = MAX_NOTIFICATION_TEXT_LENGTH - 1;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "…";
    }
}
