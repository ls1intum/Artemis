package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.profile;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ClassPathResource;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.dataformat.yaml.YAMLMapper;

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

/** Qualified exercise configurations. Python and OCaml have no project type. The original java-gradle worker serves both Java build tools. */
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
            new Profile(GenerationToolchain.PYTHON_PYTEST, ProgrammingLanguage.PYTHON, Map.of(), GenerationBuildTool.PYTEST),
            new Profile(GenerationToolchain.C_GCC, ProgrammingLanguage.C, Map.of(ProjectType.GCC, GenerationBuildTool.GCC), null),
            new Profile(GenerationToolchain.OCAML_DUNE, ProgrammingLanguage.OCAML, Map.of(), GenerationBuildTool.DUNE));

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
        return exercise.getProgrammingLanguage() == ProgrammingLanguage.JAVA ? exercise.getPackageName() : "assignment";
    }

    public static boolean supportsAdaptation(ProgrammingExercise exercise) {
        return exercise.getProgrammingLanguage() == ProgrammingLanguage.JAVA;
    }

    static Set<ProgrammingLanguage> supportedLanguages(Predicate<GenerationToolchain> available) {
        return PROFILES.stream().filter(profile -> available.test(profile.toolchain())).map(Profile::language).collect(Collectors.toUnmodifiableSet());
    }

    static boolean isSupported(@Nullable ProgrammingExercise exercise, @Nullable ProgrammingExerciseBuildConfig buildConfig, ProgrammingLanguageConfiguration images) {
        return exercise != null && !exercise.isExamExercise() && profileFor(exercise) != null && !Boolean.TRUE.equals(exercise.isStaticCodeAnalysisEnabled()) && buildConfig != null
                && !buildConfig.hasSequentialTestRuns() && (exercise.getProgrammingLanguage() == ProgrammingLanguage.JAVA || usesDefaultBuild(exercise, buildConfig, images));
    }

    private static boolean usesDefaultBuild(ProgrammingExercise exercise, ProgrammingExerciseBuildConfig config, ProgrammingLanguageConfiguration images) {
        boolean ocaml = exercise.getProgrammingLanguage() == ProgrammingLanguage.OCAML;
        String tests = exercise.getProgrammingLanguage() == ProgrammingLanguage.PYTHON ? "" : "tests";
        if (config.getCheckoutSolutionRepository() != ocaml || !usesCheckout(config.getAssignmentCheckoutPath(), "assignment") || !usesCheckout(config.getTestCheckoutPath(), tests)
                || ocaml && !usesCheckout(config.getSolutionCheckoutPath(), "solution")) {
            return false;
        }
        // LocalCI stores the expanded default plan on creation. A custom build could grade different files or execute different commands.
        if (config.getBuildPlanConfiguration() == null) {
            return true;
        }
        try {
            var plan = BuildPlanPhasesDTO.fromBuildPlanConfiguration(config.getBuildPlanConfiguration());
            List<BuildPhaseDTO> expected = switch (exercise.getProgrammingLanguage()) {
                case PYTHON -> PYTHON_PHASES;
                case C -> phases("c/gcc");
                case OCAML -> phases("ocaml/default");
                default -> throw new IllegalArgumentException("Expected a structured generation profile");
            };
            return plan.containers() == null && expected.equals(plan.phases()) && (plan.dockerImage() == null
                    || plan.dockerImage().equals(images.getImage(exercise.getProgrammingLanguage(), Optional.ofNullable(exercise.getProjectType()))));
        }
        catch (JacksonException | IOException _) {
            return false;
        }
    }

    private static boolean usesCheckout(@Nullable String path, String expected) {
        return path == null || path.isBlank() || path.equals(expected) || path.equals("/" + expected);
    }

    private static List<BuildPhaseDTO> phases(String templateName) throws IOException {
        var template = new ClassPathResource("templates/phases/" + templateName + ".yaml");
        return new YAMLMapper().readValue(template.getContentAsByteArray(), new TypeReference<List<BuildPhaseDTO>>() {
        });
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
