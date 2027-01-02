package de.tum.cit.aet.artemis.localci.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.core.config.ProgrammingLanguageConfiguration;
import de.tum.cit.aet.artemis.core.service.ResourceLoaderService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.service.MavenCentralMirrorService;

/**
 * Covers image selection for default plans and handling of malformed build phase templates.
 * <p>
 * Jackson 3 raises an unchecked {@code JacksonException} where Jackson 2 raised a {@code JsonProcessingException}
 * extending {@link java.io.IOException}, so the recovery paths in {@link BuildPhasesTemplateService} - which all catch
 * {@code IOException} - would stop seeing a malformed template unless the service translates it. These tests pin that
 * translation, because a template reached through {@code artemis.template-path} is administrator-supplied and can be
 * malformed in production.
 */
@ExtendWith(MockitoExtension.class)
class BuildPhasesTemplateServiceTest {

    /** A mapping where the template format requires a list, which the deserializer cannot bind. */
    private static final String MALFORMED_TEMPLATE = "phases: not-a-list";

    private static final String TEMPLATE_FILE_NAME = "template.yaml";

    @Mock
    private ProgrammingLanguageConfiguration programmingLanguageConfiguration;

    @Mock
    private ResourceLoaderService resourceLoaderService;

    @Mock
    private BuildScriptProviderService buildScriptProviderService;

    private final MavenCentralMirrorService mirrorService = new MavenCentralMirrorService();

    private BuildPhasesTemplateService service;

    @BeforeEach
    void setUp() {
        service = new BuildPhasesTemplateService(programmingLanguageConfiguration, resourceLoaderService, buildScriptProviderService, mirrorService);
    }

    @ParameterizedTest
    @EnumSource(value = ProjectType.class, names = { "PLAIN_GRADLE", "GRADLE_GRADLE" })
    void usesPreparedImageOnlyForMatchingJavaGradleTemplates(ProjectType type) {
        var project = Optional.of(type);
        var exercise = new ProgrammingExercise();
        exercise.setProgrammingLanguage(ProgrammingLanguage.JAVA);
        exercise.setProjectType(type);
        var config = new ProgrammingExerciseBuildConfig();
        when(programmingLanguageConfiguration.getImage(ProgrammingLanguage.JAVA, project)).thenReturn("java");
        when(programmingLanguageConfiguration.canUsePreparedJavaGradleImage()).thenReturn(true);
        var path = Path.of("templates", "phases", "java", "plain_gradle.yaml");
        when(buildScriptProviderService.buildTemplateName(project, false, false, "yaml")).thenReturn("plain_gradle.yaml");
        when(resourceLoaderService.getResource(path)).thenReturn(new ClassPathResource(path.toString()));

        assertThat(service.getTemplateDockerImageFor(exercise, config)).isEqualTo("java");
        ReflectionTestUtils.setField(mirrorService, "mirrorUrl", "https://mirror.example.org/releases");
        assertThat(service.getTemplateDockerImageFor(exercise, config)).isEqualTo("java");
        ReflectionTestUtils.setField(mirrorService, "mirrorUrl", " https://reposilite.aet.cit.tum.de/releases ");
        assertThat(service.getTemplateDockerImageFor(exercise, config)).isEqualTo("java-gradle");
        assertThat(service.getTemplateDockerImageFor(ProgrammingLanguage.JAVA, project, false, false)).isEqualTo("java-gradle");
        assertThat(service.getDefaultDockerImageFor(ProgrammingLanguage.JAVA, project)).as("fallback in the template response").isEqualTo("java");
        assertThat(service.getDefaultDockerImageFor(exercise)).as("fallback for a stored plan").isEqualTo("java");

        config.setSequentialTestRuns(true);
        assertThat(service.getTemplateDockerImageFor(exercise, config)).isEqualTo("java");
        config.setSequentialTestRuns(false);
        exercise.setStaticCodeAnalysisEnabled(true);
        assertThat(service.getTemplateDockerImageFor(exercise, config)).isEqualTo("java");

        exercise.setStaticCodeAnalysisEnabled(false);
        when(resourceLoaderService.getResource(path)).thenReturn(new FileSystemResource(path));
        assertThat(service.getTemplateDockerImageFor(exercise, config)).as("custom phase template").isEqualTo("java");
    }

