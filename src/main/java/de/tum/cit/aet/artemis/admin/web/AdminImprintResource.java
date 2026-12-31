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

import de.tum.cit.aet.artemis.admin.dto.ImprintDTO;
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
 * REST controller for editing the imprint as an admin.
 */
@Profile(PROFILE_CORE)
@EnforceAdmin
@Lazy
@FeatureUsage(UserFeature.LEGAL_PAGES)
@RestController
@SuppressWarnings("deprecation")
@RequestMapping("api/admin/")
public class AdminImprintResource {

    private final LegalDocumentService legalDocumentService;

    public AdminImprintResource(LegalDocumentService legalDocumentService) {
        this.legalDocumentService = legalDocumentService;
    }

    /**
     * GET /imprint-for-update : Returns the imprint if you want to update it.
     * only accessible for admins
     *
     * @param language the language of the imprint
     * @return the ResponseEntity with status 200 (OK) and with body the imprint with the given language
     */
    @GetMapping("imprint-for-update")
    @Operation(summary = "Get the imprint for editing", description = "Unlike the public endpoint, it never returns the imprint in the other language.")
    @ApiResponse(responseCode = "200", description = "The imprint, without a text if there is none in this language.")
    @ApiResponse(responseCode = "400", description = "The language is missing or not supported.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not an administrator, or the server requires a sign-in with an approved passkey.", content = @Content)
    @ApiResponse(responseCode = "500", description = "The file of the imprint cannot be read.", content = @Content)
    public ResponseEntity<ImprintDTO> getImprintForUpdate(@Parameter(description = "The short name of the language, en or de.") @RequestParam("language") String language) {
        if (!Language.isValidShortName(language)) {
            throw new BadRequestException("Language not supported");
        }
        return ResponseEntity.ok(legalDocumentService.getImprintForUpdate(Language.fromLanguageShortName(language)));
    }

    /**
     * PUT /imprint : Updates the imprint. If it doesn't exist it will be created
     *
     * @param imprint the imprint to update
     * @return the ResponseEntity with status 200 (OK) and with body the updated imprint
     */
    @PutMapping("imprint")
    @Operation(summary = "Save the imprint", description = "Replaces the whole text in the language of the body, or creates it if there is none. The body needs a text, the type and the language.")
    @ApiResponse(responseCode = "200", description = "The saved imprint.")
    @ApiResponse(responseCode = "400", description = "The text is blank, or the body is missing or names an unknown type or language.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not an administrator, or the server requires a sign-in with an approved passkey.", content = @Content)
    @ApiResponse(responseCode = "500", description = "The file of the imprint cannot be written.", content = @Content)
    public ResponseEntity<ImprintDTO> updateImprint(@RequestBody ImprintDTO imprint) {
        return ResponseEntity.ok(legalDocumentService.updateImprint(imprint));
    }
}
