package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.profile;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import tools.jackson.core.JacksonException;

import de.tum.cit.aet.artemis.core.config.ProgrammingLanguageConfiguration;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationToolchain;
import de.tum.cit.aet.artemis.hyperion.runtime.verification.PythonTestHarness;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.dto.BuildPhaseDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPlanPhasesDTO;

/** Qualified exercise configurations. Python has no project type. The original java-gradle worker serves both Java build tools. */
public final class LanguageGenerationProfile {

    private record Profile(GenerationToolchain toolchain, ProgrammingLanguage language, Map<ProjectType, GenerationBuildTool> projectTypes,
            @Nullable GenerationBuildTool defaultBuildTool) {

        @Nullable
        GenerationBuildTool buildTool(@Nullable ProjectType type) {
            return type == null ? defaultBuildTool : projectTypes.get(type);
        }
    }

    private static final List<Profile> PROFILES = List.of(
            new Profile(GenerationToolchain.JAVA_GRADLE, ProgrammingLanguage.JAVA,
                    Map.of(ProjectType.PLAIN_GRADLE, GenerationBuildTool.GRADLE, ProjectType.GRADLE_GRADLE, GenerationBuildTool.GRADLE, ProjectType.PLAIN_MAVEN,
                            GenerationBuildTool.MAVEN, ProjectType.MAVEN_MAVEN, GenerationBuildTool.MAVEN),
                    null),
            new Profile(GenerationToolchain.PYTHON_PYTEST, ProgrammingLanguage.PYTHON, Map.of(), GenerationBuildTool.PYTEST));

    private static final List<BuildPhaseDTO> PYTHON_PHASES = List.of(new BuildPhaseDTO("compile", PythonTestHarness.COMPILE, null, false, null),
            new BuildPhaseDTO("test", PythonTestHarness.TEST, null, false, List.of(PythonTestHarness.REPORTS)));

    private LanguageGenerationProfile() {
    }

    public static GenerationToolchain toolchainFor(ProgrammingExercise exercise) {
        return requireProfile(exercise).toolchain();
    }

    public static GenerationBuildTool buildToolFor(ProgrammingExercise exercise) {
        return requireProfile(exercise).buildTool(exercise.getProjectType());
    }

    public static String namespaceFor(ProgrammingExercise exercise) {
        return exercise.getProgrammingLanguage() == ProgrammingLanguage.PYTHON ? PythonTestHarness.ASSIGNMENT : exercise.getPackageName();
    }

    public static boolean supportsAdaptation(ProgrammingExercise exercise) {
        return exercise.getProgrammingLanguage() == ProgrammingLanguage.JAVA;
    }

    static Set<ProgrammingLanguage> supportedLanguages(Predicate<GenerationToolchain> available) {
        return PROFILES.stream().filter(profile -> available.test(profile.toolchain())).map(Profile::language).collect(Collectors.toUnmodifiableSet());
    }

    static boolean isSupported(@Nullable ProgrammingExercise exercise, @Nullable ProgrammingExerciseBuildConfig buildConfig, ProgrammingLanguageConfiguration images) {
        return exercise != null && !exercise.isExamExercise() && profileFor(exercise) != null && !Boolean.TRUE.equals(exercise.isStaticCodeAnalysisEnabled()) && buildConfig != null
                && !buildConfig.hasSequentialTestRuns() && (exercise.getProgrammingLanguage() != ProgrammingLanguage.PYTHON || usesDefaultPythonBuild(buildConfig, images));
    }

    private static boolean usesDefaultPythonBuild(ProgrammingExerciseBuildConfig config, ProgrammingLanguageConfiguration images) {
        String assignment = config.getAssignmentCheckoutPath();
        String tests = config.getTestCheckoutPath();
        if (config.getCheckoutSolutionRepository() || (assignment != null && !assignment.isBlank() && !assignment.equals("/assignment") && !assignment.equals("assignment"))
                || (tests != null && !tests.isBlank() && !tests.equals("/"))) {
            return false;
        }
        // LocalCI stores the expanded default plan on creation. A custom build could grade different files or execute different commands.
        if (config.getBuildPlanConfiguration() == null) {
            return true;
        }
        try {
            var plan = BuildPlanPhasesDTO.fromBuildPlanConfiguration(config.getBuildPlanConfiguration());
            return plan.containers() == null && PYTHON_PHASES.equals(plan.phases())
                    && (plan.dockerImage() == null || plan.dockerImage().equals(images.getImage(ProgrammingLanguage.PYTHON, Optional.empty())));
        }
        catch (JacksonException invalidConfiguration) {
            return false;
        }
    }

    private static Profile requireProfile(ProgrammingExercise exercise) {
        Profile profile = profileFor(exercise);
        if (profile == null) {
            throw new IllegalArgumentException("No authoring toolchain is qualified for this exercise");
        }
        return profile;
    }

    @Nullable
    private static Profile profileFor(ProgrammingExercise exercise) {
        return PROFILES.stream().filter(profile -> profile.language() == exercise.getProgrammingLanguage() && profile.buildTool(exercise.getProjectType()) != null).findFirst()
                .orElse(null);
    }
}
