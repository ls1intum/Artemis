package de.tum.cit.aet.artemis.account.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * What a confirmation link did.
 *
 * @param completed whether both addresses have now confirmed, so the e-mail address of the account has changed
 * @param address   which of the two addresses the link confirmed
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record EmailChangeConfirmationResultDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean completed,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) EmailChangeAddress address) {

    /**
     * The two addresses that have to confirm an e-mail change.
     */
    public enum EmailChangeAddress {
        CURRENT, NEW
    }
}
