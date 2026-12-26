package de.tum.cit.aet.artemis.core.service;

import java.util.Set;

/**
 * Published after user sessions ended, so that what they still hold open can be closed.
 *
 * @param userSessionIds the sessions that ended
 */
public record UserSessionsEndedEvent(Set<String> userSessionIds) {
}
