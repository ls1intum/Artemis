package de.tum.cit.aet.artemis.admin.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import jakarta.ws.rs.BadRequestException;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.admin.dto.PrivacyStatementDTO;
import de.tum.cit.aet.artemis.admin.service.LegalDocumentService;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAdmin;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for editing the Privacy Statement as an admin.
 */
@Profile(PROFILE_CORE)
@EnforceAdmin
@Lazy
@FeatureUsage(UserFeature.LEGAL_PAGES)
@RestController
@SuppressWarnings("deprecation")
@RequestMapping("api/admin/")
public class AdminPrivacyStatementResource {

    private final LegalDocumentService legalDocumentService;

    public AdminPrivacyStatementResource(LegalDocumentService legalDocumentService) {
        this.legalDocumentService = legalDocumentService;
    }

    /**
     * GET /privacy-statement-for-update : Returns the privacy statement if you want to update it.
     * only accessible for admins
     *
     * @param language the language of the privacy statement
     * @return the ResponseEntity with status 200 (OK) and with body the privacy statement
     */
    @GetMapping("privacy-statement-for-update")
    @Operation(summary = "Get the privacy statement for editing", description = "Unlike the public endpoint, it never returns the privacy statement in the other language.")
    @ApiResponse(responseCode = "200", description = "The privacy statement, without a text if there is none in this language.")
    @ApiResponse(responseCode = "400", description = "The language is missing or not supported.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not an administrator, or the server requires a sign-in with an approved passkey.", content = @Content)
    @ApiResponse(responseCode = "500", description = "The file of the privacy statement cannot be read.", content = @Content)
    public ResponseEntity<PrivacyStatementDTO> getPrivacyStatementForUpdate(
            @Parameter(description = "The short name of the language, en or de.") @RequestParam("language") String language) {
        if (!Language.isValidShortName(language)) {
            throw new BadRequestException("Language not supported");
        }
        return ResponseEntity.ok(legalDocumentService.getPrivacyStatementForUpdate(Language.fromLanguageShortName(language)));
    }

    /**
     * PUT /privacy-statement : Updates the privacy statement.
     *
     * @param privacyStatement the privacy statement to update
     * @return the ResponseEntity with status 200 (OK) and with body the updated privacy statement
     */
    @PutMapping("privacy-statement")
    @Operation(summary = "Save the privacy statement", description = "Replaces the whole text in the language of the body, or creates it if there is none. The body needs a text, the type and the language.")
    @ApiResponse(responseCode = "200", description = "The saved privacy statement.")
    @ApiResponse(responseCode = "400", description = "The text is blank, or the body is missing or names an unknown type or language.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not an administrator, or the server requires a sign-in with an approved passkey.", content = @Content)
    @ApiResponse(responseCode = "500", description = "The file of the privacy statement cannot be written.", content = @Content)
    public ResponseEntity<PrivacyStatementDTO> updatePrivacyStatement(@RequestBody PrivacyStatementDTO privacyStatement) {
        return ResponseEntity.ok(legalDocumentService.updatePrivacyStatement(privacyStatement));
    }
}
