package de.tum.cit.aet.artemis.tutorialgroup.repository;

/**
 * Registration data used by the tutorial group overview.
 *
 * @param groupId           the tutorial group ID
 * @param registrationCount the number of registrations in the group
 * @param viewerRegistered  whether the requesting user is registered in the group
 */
public record TutorialGroupRegistrationSummary(long groupId, long registrationCount, boolean viewerRegistered) {
}