    @Test
    void keepsConfiguredImagesForOtherPlansAndOverrides() {
        ReflectionTestUtils.setField(mirrorService, "mirrorUrl", "https://reposilite.aet.cit.tum.de/releases");
        var gradle = Optional.of(ProjectType.PLAIN_GRADLE);
        var maven = Optional.of(ProjectType.PLAIN_MAVEN);
        when(programmingLanguageConfiguration.getImage(ProgrammingLanguage.JAVA, gradle)).thenReturn("custom");
        when(programmingLanguageConfiguration.getImage(ProgrammingLanguage.JAVA, maven)).thenReturn("maven");
        when(programmingLanguageConfiguration.getImage(ProgrammingLanguage.KOTLIN, gradle)).thenReturn("kotlin");

        assertThat(service.getTemplateDockerImageFor(ProgrammingLanguage.JAVA, gradle, false, false)).isEqualTo("custom");
        assertThat(service.getTemplateDockerImageFor(ProgrammingLanguage.JAVA, maven, false, false)).isEqualTo("maven");
        assertThat(service.getTemplateDockerImageFor(ProgrammingLanguage.JAVA, Optional.empty(), false, false)).isEqualTo("maven");
        assertThat(service.getTemplateDockerImageFor(ProgrammingLanguage.KOTLIN, gradle, false, false)).isEqualTo("kotlin");
    }

    private void givenTheTemplateOnDiskIsMalformed() {
        when(buildScriptProviderService.buildTemplateName(any(), any(), any(), eq("yaml"))).thenReturn(TEMPLATE_FILE_NAME);
        when(resourceLoaderService.getResource(any(Path.class))).thenReturn(new ByteArrayResource(MALFORMED_TEMPLATE.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void shouldReportAMalformedTemplateAsAnIOException() {
        givenTheTemplateOnDiskIsMalformed();

        // Not a JacksonException: the declared IOException is the contract every caller recovers from.
        assertThatIOException().isThrownBy(() -> service.getBuildPlanPhasesFor(ProgrammingLanguage.JAVA, Optional.of(ProjectType.PLAIN_MAVEN), false, false));
    }

    @Test
    void shouldTreatAMalformedTemplateAsAbsentForAnExercise() {
        givenTheTemplateOnDiskIsMalformed();

        var exercise = new ProgrammingExercise();
        exercise.setProgrammingLanguage(ProgrammingLanguage.JAVA);
        exercise.setProjectType(ProjectType.PLAIN_MAVEN);

        // The exercise keeps its own configuration rather than the request failing.
        assertThat(service.getDefaultBuildPlanPhasesFor(exercise, new ProgrammingExerciseBuildConfig())).isNull();
    }

    @Test
    void shouldKeepBootingWhenATemplateIsMalformed() throws Exception {
        Resource malformedTemplate = mock(Resource.class);
        when(malformedTemplate.getFilename()).thenReturn(TEMPLATE_FILE_NAME);
        when(malformedTemplate.getURL()).thenReturn(URI.create("file:/artemis/templates/phases/java/" + TEMPLATE_FILE_NAME).toURL());
        when(malformedTemplate.getInputStream()).thenReturn(new ByteArrayInputStream(MALFORMED_TEMPLATE.getBytes(StandardCharsets.UTF_8)));
        when(resourceLoaderService.getFileResources(any(Path.class))).thenReturn(new Resource[] { malformedTemplate });

        // @PostConstruct: an escaping exception here would abort bean initialization instead of being logged.
        assertThatCode(service::cacheOnBoot).doesNotThrowAnyException();
    }
}
