package de.tum.cit.aet.artemis.localvc.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One keyset inventory entry. Multiple entries may refer to the same physical repository. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ArchiveCandidateDTO(long id, String uri) {
}
