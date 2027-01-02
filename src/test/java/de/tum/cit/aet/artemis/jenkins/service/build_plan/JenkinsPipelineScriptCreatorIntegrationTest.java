package de.tum.cit.aet.artemis.jenkins.service.build_plan;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationJenkinsLocalVCTest;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.build.BuildPlan;
import de.tum.cit.aet.artemis.programming.service.ProgrammingLanguageFeatureService;

class JenkinsPipelineScriptCreatorIntegrationTest extends AbstractProgrammingIntegrationJenkinsLocalVCTest {

    @Autowired
    private ProgrammingLanguageFeatureService programmingLanguageFeatureService;

    private ProgrammingExercise programmingExercise;

    @BeforeEach
    void init() {
        var course = courseUtilService.addEmptyCourse();

        programmingExercise = new ProgrammingExercise();
        programmingExercise.setProgrammingLanguage(ProgrammingLanguage.JAVA);
        programmingExercise.setProjectType(ProjectType.MAVEN_MAVEN);
        programmingExercise.setStaticCodeAnalysisEnabled(true);
        programmingExercise.setReleaseDate(null);
        course.addExercises(programmingExercise);
        programmingExercise.generateAndSetProjectKey();

        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        var buildConfig = new ProgrammingExerciseBuildConfig();
        buildConfig.setSequentialTestRuns(false);
        programmingExerciseBuildConfigRepository.saveForExercise(buildConfig, programmingExercise);
    }

    @Test
    void testBuildPlanCreation() {
        jenkinsPipelineScriptCreator.createBuildPlanForExercise(programmingExercise);
        Optional<BuildPlan> optionalBuildPlan = buildPlanRepository.findByProgrammingExercises_IdWithProgrammingExercises(programmingExercise.getId());
        assertThat(optionalBuildPlan).isPresent();
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @MethodSource("de.tum.cit.aet.artemis.programming.util.ArgumentSources#generateJenkinsSupportedLanguages")
    void testBuildPlanCreationForEveryLanguage(ProgrammingLanguage language) {
        programmingExercise.setProgrammingLanguage(language);
        programmingExercise.setProjectType(programmingLanguageFeatureService.getProgrammingLanguageFeatures(language).projectTypes().stream().findFirst().orElse(null));

        jenkinsPipelineScriptCreator.createBuildPlanForExercise(programmingExercise);

        BuildPlan buildPlan = buildPlanRepository.findByProgrammingExercises_IdWithProgrammingExercises(programmingExercise.getId()).orElseThrow();
        assertThat(buildPlan.getBuildPlan()).isNotBlank().doesNotContain("#isStaticCodeAnalysisEnabled", "#dockerImage", "#dockerArgs");
    }

    @Test
    void testReplacements() {
        jenkinsPipelineScriptCreator.createBuildPlanForExercise(programmingExercise);
        BuildPlan buildPlan = buildPlanRepository.findByProgrammingExercises_IdWithProgrammingExercises(programmingExercise.getId()).orElseThrow();
        assertThat(buildPlan.getBuildPlan()).doesNotContain("#isStaticCodeAnalysisEnabled", "#dockerImage", "#dockerArgs").contains("isSolutionBuild");
    }

    @Test
    void testBuildPlanRecreation() {
        jenkinsPipelineScriptCreator.createBuildPlanForExercise(programmingExercise);
        BuildPlan oldBuildPlan = buildPlanRepository.findByProgrammingExercises_IdWithProgrammingExercises(programmingExercise.getId()).orElseThrow();
        assertThat(oldBuildPlan).isNotNull();
        assertThat(oldBuildPlan.getBuildPlan()).contains("isStaticCodeAnalysisEnabled = true");

        // change exercise attributes
        programmingExercise.setStaticCodeAnalysisEnabled(false);
        jenkinsPipelineScriptCreator.createBuildPlanForExercise(programmingExercise);

        BuildPlan newBuildPlan = buildPlanRepository.findByProgrammingExercises_IdWithProgrammingExercises(programmingExercise.getId()).orElseThrow();
        assertThat(newBuildPlan.getBuildPlan()).contains("isStaticCodeAnalysisEnabled = false");
    }
}
