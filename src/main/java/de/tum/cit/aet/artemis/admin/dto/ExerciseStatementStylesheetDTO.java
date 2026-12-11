package de.tum.cit.aet.artemis.admin.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The deployment stylesheet, its content revision, and whether this node can save changes. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseStatementStylesheetDTO(@JsonInclude String css, String revision, boolean writable) {
}
