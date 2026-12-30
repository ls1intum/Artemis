package de.tum.cit.aet.artemis.sandbox.domain;

/** Who manages the console input and output of a test case, as the policy file names it in {@code theInputAndOutputAreManagedBy}. */
public enum TestInputOutputManager {
    /** The manager of Ares, which it uses if the policy names none. */
    IO_TESTER,
    /** No manager: the test case uses the console as it is. */
    NONE,
    /** A class of the tests. */
    CUSTOM
}
