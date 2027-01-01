package de.tum.cit.aet.artemis.localci.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.annotation.PostConstruct;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.type.CollectionType;
import tools.jackson.dataformat.yaml.YAMLMapper;

import de.tum.cit.aet.artemis.core.config.ProgrammingLanguageConfiguration;
import de.tum.cit.aet.artemis.core.service.ResourceLoaderService;
import de.tum.cit.aet.artemis.localci.web.BuildPhasesTemplateResource;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.build.BuildPhaseCondition;
import de.tum.cit.aet.artemis.programming.dto.BuildPhaseDTO;
import de.tum.cit.aet.artemis.programming.service.MavenCentralMirrorService;

/**
 * Handles the request to {@link BuildPhasesTemplateResource} and Artemis internal
 * requests to fetch template defaults for programming exercises.
 */
@Lazy
@Service
@Profile("localci")
public class BuildPhasesTemplateService {

    private static final Logger log = LoggerFactory.getLogger(BuildPhasesTemplateService.class);

    private final ProgrammingLanguageConfiguration programmingLanguageConfiguration;

    private final MavenCentralMirrorService mavenCentralMirrorService;

    private final Map<String, List<BuildPhaseDTO>> templateCache = new ConcurrentHashMap<>();

    private final ResourceLoaderService resourceLoaderService;

    private final BuildScriptProviderService buildScriptProviderService;

    private static final YAMLMapper yamlMapper = new YAMLMapper();

    public BuildPhasesTemplateService(ProgrammingLanguageConfiguration programmingLanguageConfiguration, ResourceLoaderService resourceLoaderService,
            BuildScriptProviderService buildScriptProviderService, MavenCentralMirrorService mavenCentralMirrorService) {
        this.mavenCentralMirrorService = mavenCentralMirrorService;
        this.programmingLanguageConfiguration = programmingLanguageConfiguration;
        this.resourceLoaderService = resourceLoaderService;
        this.buildScriptProviderService = buildScriptProviderService;
    }

    /**
     * Loads all YAML scripts from the "templates/phases" directory into the cache when the bean has been created.
     * EventListener cannot be used here, as the bean is lazy
     * <a href="https://docs.spring.io/spring-framework/reference/core/beans/context-introduction.html#context-functionality-events-annotation">Spring Docs</a>
     *
     * <p>
     * Templates are read, processed, and stored in the {@code templateCache}. Errors during loading are logged.
     */
    @PostConstruct
    public void cacheOnBoot() {
        // load all scripts into the cache
        var resources = this.resourceLoaderService.getFileResources(Path.of("templates", "phases"));
        for (var resource : resources) {
            try {
                String filename = resource.getFilename();
                if (filename == null || !filename.endsWith(".yaml")) {
                    continue;
                }
                String directory = resource.getURL().getPath().split("templates/phases/")[1].split("/")[0];
                String uniqueKey = directory + "_" + filename;
                String yamlString = readResourceAsString(resource);
                List<BuildPhaseDTO> phases = readBuildPhases(yamlString);
                templateCache.put(uniqueKey, phases);
            }
            catch (IOException | IllegalArgumentException e) {
                log.error("Failed to load template {}", resource.getFilename(), e);
            }
        }
    }

    /**
     * Reads a YAML representation string and deserializes it into a list of {@link BuildPhaseDTO}.
     *
     * @param yaml the YAML string that represents a list of BuildPhaseDTOs
     * @return a list of {@link BuildPhaseDTO} objects deserialized from the provided YAML string
     * @throws IOException if the YAML content is malformed and cannot be deserialized
     */
    private static List<BuildPhaseDTO> readBuildPhases(String yaml) throws IOException {
        CollectionType listOfBuildPhaseDTOType = yamlMapper.getTypeFactory().constructCollectionType(List.class, BuildPhaseDTO.class);
        try {
            return yamlMapper.readValue(yaml, listOfBuildPhaseDTOType);
        }
        // Jackson 3 exceptions are unchecked and no longer extend IOException, while every caller here recovers from an
        // unreadable template by catching IOException: cacheOnBoot logs it and keeps loading the remaining templates,
        // getDefaultBuildPlanPhasesFor returns null, and BuildPhasesTemplateResource answers 404. Translating at this
        // seam keeps those paths working instead of letting a malformed template - one supplied through
        // artemis.template-path, say - abort bean initialization or leave the endpoint answering 500.
        catch (JacksonException e) {
            throw new IOException("Failed to parse the build phases template", e);
        }
    }

