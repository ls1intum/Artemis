package de.tum.cit.aet.artemis.sandbox.domain;

/**
 * Why the policy editor shows a policy file read-only. The editor rewrites the whole file, so it offers a file for editing only if nothing but its formatting
 * and its comments would get lost.
 */
public enum PolicyReadOnlyReason {
    /** The file does not exist or cannot be read. */
    MISSING,
    /** The file is larger than the sandbox reads. */
    TOO_LARGE,
    /** The path leaves the repository or points to something other than a regular file. */
    INVALID_PATH,
    /** The file is no valid YAML. */
    YAML_ERROR,
    /**
     * The file uses a field or a value the editor cannot represent, e.g. a preset or test behavior settings, which Ares 2.2.1 does not offer yet, so rewriting
     * it would change the policy.
     */
    UNSUPPORTED_CONTENT,
    /**
     * The file lists a resource more than once, e.g. two file permissions for one path. The editor identifies a permission by its resource, so it could neither
     * show nor change the two apart.
     */
    DUPLICATE_RESOURCE
}
