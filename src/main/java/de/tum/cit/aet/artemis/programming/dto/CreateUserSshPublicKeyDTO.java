package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CreateUserSshPublicKeyDTO(@Size(max = 50) String label, @NotBlank @Size(max = 1000) String publicKey, @Future ZonedDateTime expiryDate) {
}