    /**
     * Returns the file content of the template file for the given language and project type with the different options
     *
     * @param programmingLanguage the programming language for which the template file should be returned
     * @param projectType         the project type for which the template file should be returned. If omitted, a default depending on the language will be used.
     * @param staticAnalysis      whether the static analysis template should be used
     * @param sequentialRuns      whether the sequential runs template should be used
     * @return the requested template as a list of {@link BuildPhaseDTO} object
     * @throws IOException if the file does not exist
     */
    public List<BuildPhaseDTO> getBuildPlanPhasesFor(ProgrammingLanguage programmingLanguage, Optional<ProjectType> projectType, Boolean staticAnalysis, Boolean sequentialRuns)
            throws IOException {
        if (programmingLanguage.equals(ProgrammingLanguage.JAVA) && projectType.isEmpty()) {
            // to be backwards compatible, we assume that java exercises without project type are plain maven projects
            projectType = Optional.of(ProjectType.PLAIN_MAVEN);
        }
        String templateFileName = buildScriptProviderService.buildTemplateName(projectType, staticAnalysis, sequentialRuns, "yaml");
        String uniqueKey = programmingLanguage.name().toLowerCase(Locale.ROOT) + "_" + templateFileName;
        if (templateCache.containsKey(uniqueKey)) {
            return templateCache.get(uniqueKey);
        }

        String yamlString = null;
        try {
            var resource = phaseTemplate(programmingLanguage, templateFileName);
            if (resource != null && resource.exists()) {
                yamlString = readResourceAsString(resource);
            }
        }
        catch (IOException | IllegalArgumentException e) {
            log.error("No build plan phases found for key {}", uniqueKey, e);
        }

        if (yamlString == null) {
            return null;
        }

        List<BuildPhaseDTO> phases = readBuildPhases(yamlString);
        templateCache.put(uniqueKey, phases);
        return phases;
    }

    private Resource phaseTemplate(ProgrammingLanguage language, String fileName) {
        return resourceLoaderService.getResource(Path.of("templates", "phases", language.name().toLowerCase(Locale.ROOT), fileName));
    }

    /**
     * Reads the given resource and returns its content as a string.
     *
     * @param resource the resource to read from
     * @return the content of the resource as a string
     * @throws IOException if there is an error reading the file content
     */
    private static String readResourceAsString(final Resource resource) throws IOException {
        byte[] fileContent;
        try (InputStream inputStream = resource.getInputStream()) {
            fileContent = inputStream.readAllBytes();
        }
        return new String(fileContent, StandardCharsets.UTF_8);
    }

    /**
     * Returns the file content of the template file for the given exercise
     *
     * @param exercise    the exercise for which the template file should be returned
     * @param buildConfig its build configuration, which is stored separately and passed in because a not yet created
     *                        exercise has none stored
     * @return the requested template as a list of {@link BuildPhaseDTO} object
     */
    public List<BuildPhaseDTO> getDefaultBuildPlanPhasesFor(ProgrammingExercise exercise, ProgrammingExerciseBuildConfig buildConfig) {
        try {
            return getBuildPlanPhasesFor(exercise.getProgrammingLanguage(), Optional.ofNullable(exercise.getProjectType()), exercise.isStaticCodeAnalysisEnabled(),
                    buildConfig.hasSequentialTestRuns());
        }
        catch (IOException e) {
            log.info("No build phases for the settings of exercise {}", exercise.getId(), e);
        }
        return null;
    }

    /**
     * For exam exercises, default result-producing phases should only publish results after the due date.
     *
     * @param phases build phases to transform
     * @return transformed phases for exam defaults, otherwise the original list
     */
    public List<BuildPhaseDTO> applyExamDefaults(List<BuildPhaseDTO> phases) {
        if (phases == null) {
            return null;
        }
        return phases.stream().map(this::setAfterDueDateForResultPhases).toList();
    }

