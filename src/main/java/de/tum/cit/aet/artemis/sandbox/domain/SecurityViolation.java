package de.tum.cit.aet.artemis.sandbox.domain;

import org.jspecify.annotations.Nullable;

/**
 * One access of the supervised code that Ares blocked in a test run, as Ares reports it in the message of the failed test case.
 *
 * @param category what kind of access was blocked
 * @param action   what the code tried to do, in the words of Ares, e.g. {@code read}, {@code connect} or {@code use reflection}
 * @param resource what the code tried to access: a file path, {@code host:port}, a command with its arguments, a thread class or a package; null if Ares names
 *                     none
 * @param caller   the method of the supervised code that Ares stopped; null if Ares names none
 * @param api      the method through which the access was made, e.g. {@code java.nio.file.Files.readAllBytes(...)}; null if Ares names none
 */
public record SecurityViolation(SecurityViolationCategory category, String action, @Nullable String resource, @Nullable String caller, @Nullable String api) {
}
