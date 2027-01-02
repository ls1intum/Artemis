package de.tum.cit.aet.artemis.tutorialgroup.repository;

import de.tum.cit.aet.artemis.notification.dto.CourseNotificationRecipientDTO;

/**
 * A student to notify about a tutorial group.
 *
 * @param tutorialGroupId the tutorial group the student is registered for
 * @param recipient       the delivery details of the student
 */
public record TutorialGroupNotificationRecipient(long tutorialGroupId, CourseNotificationRecipientDTO recipient) {
}
