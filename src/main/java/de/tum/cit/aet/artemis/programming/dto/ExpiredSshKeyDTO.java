package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What the mail about an expired SSH key needs to know about the key.
 *
 * @param userId     the id of the user who owns the key
 * @param label      the label that the user gave the key
 * @param keyHash    the hash of the key
 * @param expiryDate when the key expired
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExpiredSshKeyDTO(long userId, String label, @Nullable String keyHash, @Nullable ZonedDateTime expiryDate) {
}
