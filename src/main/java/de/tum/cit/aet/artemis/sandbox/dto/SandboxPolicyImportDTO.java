package de.tum.cit.aet.artemis.sandbox.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A policy file an instructor imports into the policy editor.
 *
 * @param content the YAML content of the file
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SandboxPolicyImportDTO(String content) {
}
