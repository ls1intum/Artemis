package de.tum.cit.aet.artemis.admin.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import jakarta.validation.Valid;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.admin.dto.ExerciseStatementStylesheetDTO;
import de.tum.cit.aet.artemis.admin.dto.UpdateExerciseStatementStylesheetDTO;
import de.tum.cit.aet.artemis.admin.service.ExerciseStatementStylesheetService;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAdmin;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;

/** Administration of the deployment stylesheet used by exercise problem statements. */
@Profile(PROFILE_CORE)
@EnforceAdmin
@Lazy
@FeatureUsage(UserFeature.EXERCISE_STATEMENT_STYLESHEET)
@RestController
@RequestMapping("api/admin/")
public class AdminExerciseStatementStylesheetResource {

    private final ExerciseStatementStylesheetService stylesheetService;

    public AdminExerciseStatementStylesheetResource(ExerciseStatementStylesheetService stylesheetService) {
        this.stylesheetService = stylesheetService;
    }

    /**
     * Gets the current stylesheet and whether it is editable on this deployment.
     *
     * @return the stylesheet including its current revision
     */
    @GetMapping("exercise-statement-stylesheet")
    public ResponseEntity<ExerciseStatementStylesheetDTO> getExerciseStatementStylesheet() {
        return ResponseEntity.ok(stylesheetService.getStylesheet());
    }

    /**
     * Updates the stylesheet if its content still matches the submitted revision.
     *
     * @param update the replacement CSS and the revision originally loaded by the administrator
     * @return the saved stylesheet with its new revision
     */
    @PutMapping("exercise-statement-stylesheet")
    public ResponseEntity<ExerciseStatementStylesheetDTO> updateExerciseStatementStylesheet(@Valid @RequestBody UpdateExerciseStatementStylesheetDTO update) {
        return ResponseEntity.ok(stylesheetService.updateStylesheet(update));
    }
}
