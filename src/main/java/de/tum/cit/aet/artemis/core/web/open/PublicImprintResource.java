package de.tum.cit.aet.artemis.core.web.open;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import jakarta.ws.rs.BadRequestException;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.admin.dto.ImprintDTO;
import de.tum.cit.aet.artemis.admin.service.LegalDocumentService;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceNothing;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for retrieving the imprint.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.LEGAL_PAGES)
@RestController
@RequestMapping("api/core/public/")
public class PublicImprintResource {

    private final LegalDocumentService legalDocumentService;

    public PublicImprintResource(LegalDocumentService legalDocumentService) {
        this.legalDocumentService = legalDocumentService;
    }

    /**
     * GET /imprint : Returns the imprint if you want to view it.
     * not secured as anybody should be able to see the imprint (even if not logged in)
     *
     * @param language the language of the imprint
     * @return the ResponseEntity with status 200 (OK) and with body the imprint
     */
    @GetMapping("imprint")
    @EnforceNothing
    @Operation(summary = "Get the imprint", description = "Needs no login. If there is no imprint in the requested language, the response contains the one in the other language.")
    @ApiResponse(responseCode = "200", description = "The imprint.")
    @ApiResponse(responseCode = "400", description = "The language is missing or not supported, or there is no imprint in any language.", content = @Content)
    @ApiResponse(responseCode = "500", description = "The file of the imprint cannot be read.", content = @Content)
    public ResponseEntity<ImprintDTO> getImprint(@Parameter(description = "The short name of the language, en or de.") @RequestParam("language") String language) {
        if (!Language.isValidShortName(language)) {
            throw new BadRequestException("Language not supported");
        }
        return ResponseEntity.ok(legalDocumentService.getImprint(Language.fromLanguageShortName(language)));
    }
}
