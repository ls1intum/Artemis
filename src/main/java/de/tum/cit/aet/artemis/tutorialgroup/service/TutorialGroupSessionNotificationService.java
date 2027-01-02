package de.tum.cit.aet.artemis.tutorialgroup.service;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.CourseNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.TutorialGroupSessionCancelledNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.TutorialGroupSessionReactivatedNotification;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationRecipientDTO;
import de.tum.cit.aet.artemis.notification.service.CourseNotificationService;
import de.tum.cit.aet.artemis.notification.service.notifications.GroupNotificationService;
import de.tum.cit.aet.artemis.tutorialgroup.config.TutorialGroupEnabled;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroup;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupSession;
import de.tum.cit.aet.artemis.tutorialgroup.repository.TutorialGroupNotificationRecipient;
import de.tum.cit.aet.artemis.tutorialgroup.repository.TutorialGroupRegistrationRepository;

/**
 * Notifies the registered students when sessions of their tutorial group are cancelled or take place after all.
 * <p>
 * This runs in the background, because a holiday can affect all students of a course, and a saturated executor sends the remaining mails on the calling thread.
 * The executor for mail is used, because it runs directly in tests.
 */
@Conditional(TutorialGroupEnabled.class)
@Lazy
@Service
public class TutorialGroupSessionNotificationService {

    private final TutorialGroupRegistrationRepository tutorialGroupRegistrationRepository;

    private final CourseNotificationService courseNotificationService;

    public TutorialGroupSessionNotificationService(TutorialGroupRegistrationRepository tutorialGroupRegistrationRepository, CourseNotificationService courseNotificationService) {
        this.tutorialGroupRegistrationRepository = tutorialGroupRegistrationRepository;
        this.courseNotificationService = courseNotificationService;
    }

    /**
     * Notifies the registered students that the given sessions do not take place.
     *
     * @param course   the course of the sessions
     * @param sessions the sessions that were cancelled, of one or more tutorial groups
     * @param reason   why they were cancelled, or null if no reason was given
     */
    @Async("mailTaskExecutor")
    public void notifyAboutCancelledSessions(Course course, Collection<TutorialGroupSession> sessions, @Nullable String reason) {
        notifyStudents(course, sessions, (group, dates) -> new TutorialGroupSessionCancelledNotification(course.getId(), course.getTitle(), course.getCourseIcon(),
                group.getTitle(), group.getId(), dates, StringUtils.trimToNull(reason)));
    }

    /**
     * Notifies the registered students that the given sessions take place after all.
     *
     * @param course   the course of the sessions
     * @param sessions the sessions that were cancelled before and are active again, of one or more tutorial groups
     */
    @Async("mailTaskExecutor")
    public void notifyAboutReactivatedSessions(Course course, Collection<TutorialGroupSession> sessions) {
        notifyStudents(course, sessions, (group, dates) -> new TutorialGroupSessionReactivatedNotification(course.getId(), course.getTitle(), course.getCourseIcon(),
                group.getTitle(), group.getId(), dates));
    }

    /** Sends one notification per tutorial group with the dates of all its sessions. Sessions that are already over are ignored, because nobody can miss them anymore. */
    private void notifyStudents(Course course, Collection<TutorialGroupSession> sessions, BiFunction<TutorialGroup, String, CourseNotification> createNotification) {
        ZonedDateTime now = ZonedDateTime.now();
        Map<TutorialGroup, String> datesByGroup = sessions.stream().filter(session -> session.getEnd().isAfter(now)).sorted(Comparator.comparing(TutorialGroupSession::getStart))
                .collect(Collectors.groupingBy(TutorialGroupSession::getTutorialGroup,
                        Collectors.mapping(session -> GroupNotificationService.formatDateInCourseTimeZone(session.getStart(), course), Collectors.joining(", "))));
        if (datesByGroup.isEmpty()) {
            return;
        }
        List<Long> groupIds = datesByGroup.keySet().stream().map(TutorialGroup::getId).toList();
        Map<Long, List<TutorialGroupNotificationRecipient>> recipientsByGroupId = tutorialGroupRegistrationRepository.findStudentNotificationRecipients(groupIds).stream()
                .collect(Collectors.groupingBy(TutorialGroupNotificationRecipient::tutorialGroupId));
        datesByGroup.forEach((group, dates) -> {
            List<CourseNotificationRecipientDTO> recipients = recipientsByGroupId.getOrDefault(group.getId(), List.of()).stream().map(TutorialGroupNotificationRecipient::recipient)
                    .toList();
            if (!recipients.isEmpty()) {
                courseNotificationService.sendCourseNotificationToRecipients(createNotification.apply(group, dates), recipients);
            }
        });
    }
}
