package de.tum.cit.aet.artemis.exam.dto;

import jakarta.validation.constraints.NotBlank;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExportExamUserDTO(String matriculationNumber, @NotBlank String login, String name, String email, String room, String seat, String fullLocation) {

    public ExportExamUserDTO(ExportRowDTO row, String fullLocation) {
        this(row.matriculationNumber(), row.login(), User.displayName(row.firstName(), row.lastName(), row.login()), row.email(), row.room(), row.seat(), fullLocation);
    }

    /** Registration and student fields needed for one export row. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExportRowDTO(String matriculationNumber, String login, String firstName, String lastName, String email, String room, String seat) {
    }
}
