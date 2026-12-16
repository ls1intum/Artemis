package de.tum.cit.aet.artemis.buildagent.dto;

import java.util.Optional;

/**
 * The kinds of dependencies that a build agent recognizes in what a build downloaded. Each has its own remedy, which is why the kinds are told apart.
 */
public enum DownloadKind {

    /** The Gradle distribution that the Gradle wrapper of the repository requests. */
    GRADLE_DISTRIBUTION,

    /** Libraries and plugins that Gradle resolves, for example Ares. */
    GRADLE_DEPENDENCY,

    /** Libraries and plugins that Maven resolves. */
    MAVEN_DEPENDENCY,

    /** Python packages that pip installs. */
    PIP_PACKAGE,

    /** Packages that npm installs. */
    NPM_PACKAGE,

    /** Operating system packages that apt installs. */
    APT_PACKAGE;

    /**
     * Finds the kind that a build agent reported.
     *
     * @param code the name of the kind
     * @return the kind, empty if this version does not know it, for example because a newer build agent reported it
     */
    public static Optional<DownloadKind> fromCode(String code) {
        for (DownloadKind kind : values()) {
            if (kind.name().equals(code)) {
                return Optional.of(kind);
            }
        }
        return Optional.empty();
    }
}