    private BuildPhaseDTO setAfterDueDateForResultPhases(BuildPhaseDTO phase) {
        if (phase.resultPaths() == null || phase.resultPaths().isEmpty() || phase.condition() == BuildPhaseCondition.AFTER_DUE_DATE) {
            return phase;
        }
        return new BuildPhaseDTO(phase.name(), phase.script(), BuildPhaseCondition.AFTER_DUE_DATE, phase.forceRun(), phase.resultPaths());
    }

    /**
     * Gets the default docker image based on the language and the project type specified.
     *
     * @param language    the programming language used, which determines the Docker image and flags
     * @param projectType an optional specifying the project type; influences the Docker configuration
     * @return the string of the docker image
     */
    private String getDefaultDockerImage(ProgrammingLanguage language, Optional<ProjectType> projectType) {
        if (projectType.isPresent() && ProjectType.XCODE.equals(projectType.get())) {
            // xcode does not support docker
            return null;
        }
        return programmingLanguageConfiguration.getImage(language, projectType);
    }

    /**
     * Selects the image when creating or explicitly recreating a default plan.
     *
     * @param exercise    the exercise whose template is used
     * @param buildConfig the build settings that determine the phases
     * @return the image to store with the plan
     */
    public String getTemplateDockerImageFor(ProgrammingExercise exercise, ProgrammingExerciseBuildConfig buildConfig) {
        return getTemplateDockerImageFor(exercise.getProgrammingLanguage(), Optional.ofNullable(exercise.getProjectType()), exercise.isStaticCodeAnalysisEnabled(),
                buildConfig.hasSequentialTestRuns());
    }

    /**
     * The prepared image contains only the two standard Java Gradle phases with the pinned template's repository URL.
     * Other plans and explicit administrator overrides keep their configured image.
     *
     * @param language       the programming language
     * @param projectType    the assignment and test project types
     * @param staticAnalysis whether the plan includes static analysis
     * @param sequentialRuns whether the plan runs tests in separate stages
     * @return the image for the selected template
     */
    public String getTemplateDockerImageFor(ProgrammingLanguage language, Optional<ProjectType> projectType, boolean staticAnalysis, boolean sequentialRuns) {
        String image = getDefaultDockerImageFor(language, projectType);
        if (language == ProgrammingLanguage.JAVA && projectType.filter(ProjectType::isGradle).isPresent() && !staticAnalysis && !sequentialRuns
                && programmingLanguageConfiguration.canUsePreparedJavaGradleImage() && mavenCentralMirrorService.usesMirror("https://reposilite.aet.cit.tum.de/releases")) {
            // An administrator can replace the YAML for this project type without changing the configured Docker image.
            String fileName = buildScriptProviderService.buildTemplateName(projectType, false, false, "yaml");
            if (phaseTemplate(language, fileName) instanceof ClassPathResource) {
                return image + "-gradle";
            }
        }
        return image;
    }

    /**
     * Fallback for an existing build container without an image, whose phases may have been customized.
     *
     * @param programmingExercise to get the default docker image for
     * @return the string of the docker image
     */
    public String getDefaultDockerImageFor(ProgrammingExercise programmingExercise) {
        return getDefaultDockerImageFor(programmingExercise.getProgrammingLanguage(), Optional.ofNullable(programmingExercise.getProjectType()));
    }

    /**
     * Gets the default docker image for the specified programming language and project type.
     *
     * @param programmingLanguage to get the image for
     * @param projectType         to get the image for
     * @return the string of the docker image
     */
    public String getDefaultDockerImageFor(ProgrammingLanguage programmingLanguage, Optional<ProjectType> projectType) {
        if (programmingLanguage.equals(ProgrammingLanguage.JAVA) && projectType.isEmpty()) {
            // to be backwards compatible, we assume that java exercises without project type are plain maven projects
            projectType = Optional.of(ProjectType.PLAIN_MAVEN);
        }
        return getDefaultDockerImage(programmingLanguage, projectType);
    }
}
