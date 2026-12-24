package de.tum.cit.aet.artemis.sandbox.domain;

/**
 * What kind of access Ares blocked in a test run, by the section of a security policy that can permit it.
 */
public enum SecurityViolationCategory {

    /** A file was read, overwritten, created, executed or deleted: {@code regardingFileSystemInteractions}. */
    FILE,
    /** A network connection was opened or used: {@code regardingNetworkConnections}. */
    NETWORK,
    /** A command was executed: {@code regardingCommandExecutions}. */
    COMMAND,
    /** A thread was created or changed: {@code regardingThreadCreations}. */
    THREAD,
    /** A package was imported: {@code regardingPackageImports}. */
    PACKAGE,
    /** An operation that no section of a security policy permits, e.g. reflection or terminating the JVM, or a security error Artemis cannot read. */
    OTHER;

    /**
     * @return whether a security policy has a section that can permit accesses of this kind
     */
    public boolean canBePermitted() {
        return this != OTHER;
    }
}
