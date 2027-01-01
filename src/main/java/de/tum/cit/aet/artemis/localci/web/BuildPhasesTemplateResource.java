package de.tum.cit.aet.artemis.localci.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_LOCALCI;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.localci.dto.BuildPhasesTemplateDTO;
import de.tum.cit.aet.artemis.localci.service.BuildPhasesTemplateService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.dto.BuildPhaseDTO;

/**
 * Service for retrieving build phases template files based on the programming language, project type, and
 * the different options (static analysis, sequential runs) as well as the default
 * image for the programming language and project type for the artemis instance.
 */
@Profile(PROFILE_LOCALCI)
@Lazy
@FeatureUsage(UserFeature.PROGRAMMING_AUTHORING)
@RestController
@RequestMapping("api/localci/phases/")
public class BuildPhasesTemplateResource {

    private static final Logger log = LoggerFactory.getLogger(BuildPhasesTemplateResource.class);

    private final BuildPhasesTemplateService buildPhasesTemplateService;

    /**
     * Constructor for the BuildPhasesTemplateResource
     *
     * @param buildPhasesTemplateService the service for retrieving the build phases template files
     */
    public BuildPhasesTemplateResource(BuildPhasesTemplateService buildPhasesTemplateService) {
        this.buildPhasesTemplateService = buildPhasesTemplateService;
    }

    /**
     * GET /api/localci/phases/templates/:language/:projectType : Get the build phases template for the given programming language and project type<br/>
     * GET /api/localci/phases/templates/:language : Get the build phases template for the given programming language
     * <p>
     * The build plan phases contain the default build plan configuration for new programming exercises.
     *
     * @param language       The programming language for which the build phases template file should be returned
     * @param projectType    The project type for which the template file should be returned. If omitted, a default depending on the language will be used.
     * @param staticAnalysis Whether the static analysis template should be used
     * @param sequentialRuns Whether the sequential runs template should be used
     * @param examMode       Whether the template is requested for exam mode
     * @return The requested build plan phases, or 404 if the file doesn't exist
     */
    @GetMapping({ "templates/{language}/{projectType}", "templates/{language}" })
    @EnforceAtLeastStudent
    public ResponseEntity<BuildPhasesTemplateDTO> getBuildPhasesTemplate(@PathVariable ProgrammingLanguage language, @PathVariable Optional<ProjectType> projectType,
            @RequestParam(value = "staticAnalysis", defaultValue = "false") boolean staticAnalysis,
            @RequestParam(value = "sequentialRuns", defaultValue = "false") boolean sequentialRuns, @RequestParam(value = "examMode") boolean examMode) {
        log.debug("REST request to get phases template for programming language {} and project type {}, static Analysis: {}, sequential Runs {}, exam mode {}", language,
                projectType, staticAnalysis, sequentialRuns, examMode);

        return getBuildPhasesTemplateFileContentWithResponse(language, projectType, staticAnalysis, sequentialRuns, examMode);
    }

    /**
     * Returns the content of the template file for the given language and project type as JSON. The build phases in
     * the templates directory only specify the actual actions, since an Artemis admin is allowed to change the
     * docker image and flags we intersect and inject the values for the particular instance before sending it to the
     * client.
     *
     * @param language            The programming language for which the template file should be returned
     * @param optionalProjectType The project type for which the template file should be returned. If omitted, a default depending on the language will be used.
     * @param staticAnalysis      Whether the static analysis template should be used
     * @param sequentialRuns      Whether the sequential runs template should be used
     * @param examMode            Whether the exercise is in exam mode
     * @return The requested build plan phases, or 404 if the phases don't exist
     */
    private ResponseEntity<BuildPhasesTemplateDTO> getBuildPhasesTemplateFileContentWithResponse(ProgrammingLanguage language, Optional<ProjectType> optionalProjectType,
            boolean staticAnalysis, boolean sequentialRuns, boolean examMode) {
        try {
            List<BuildPhaseDTO> phases = buildPhasesTemplateService.getBuildPlanPhasesFor(language, optionalProjectType, staticAnalysis, sequentialRuns);
            if (phases == null) {
                return ResponseEntity.notFound().build();
            }
            if (examMode) {
                phases = buildPhasesTemplateService.applyExamDefaults(phases);
            }
            final String image = buildPhasesTemplateService.getTemplateDockerImageFor(language, optionalProjectType, staticAnalysis, sequentialRuns);

            return ResponseEntity.ok(new BuildPhasesTemplateDTO(phases, image, buildPhasesTemplateService.getDefaultDockerImageFor(language, optionalProjectType)));
        }
        catch (IOException ex) {
            log.warn("Error when retrieving phases template file", ex);
            return ResponseEntity.notFound().build();
        }
    }
}
