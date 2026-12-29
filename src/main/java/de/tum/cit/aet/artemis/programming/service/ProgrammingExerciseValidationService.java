package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.ALLOWED_CHECKOUT_DIRECTORY;
import static de.tum.cit.aet.artemis.core.config.Constants.MAX_BUILD_PLAN_CONFIGURATION_LENGTH;
import static de.tum.cit.aet.artemis.core.config.Constants.MAX_DOCKER_FLAGS_LENGTH;
import static de.tum.cit.aet.artemis.core.config.Constants.MAX_ENVIRONMENT_VARIABLES_DOCKER_FLAG_LENGTH;
import static de.tum.cit.aet.artemis.core.config.Constants.MAX_PACKAGE_NAME_LENGTH;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.buildagent.dto.DockerFlagsDTO;
import de.tum.cit.aet.artemis.core.config.AllowedDockerRegistries;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ErrorConstants;
import de.tum.cit.aet.artemis.core.service.ProfileService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.localci.service.ci.ContinuousIntegrationService;
import de.tum.cit.aet.artemis.localvc.service.BranchRegexSyntax;
import de.tum.cit.aet.artemis.localvc.service.vcs.VersionControlService;
import de.tum.cit.aet.artemis.programming.domain.BuildTimeWindow;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;
import de.tum.cit.aet.artemis.programming.dto.BuildContainerDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildContainerDockerFlagsDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPlanPhasesDTO;
import de.tum.cit.aet.artemis.programming.exception.ProgrammingExerciseErrorKeys;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseTestCaseRepository;

@Service
@Lazy
@Profile(PROFILE_CORE)
public class ProgrammingExerciseValidationService {

    private static final Logger log = LoggerFactory.getLogger(ProgrammingExerciseValidationService.class);

    /** The branch regex is stored in a column of this length. */
    private static final int MAX_BRANCH_REGEX_LENGTH = 128;

    /** A run of whitespace, which a project key may not contain. */
    private static final Pattern WHITESPACE_RUN = Pattern.compile("\\s+");

    // The minimum memory that a Docker container can be assigned is 6MB. This is a Docker limitation.
    private static final int MIN_DOCKER_MEMORY_MB = 6;

    /**
     * Java package name Regex according to Java 14 JLS
     * (<a href="https://docs.oracle.com/javase/specs/jls/se14/html/jls-7.html#jls-7.4.1">https://docs.oracle.com/javase/specs/jls/se14/html/jls-7.html#jls-7.4.1</a>)
     * with the restriction to a-z,A-Z,_ as "Java letter" and 0-9 as digits due to JavaScript/Browser Unicode character class limitations
     */
    private static final String PACKAGE_NAME_REGEX_FOR_JAVA_KOTLIN = "^(?!.*(?:\\.|^)(?:abstract|continue|for|new|switch|assert|default|if|package|synchronized|boolean|do|goto|private|this|break|double|implements|protected|throw|byte|else|import|public|throws|case|enum|instanceof|return|transient|catch|extends|int|short|try|char|final|interface|static|void|class|finally|long|strictfp|volatile|const|float|native|super|while|_|true|false|null)(?:\\.|$))[A-Z_a-z]\\w*(?:\\.[A-Z_a-z]\\w*){0,255}$";

    /**
     * Swift package name Regex derived from
     * (<a href="https://docs.swift.org/swift-book/ReferenceManual/LexicalStructure.html#ID412">https://docs.swift.org/swift-book/ReferenceManual/LexicalStructure.html#ID412</a>),
     * with the restriction to a-z,A-Z as "Swift letter" and 0-9 as digits where no separators are allowed
     */
    private static final String PACKAGE_NAME_REGEX_FOR_SWIFT = "^(?!(?:associatedtype|class|deinit|enum|extension|fileprivate|func|import|init|inout|internal|let|open|operator|private|protocol|public|rethrows|static|struct|subscript|typealias|var|break|case|continue|default|defer|do|else|fallthrough|for|guard|if|in|repeat|return|switch|where|while|as|Any|catch|false|is|nil|super|self|Self|throw|throws|true|try|_|[sS]wift)$)[A-Za-z][\\dA-Za-z]*$";

    /**
     * Go package name Regex derived from <a href="https://go.dev/ref/spec#Package_clause">The Go Programming Language Specification</a> limited to ASCII. Package names are
     * identifiers.
     * They allow letters, digits and underscore. They cannot start with a digit. The package name cannot be a keyword or "_".
     */
    private static final String PACKAGE_NAME_REGEX_FOR_GO = "^(?!(?:break|default|func|interface|select|case|defer|go|map|struct|chan|else|goto|package|switch|const|fallthrough|if|range|type|continue|for|import|return|var|_)$)[A-Za-z_][A-Za-z0-9_]*$";

    /**
     * Dart package name Regex derived from <a href="https://dart.dev/tools/pub/pubspec#name">the pubspec file reference</a>. The reserved words not usable as identifiers are
     * derived from <a href="https://spec.dart.dev/DartLangSpecDraft.pdf">the Dart Programming Language Specification</a>.
     * Package names are lowercase identifiers which are usable for variables. This excludes reserved words, await and yield. test and artemis_test are also disallowed.
     */
    private static final String PACKAGE_NAME_REGEX_FOR_DART = "^(?!(?:assert|await|break|case|catch|class|const|continue|default|do|else|enum|extends|false|final|finally|for|if|in|is|new|null|rethrow|return|super|switch|this|throw|true|try|var|void|while|with|yield|test|artemis_test)$)"
            + "[a-z_][a-z0-9_]*$";

    /**
     * Public so that code proposing a package name can check its proposal against the very rule that will judge it, rather than against a second copy of the regex that would
     * drift. Hyperion derives package names for generated exercises this way.
     */
    public static final Pattern PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN = Pattern.compile(PACKAGE_NAME_REGEX_FOR_JAVA_KOTLIN);

    /**
     * Kotlin additionally refuses its own hard keywords that Java allows, such as <code>when</code> or <code>fun</code>, because the package declaration of the Kotlin
     * templates would not compile with them. Has to be kept in sync with the client constant <code>PACKAGE_NAME_PATTERN_FOR_KOTLIN</code>.
     */
    private static final Pattern PACKAGE_NAME_PATTERN_FOR_KOTLIN = Pattern
            .compile("^(?!.*(?:\\.|^)(?:as|fun|in|is|object|typealias|typeof|val|var|when)(?:\\.|$))" + PACKAGE_NAME_REGEX_FOR_JAVA_KOTLIN.substring(1));

    /**
     * Packages that no Java or Kotlin exercise may use, and everything below them. Student classes in these packages would shadow the JDK, Ares 2 or one of the libraries
     * that Ares and the tests bring along, so the build guards of the test templates reject them (<code>verify-ares-reserved-packages-v2</code> in the
     * <code>pom.xml</code> files, <code>AresReservedPackages.gradle</code>). The Kotlin template additionally reserves <code>kotlin</code> and <code>org.jetbrains</code>,
     * which is applied to Java as well to keep one rule. <code>TestTemplateReservedPackagesTest</code> and the validation tests compare this list with the templates.
     * <p>
     * Has to be kept in sync with the client constant <code>PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN</code>.
     */
    private static final List<String> RESERVED_PACKAGE_SUBTREES_FOR_JAVA_KOTLIN = List.of("anonymous.toolclasses", "ch.qos.logback", "com.fasterxml", "com.github.javaparser",
            "com.google", "com.ibm.wala", "com.intellij", "com.opencsv", "com.sun", "com.tngtech.archunit", "de.tum.cit.ase.ares", "java", "javassist", "javax", "jdk", "junit",
            "kotlin", "metatest", "net.bytebuddy", "net.jqwik", "org.apache", "org.apfloat", "org.apiguardian", "org.aspectj", "org.assertj", "org.checkerframework", "org.eclipse",
            "org.gradle", "org.hamcrest", "org.jacoco", "org.jetbrains", "org.jgrapht", "org.jheaps", "org.json", "org.jspecify", "org.junit", "org.mockito", "org.objenesis",
            "org.opentest4j", "org.slf4j", "org.yaml", "sun", "worker.org.gradle");

    /**
     * Packages that contain a package Ares 2 reserves. Ares refuses to run any test when a compiled class lies in one of them, because it cannot tell the allowed code
     * from the reserved package below it
     * (<code>The package de was derived from the project and would be permitted for import, but the reserved namespace ... lies below it</code>).
     * The list is derived from <code>WalaPathClassification.RESERVED_PACKAGE_PREFIXES</code> in Ares. Has to be kept in sync with the client constant
     * <code>PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN</code>.
     */
    private static final Set<String> RESERVED_PACKAGE_ANCESTORS_FOR_JAVA_KOTLIN = Set.of("de", "de.tum", "de.tum.cit", "de.tum.cit.ase", "com", "org", "net", "com.ibm",
            "com.tngtech");

    private static final Pattern PACKAGE_NAME_PATTERN_FOR_SWIFT = Pattern.compile(PACKAGE_NAME_REGEX_FOR_SWIFT);

    private static final Pattern PACKAGE_NAME_PATTERN_FOR_GO = Pattern.compile(PACKAGE_NAME_REGEX_FOR_GO);

    private static final Pattern PACKAGE_NAME_PATTERN_FOR_DART = Pattern.compile(PACKAGE_NAME_REGEX_FOR_DART);

    private final AuxiliaryRepositoryService auxiliaryRepositoryService;

    private final ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    private final SubmissionPolicyService submissionPolicyService;

    private final Optional<ProgrammingLanguageFeatureService> programmingLanguageFeatureService;

    private final Optional<ContinuousIntegrationService> continuousIntegrationService;

    private final ProgrammingExerciseBuildConfigService programmingExerciseBuildConfigService;

    private final Optional<VersionControlService> versionControlService;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final ProgrammingExerciseTestCaseRepository programmingExerciseTestCaseRepository;

    private final ProfileService profileService;

    private final AllowedDockerRegistries allowedDockerRegistries;

    public ProgrammingExerciseValidationService(ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository,
            AuxiliaryRepositoryService auxiliaryRepositoryService, ProgrammingExerciseRepository programmingExerciseRepository, SubmissionPolicyService submissionPolicyService,
            Optional<ProgrammingLanguageFeatureService> programmingLanguageFeatureService, Optional<ContinuousIntegrationService> continuousIntegrationService,
            ProgrammingExerciseBuildConfigService programmingExerciseBuildConfigService, Optional<VersionControlService> versionControlService1,
            ProgrammingExerciseTestCaseRepository programmingExerciseTestCaseRepository, ProfileService profileService, Environment environment) {
        this.allowedDockerRegistries = AllowedDockerRegistries.from(environment);
        this.programmingExerciseBuildConfigRepository = programmingExerciseBuildConfigRepository;
        this.auxiliaryRepositoryService = auxiliaryRepositoryService;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.submissionPolicyService = submissionPolicyService;
        this.programmingLanguageFeatureService = programmingLanguageFeatureService;
        this.continuousIntegrationService = continuousIntegrationService;
        this.programmingExerciseBuildConfigService = programmingExerciseBuildConfigService;
        this.versionControlService = versionControlService1;
        this.programmingExerciseTestCaseRepository = programmingExerciseTestCaseRepository;
        this.profileService = profileService;
    }

    /**
     * validates the settings of a new programming exercise
     *
     * @param programmingExercise The programming exercise that should be validated
     * @param buildConfig         The build configuration of that exercise, which is stored separately
     * @param submissionPolicy    The submission policy of that exercise, which is stored separately, or null if it has none
     * @param course              The course the programming exercise should be created in or imported to
     */
    public void validateNewProgrammingExerciseSettings(ProgrammingExercise programmingExercise, ProgrammingExerciseBuildConfig buildConfig,
            @Nullable SubmissionPolicy submissionPolicy, Course course) {
        if (programmingExercise.getId() != null) {
            throw new BadRequestAlertException("A new programmingExercise cannot already have an ID", "Exercise", "idexists");
        }
        if (buildConfig == null) {
            throw new BadRequestAlertException("ProgrammingExercise build config must not be null", "ProgrammingExercise", "buildConfigMissing");
        }

        programmingExercise.validateGeneralSettings();
        programmingExercise.validatePointPrecision(course, null, null);
        programmingExercise.validateProgrammingSettings(buildConfig);
        validateCustomCheckoutPaths(buildConfig);
        // Check the build config field lengths before the configuration is parsed
        validateBuildConfigSize(buildConfig);
        validateDockerImageRegistry(buildConfig);
        validateBuildPhaseNames(buildConfig);
        validateDockerFlags(buildConfig);
        validateBuildTimeWindow(programmingExercise, buildConfig);
        auxiliaryRepositoryService.validateAndAddAuxiliaryRepositoriesOfProgrammingExercise(programmingExercise, programmingExercise.getAuxiliaryRepositories());
        submissionPolicyService.validateSubmissionPolicyCreation(submissionPolicy);

        ProgrammingLanguageFeature programmingLanguageFeature = programmingLanguageFeatureService.orElseThrow()
                .getProgrammingLanguageFeatures(programmingExercise.getProgrammingLanguage());

        validatePackageName(programmingExercise, programmingLanguageFeature);
        validateProjectType(programmingExercise, programmingLanguageFeature);

        // Check if checkout solution repository is enabled
        if (buildConfig.getCheckoutSolutionRepository() && !programmingLanguageFeature.checkoutSolutionRepositoryAllowed()) {
            throw new BadRequestAlertException("Checkout solution repository is not supported for this programming language", "Exercise", "checkoutSolutionRepositoryNotSupported");
        }

        programmingExerciseRepository.validateCourseSettings(programmingExercise, course);
        validateStaticCodeAnalysisSettings(programmingExercise, buildConfig);

        programmingExercise.generateAndSetProjectKey();
        checkIfProjectExists(programmingExercise);

    }

    private void validateProjectType(ProgrammingExercise programmingExercise, ProgrammingLanguageFeature programmingLanguageFeature) {
        // Check if project type is selected
        if (!programmingLanguageFeature.projectTypes().isEmpty()) {
            if (programmingExercise.getProjectType() == null) {
                throw new BadRequestAlertException("The project type is not set", "Exercise", "projectTypeNotSet");
            }
            if (!programmingLanguageFeature.projectTypes().contains(programmingExercise.getProjectType())) {
                throw new BadRequestAlertException("The project type is not supported for this programming language", "Exercise", "projectTypeNotSupported");
            }
        }
        else if (programmingExercise.getProjectType() != null) {
            throw new BadRequestAlertException("The project type is set but not supported", "Exercise", "projectTypeSet");
        }
    }

    public void validatePackageName(ProgrammingExercise programmingExercise) {
        ProgrammingLanguageFeature programmingLanguageFeature = programmingLanguageFeatureService.orElseThrow()
                .getProgrammingLanguageFeatures(programmingExercise.getProgrammingLanguage());
        validatePackageName(programmingExercise, programmingLanguageFeature);
    }

    private void validatePackageName(ProgrammingExercise programmingExercise, ProgrammingLanguageFeature programmingLanguageFeature) {
        if (!programmingLanguageFeature.packageNameRequired()) {
            return;
        }
        // Check if package name is set
        if (programmingExercise.getPackageName() == null) {
            throw new BadRequestAlertException("The package name is invalid", "Exercise", "packagenameInvalid");
        }
        if (programmingExercise.getPackageName().length() > MAX_PACKAGE_NAME_LENGTH) {
            throw new BadRequestAlertException("The package name is too long", "Exercise", "packagenameTooLong");
        }

        // Check if package name matches regex
        Matcher packageNameMatcher = switch (programmingExercise.getProgrammingLanguage()) {
            case JAVA -> PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN.matcher(programmingExercise.getPackageName());
            case KOTLIN -> PACKAGE_NAME_PATTERN_FOR_KOTLIN.matcher(programmingExercise.getPackageName());
            case SWIFT -> PACKAGE_NAME_PATTERN_FOR_SWIFT.matcher(programmingExercise.getPackageName());
            case GO -> PACKAGE_NAME_PATTERN_FOR_GO.matcher(programmingExercise.getPackageName());
            case DART -> PACKAGE_NAME_PATTERN_FOR_DART.matcher(programmingExercise.getPackageName());
            default -> throw new IllegalArgumentException("Programming language not supported");
        };
        if (!packageNameMatcher.matches() || isReservedPackageName(programmingExercise)) {
            throw new BadRequestAlertException("The package name is invalid", "Exercise", "packagenameInvalid");
        }
    }

    /**
     * Checks whether the package name of a Java or Kotlin exercise lies in, or contains, a package that the build guards and Ares 2 reserve. The black-box project type is
     * exempt, because its tests are not run with Ares.
     *
     * @param programmingExercise the exercise whose package name is checked
     * @return true if the exercise cannot be built and supervised with this package name
     */
    private static boolean isReservedPackageName(ProgrammingExercise programmingExercise) {
        ProgrammingLanguage language = programmingExercise.getProgrammingLanguage();
        if ((language != ProgrammingLanguage.JAVA && language != ProgrammingLanguage.KOTLIN) || programmingExercise.getProjectType() == ProjectType.MAVEN_BLACKBOX) {
            return false;
        }
        String packageName = programmingExercise.getPackageName();
        return RESERVED_PACKAGE_ANCESTORS_FOR_JAVA_KOTLIN.contains(packageName)
                || RESERVED_PACKAGE_SUBTREES_FOR_JAVA_KOTLIN.stream().anyMatch(reserved -> packageName.equals(reserved) || packageName.startsWith(reserved + "."));
    }

    private void validateCustomCheckoutPaths(ProgrammingExerciseBuildConfig buildConfig) {
        boolean assignmentCheckoutPathIsValid = isValidCheckoutPath(buildConfig.getAssignmentCheckoutPath());
        boolean solutionCheckoutPathIsValid = isValidCheckoutPath(buildConfig.getSolutionCheckoutPath());
        boolean testCheckoutPathIsValid = isValidCheckoutPath(buildConfig.getTestCheckoutPath());

        if (!assignmentCheckoutPathIsValid || !solutionCheckoutPathIsValid || !testCheckoutPathIsValid) {
            throw new BadRequestAlertException("The custom checkout paths are invalid", "Exercise", "checkoutDirectoriesInvalid");
        }
    }

    private boolean isValidCheckoutPath(String checkoutPath) {
        // Checkout paths are optional for the assignment, solution, and test repositories. If not set, the default path is used.
        if (checkoutPath == null) {
            return true;
        }
        Matcher matcher = ALLOWED_CHECKOUT_DIRECTORY.matcher(checkoutPath);
        return matcher.matches();
    }

    /**
     * Validates static code analysis settings
     *
     * @param programmingExercise exercise to validate
     * @param buildConfig         its build configuration, which is stored separately and read by the caller
     */
    public void validateStaticCodeAnalysisSettings(ProgrammingExercise programmingExercise, ProgrammingExerciseBuildConfig buildConfig) {
        // The features are known whenever the exercise can be built, which is the only case in which static code analysis can be configured
        programmingLanguageFeatureService.ifPresent(featureService -> {
            ProgrammingLanguageFeature programmingLanguageFeature = featureService.getProgrammingLanguageFeatures(programmingExercise.getProgrammingLanguage());
            programmingExercise.validateStaticCodeAnalysisSettings(programmingLanguageFeature, buildConfig);
        });
    }

    /**
     * Validates the settings of an updated programming exercise. Checks if the custom checkout paths have changed.
     *
     * @param originalBuildConfig The build configuration the exercise is stored with
     * @param updatedBuildConfig  The build configuration the request carries
     */
    public void validateCheckoutDirectoriesUnchanged(ProgrammingExerciseBuildConfig originalBuildConfig, ProgrammingExerciseBuildConfig updatedBuildConfig) {
        if (!Objects.equals(originalBuildConfig.getAssignmentCheckoutPath(), updatedBuildConfig.getAssignmentCheckoutPath())
                || !Objects.equals(originalBuildConfig.getSolutionCheckoutPath(), updatedBuildConfig.getSolutionCheckoutPath())
                || !Objects.equals(originalBuildConfig.getTestCheckoutPath(), updatedBuildConfig.getTestCheckoutPath())) {
            throw new BadRequestAlertException("The custom checkout paths cannot be changed!", "programmingExercise", "checkoutDirectoriesChanged");
        }
    }

    /**
     * Validates the optional build time window of a programming exercise. The window must be well-formed, must lie within the period in which students can work on the
     * exercise (from its start date or, without one, its release date until its due date, as far as these dates are set) and is not available for exam exercises.
     *
     * @param exercise    the exercise whose dates the window is checked against
     * @param buildConfig the build configuration holding the window
     * @throws BadRequestAlertException if the window is invalid
     */
    public void validateBuildTimeWindow(ProgrammingExercise exercise, ProgrammingExerciseBuildConfig buildConfig) {
        BuildTimeWindow window = buildConfig.getBuildTimeWindow();
        if (window == null) {
            return;
        }
        if (exercise.isExamExercise()) {
            throw new BadRequestAlertException("The build time window is not available for exam exercises", "Exercise", "buildTimeWindowNotSupportedForExams");
        }
        if (window.start() != null && window.end() != null && !window.start().isBefore(window.end())) {
            throw new BadRequestAlertException("The build time window must end after it starts", "Exercise", "buildTimeWindowEndBeforeStart");
        }
        ZonedDateTime earliest = exercise.getStartDate() != null ? exercise.getStartDate() : exercise.getReleaseDate();
        if (!window.isWithin(earliest, exercise.getDueDate())) {
            throw new BadRequestAlertException("The build time window must lie between the start (or release) date and the due date of the exercise", "Exercise",
                    "buildTimeWindowOutsideExerciseDates");
        }
    }

    /**
     * Validates the network access feature for the given programming language.
     * Currently, SWIFT and HASKELL do not support disabling the network access feature.
     *
     * @param buildConfig the build configuration to validate
     */
    public void validateDockerFlags(ProgrammingExerciseBuildConfig buildConfig) {
        DockerFlagsDTO dockerFlagsDTO;
        try {
            dockerFlagsDTO = programmingExerciseBuildConfigService.parseDockerFlags(buildConfig);
        }
        catch (IllegalArgumentException e) {
            throw new BadRequestAlertException("Error while parsing the docker flags", "Exercise", "dockerFlagsParsingError");
        }

        if (dockerFlagsDTO == null) {
            return;
        }
        validateDockerFlagValues(dockerFlagsDTO.env(), dockerFlagsDTO.cpuCount(), dockerFlagsDTO.memory(), dockerFlagsDTO.memorySwap());
        MemoryLimits effective = resolveMemoryLimits(dockerFlagsDTO.memory(), dockerFlagsDTO.memorySwap(), 0, 0);
        if (effective.swapBelowMemory()) {
            throw new BadRequestAlertException("The memory swap limit must not be below the memory limit", "Exercise", "memorySwapBelowMemoryLimit");
        }
    }

    /**
     * The memory and swap limits a build job runs with, in MB, with 0 for a limit no configuration sets.
     *
     * @param memory     the memory limit
     * @param memorySwap the memory swap limit, which Docker reads as the total of memory and swap
     */
    private record MemoryLimits(int memory, int memorySwap) {

        /** Whether Docker refuses to create a container with these limits: a positive total below the memory. */
        boolean swapBelowMemory() {
            return memory > 0 && memorySwap > 0 && memorySwap < memory;
        }
    }

    /**
     * Resolves the memory and swap limits a build job runs with, as {@link ProgrammingExerciseBuildConfigService#getDockerRunConfig}
     * and the build agent do: the value set at the level being validated, else the value it inherits, and a limit that
     * is 0 after that falls to the instance's default Docker flags. A container that sets 0 therefore overrides the
     * exercise's limit with the instance default instead of inheriting the exercise's.
     *
     * @param memory              the memory limit set at this level, or null if unset
     * @param memorySwap          the memory swap limit set at this level, or null if unset
     * @param inheritedMemory     the memory limit inherited from the enclosing level, or 0 if unset
     * @param inheritedMemorySwap the memory swap limit inherited from the enclosing level, or 0 if unset
     * @return the effective limits
     */
    private MemoryLimits resolveMemoryLimits(@Nullable Integer memory, @Nullable Integer memorySwap, int inheritedMemory, int inheritedMemorySwap) {
        int effectiveMemory = memory != null ? memory : inheritedMemory;
        int effectiveMemorySwap = memorySwap != null ? memorySwap : inheritedMemorySwap;
        if (effectiveMemory <= 0) {
            effectiveMemory = programmingExerciseBuildConfigService.getDefaultMemoryLimitMB();
        }
        if (effectiveMemorySwap <= 0) {
            effectiveMemorySwap = programmingExerciseBuildConfigService.getDefaultMemorySwapLimitMB();
        }
        return new MemoryLimits(effectiveMemory, effectiveMemorySwap);
    }

    /**
     * Validates the Docker flags the containers of a build plan set for their own jobs with the rules that apply to the
     * exercise's flags: a set field has to satisfy the same bounds, and a network has to be allowed on this instance. A
     * field a container leaves unset takes the exercise's value, or the instance's default where the exercise sets none,
     * so the memory and swap limits are checked as the pair the job runs with: a container that overrides only the memory
     * limit must not end up with an inherited swap limit below it, which Docker rejects when the container is created.
     *
     * @param buildPlan   the build plan whose containers are validated
     * @param buildConfig the build configuration whose Docker flags a container inherits where it sets none
     */
    public void validateContainerDockerFlags(BuildPlanPhasesDTO buildPlan, ProgrammingExerciseBuildConfig buildConfig) {
        DockerFlagsDTO exerciseFlags;
        try {
            exerciseFlags = programmingExerciseBuildConfigService.parseDockerFlags(buildConfig);
        }
        catch (IllegalArgumentException _) {
            throw new BadRequestAlertException("Error while parsing the docker flags", "Exercise", "dockerFlagsParsingError");
        }
        int exerciseMemory = exerciseFlags == null ? 0 : exerciseFlags.memory();
        int exerciseMemorySwap = exerciseFlags == null ? 0 : exerciseFlags.memorySwap();

        for (BuildContainerDTO container : buildPlan.effectiveContainers()) {
            BuildContainerDockerFlagsDTO flags = container.dockerFlags();
            if (flags == null) {
                continue;
            }
            if (!programmingExerciseBuildConfigService.isAllowedNetwork(flags.network())) {
                throw new BadRequestAlertException("The network " + flags.network() + " of the build container " + container.name() + " is not allowed", "Exercise",
                        "dockerNetworkNotAllowed");
            }
            validateDockerFlagValues(flags.env(), flags.cpuCount(), flags.memory(), flags.memorySwap());

            MemoryLimits effective = resolveMemoryLimits(flags.memory(), flags.memorySwap(), exerciseMemory, exerciseMemorySwap);
            if (effective.swapBelowMemory()) {
                throw new BadRequestAlertException(ErrorConstants.PARAMETERIZED_TYPE,
                        "The memory swap limit of the build container " + container.name() + " is below its memory limit", "buildConfig", "buildContainerMemorySwapBelowMemory",
                        Map.of("message", "error.buildContainerMemorySwapBelowMemory", "params",
                                Map.of("container", container.name(), "memory", effective.memory(), "memorySwap", effective.memorySwap())));
            }
        }
    }

    /**
     * The bounds every set Docker flag has to satisfy, whether the exercise or a container sets it.
     *
     * @param env        the environment variables, or null for none
     * @param cpuCount   the CPU count, or null if unset
     * @param memory     the memory limit in MB, or null if unset
     * @param memorySwap the memory swap limit in MB, or null if unset
     */
    private static void validateDockerFlagValues(@Nullable Map<String, String> env, @Nullable Integer cpuCount, @Nullable Integer memory, @Nullable Integer memorySwap) {
        if (env != null) {
            for (var entry : env.entrySet()) {
                if (entry.getKey().length() > MAX_ENVIRONMENT_VARIABLES_DOCKER_FLAG_LENGTH || entry.getValue().length() > MAX_ENVIRONMENT_VARIABLES_DOCKER_FLAG_LENGTH) {
                    throw new BadRequestAlertException("The environment variables are too long. Max " + MAX_ENVIRONMENT_VARIABLES_DOCKER_FLAG_LENGTH + " chars", "Exercise",
                            "envVariablesTooLong");
                }
            }
        }

        if (memory != null && memory < MIN_DOCKER_MEMORY_MB) {
            throw new BadRequestAlertException("The memory limit is invalid. The minimum memory limit is " + MIN_DOCKER_MEMORY_MB + "MB", "Exercise", "memoryLimitInvalid");
        }

        if (cpuCount != null && cpuCount <= 0) {
            throw new BadRequestAlertException("The cpu count is invalid. The minimum cpu count is 1", "Exercise", "cpuCountInvalid");
        }

        if (memorySwap != null && memorySwap < 0) {
            throw new BadRequestAlertException("The memory swap limit is invalid. The minimum memory swap limit is 0", "Exercise", "memorySwapLimitInvalid");
        }
    }

    /**
     * Validates that the build config text fields do not exceed their maximum allowed length and that the branch expression is a valid regular expression.
     * The limits are character limits (see {@link String#length()}), not byte limits.
     *
     * @param buildConfig the build configuration to validate, or {@code null} when the request carries none
     */
    public void validateBuildConfigSize(@Nullable ProgrammingExerciseBuildConfig buildConfig) {
        if (buildConfig == null) {
            return;
        }

        String buildPlanConfiguration = buildConfig.getBuildPlanConfiguration();
        if (buildPlanConfiguration != null && buildPlanConfiguration.length() > MAX_BUILD_PLAN_CONFIGURATION_LENGTH) {
            throw new BadRequestAlertException("The build plan configuration is too long. Max " + MAX_BUILD_PLAN_CONFIGURATION_LENGTH + " characters", "Exercise",
                    "buildPlanConfigurationTooLong");
        }

        String dockerFlags = buildConfig.getDockerFlags();
        if (dockerFlags != null && dockerFlags.length() > MAX_DOCKER_FLAGS_LENGTH) {
            throw new BadRequestAlertException("The docker flags are too long. Max " + MAX_DOCKER_FLAGS_LENGTH + " characters", "Exercise", "dockerFlagsTooLong");
        }

        // The length is always checked, as the value is stored. The syntax is only checked when branching is allowed, as the regex is only used, and only editable, then:
        // an exercise that was saved earlier with an unusable value stays editable
        validateBranchRegex(buildConfig.getBranchRegex(), buildConfig.isAllowBranching());
    }

    private static void validateBranchRegex(@Nullable String branchRegex, boolean checkSyntax) {
        if (branchRegex == null) {
            return;
        }
        if (branchRegex.length() > MAX_BRANCH_REGEX_LENGTH) {
            throw new BadRequestAlertException("The branch regex is too long. Max " + MAX_BRANCH_REGEX_LENGTH + " characters", "Exercise", "branchRegexTooLong");
        }
        if (!checkSyntax) {
            return;
        }
        try {
            Pattern.compile(branchRegex);
        }
        catch (PatternSyntaxException e) {
            throw new BadRequestAlertException("The branch regex is not a valid regular expression", "Exercise", "branchRegexInvalid");
        }
        if (!BranchRegexSyntax.isSupported(branchRegex)) {
            throw new BadRequestAlertException("The branch regex uses syntax that is not supported. " + BranchRegexSyntax.DESCRIPTION, "Exercise", "branchRegexNotSupported");
        }
    }

    /**
     * Checks that the Docker image of the build plan configuration comes from one of the registries in
     * {@code artemis.continuous-integration.allowed-docker-registries}. Nothing is checked while that list is empty, and a configuration without
     * an image is not checked either, because it uses the default image of Artemis.
     *
     * @param buildConfig the build configuration to validate, or {@code null} when the request carries none
     */
    public void validateDockerImageRegistry(@Nullable ProgrammingExerciseBuildConfig buildConfig) {
        if (buildConfig == null || allowedDockerRegistries.isEmpty()) {
            return;
        }
        String buildPlanConfiguration = buildConfig.getBuildPlanConfiguration();
        if (buildPlanConfiguration == null || buildPlanConfiguration.isBlank()) {
            return;
        }
        try {
            BuildPlanPhasesDTO buildPlan = BuildPlanPhasesDTO.fromBuildPlanConfiguration(buildPlanConfiguration);
            // The JSON text null has no content to check, and the validation of the build phases rejects it
            if (buildPlan != null) {
                validateDockerImageRegistries(buildPlan);
            }
        }
        catch (JacksonException e) {
            // an unreadable configuration is rejected by the validation of the build phases
            log.debug("The Docker image registry was not checked, because the build plan configuration could not be read", e);
        }
    }

    /**
     * Checks that the Docker image of the build plan and the image every build container sets for itself come from one of
     * the registries in {@code artemis.continuous-integration.allowed-docker-registries}.
     *
     * @param buildPlan the build plan whose images are checked
     */
    public void validateDockerImageRegistries(BuildPlanPhasesDTO buildPlan) {
        validateDockerImageRegistry(buildPlan.dockerImage());
        if (buildPlan.containers() == null) {
            return;
        }
        for (BuildContainerDTO container : buildPlan.containers()) {
            // a null container is rejected by the validation of the build plan
            if (container != null) {
                validateDockerImageRegistry(container.dockerImage());
            }
        }
    }

    /**
     * Checks that a Docker image comes from one of the registries in {@code artemis.continuous-integration.allowed-docker-registries}.
     * An image without a registry in its name comes from {@code docker.io}.
     *
     * @param dockerImage the Docker image, or {@code null} for the default image of Artemis
     */
    public void validateDockerImageRegistry(@Nullable String dockerImage) {
        if (dockerImage == null || allowedDockerRegistries.isEmpty()) {
            return;
        }
        if (!allowedDockerRegistries.allows(dockerImage)) {
            throw new BadRequestAlertException(
                    "The Docker image comes from the registry " + AllowedDockerRegistries.registryOf(dockerImage) + ", which is not allowed on this server", "programmingExercise",
                    "dockerImageRegistryNotAllowed");
        }
    }

    /**
     * Validates a build plan that defines containers explicitly with the existing rules of the other save paths. The
     * import of an exercise takes the plan as a string, supplied by the request or copied from the source exercise, so the
     * bean validation of the build plan endpoint never sees it.
     *
     * @param buildConfig the build configuration whose plan is about to be saved
     */
    public void validateContainerPlan(ProgrammingExerciseBuildConfig buildConfig) {
        if (!profileService.isLocalCIActive() || buildConfig.getBuildPlanConfiguration() == null) {
            return;
        }
        BuildPlanPhasesDTO buildPlan;
        try {
            buildPlan = BuildPlanPhasesDTO.fromBuildPlanConfiguration(buildConfig.getBuildPlanConfiguration());
        }
        catch (JacksonException _) {
            // a legacy configuration does not follow the strict format and defines no containers
            return;
        }
        if (buildPlan == null || buildPlan.containers() == null || buildPlan.containers().isEmpty()) {
            return;
        }
        BuildPlanConfigurationValidator.validate(buildPlan, buildConfig.getTimeoutSeconds());
        validateContainerDockerFlags(buildPlan, buildConfig);
    }

    /**
     * Refuses the build script of a request that creates an exercise, because LocalCI runs the build phases of the build plan configuration. Only the import from a file still
     * accepts a build script and converts it into phases.
     *
     * @param buildScript the build script that the request carries, or null if it carries none
     */
    public void validateNoBuildScript(@Nullable String buildScript) {
        if (buildScript != null && profileService.isLocalCIActive()) {
            throw new BadRequestAlertException("The build config is invalid", "programmingExercise", "invalidBuildConfig");
        }
    }

    /**
     * Validates custom build phase names in phases-based build plan configurations.
     * Phase names must match the configured pattern and be unique case-insensitively.
     *
     * @param buildConfig the build configuration to validate
     */
    public void validateBuildPhaseNames(ProgrammingExerciseBuildConfig buildConfig) {
        if (!profileService.isLocalCIActive()) {
            return;
        }

        BuildPlanPhasesDTO buildPlan;
        try {
            buildPlan = BuildPlanPhasesDTO.fromBuildPlanConfiguration(buildConfig.getBuildPlanConfiguration());
        }
        catch (JacksonException e) {
            throw new BadRequestAlertException("The build plan configuration is invalid", "programmingExercise", "invalidBuildPlanConfiguration");
        }
        // The JSON text null is read as no configuration at all, which is no valid one
        if (buildPlan == null) {
            throw new BadRequestAlertException("The build plan configuration is invalid", "programmingExercise", "invalidBuildPlanConfiguration");
        }
        if (buildPlan.phases() == null && buildPlan.containers() == null) {
            return; // default will be used when saving
        }

        BuildPlanConfigurationValidator.validate(buildPlan, buildConfig.getTimeoutSeconds());
        validateContainerDockerFlags(buildPlan, buildConfig);
    }

    /**
     * Checks if the project for the given programming exercise already exists in the version control system (VCS) and in the continuous integration system (CIS).
     * The check is done based on the project key (course short name + exercise short name) and the project name (course short name + exercise title).
     * This prevents errors then the actual projects will be generated later on.
     * An error response is returned in case the project does already exist. This will then e.g. stop the generation (or import) of the programming exercise.
     *
     * @param programmingExercise a typically new programming exercise for which the corresponding VCS and CIS projects should not yet exist.
     */
    public void checkIfProjectExists(ProgrammingExercise programmingExercise) {
        String projectKey = programmingExercise.getProjectKey();
        String projectName = programmingExercise.getProjectName();

        boolean projectExists = versionControlService.orElseThrow().checkIfProjectExists(projectKey, projectName);
        if (projectExists) {
            var errorMessageVcs = "Project already exists on the Version Control Server: " + projectName + ". Please choose a different title and short name!";
            throw new BadRequestAlertException(errorMessageVcs, "ProgrammingExercise", "vcsProjectExists");
        }
        String errorMessageCis = continuousIntegrationService.orElseThrow().checkIfProjectExists(projectKey, projectName);
        if (errorMessageCis != null) {
            throw new BadRequestAlertException(errorMessageCis, "ProgrammingExercise", "ciProjectExists");
        }
        // means the project does not exist in version control server and does not exist in continuous integration server
    }

    /**
     * Pre-Checks if a project with the same ProjectKey or ProjectName already exists in the version control system (VCS) and in the continuous integration system (CIS).
     * The check is done based on a generated project key (course short name + exercise short name) and the project name (course short name + exercise title).
     *
     * @param programmingExercise a typically new programming exercise for which the corresponding VCS and CIS projects should not yet exist.
     * @param courseShortName     the shortName of the course the programming exercise should be imported in
     * @return true if a project with the same ProjectKey or ProjectName already exists, otherwise false
     */
    public boolean preCheckProjectExistsOnVCSOrCI(ProgrammingExercise programmingExercise, String courseShortName) {
        String projectKey = (courseShortName + WHITESPACE_RUN.matcher(programmingExercise.getShortName()).replaceAll("")).toUpperCase(Locale.ROOT);
        String projectName = courseShortName + " " + programmingExercise.getTitle();
        log.debug("Project Key: {}", projectKey);
        log.debug("Project Name: {}", projectName);

        boolean projectExists = versionControlService.orElseThrow().checkIfProjectExists(projectKey, projectName);
        if (projectExists) {
            return true;
        }
        String errorMessageCis = continuousIntegrationService.orElseThrow().checkIfProjectExists(projectKey, projectName);
        // means the project does not exist in version control server and does not exist in continuous integration server
        return errorMessageCis != null;
    }

    /**
     * Checks that an exercise with automatic assessment has at least one active test case with a weight above zero.
     *
     * @param exercise the programming exercise to be checked
     * @throws BadRequestAlertException if no test case has a positive weight
     */
    public void validateAutomaticAssessmentTestWeights(ProgrammingExercise exercise) {
        // It has already been checked when setting the test case weights that their sum is at least >= 0.
        // Only when changing the assessment format to automatic an additional check for > 0 has to be performed.
        if (exercise.getAssessmentType() == AssessmentType.AUTOMATIC) {
            final Set<ProgrammingExerciseTestCase> testCases = programmingExerciseTestCaseRepository.findByExerciseIdAndActive(exercise.getId(), true);
            if (!ProgrammingExerciseTestCaseService.isTestCaseWeightSumValid(testCases)) {
                throw new BadRequestAlertException("For exercises with only automatic assignment at least one test case weight must be greater than zero.", "Exercise",
                        ProgrammingExerciseErrorKeys.INVALID_TEST_CASE_WEIGHTS);
            }
        }
    }

    /**
     * Checks whether the exercise to be updated has valid references to its template and solution repositories and build plans.
     *
     * @param exercise    the programming exercise to be checked
     * @param buildConfig its build configuration, which is stored separately and read by the caller
     * @throws BadRequestAlertException if one of the references is invalid
     */
    public void checkProgrammingExerciseForError(ProgrammingExercise exercise, ProgrammingExerciseBuildConfig buildConfig) {
        ContinuousIntegrationService continuousIntegration = continuousIntegrationService.orElseThrow();
        VersionControlService versionControl = versionControlService.orElseThrow();

        if (!continuousIntegration.checkIfBuildPlanExists(exercise.getProjectKey(), exercise.getTemplateBuildPlanId())) {
            throw new BadRequestAlertException("The Template Build Plan ID seems to be invalid.", "Exercise", ProgrammingExerciseErrorKeys.INVALID_TEMPLATE_BUILD_PLAN_ID);
        }
        if (exercise.getVcsTemplateRepositoryUri() == null || !versionControl.repositoryUriIsValid(exercise.getVcsTemplateRepositoryUri())) {
            throw new BadRequestAlertException("The Template Repository URI seems to be invalid.", "Exercise", ProgrammingExerciseErrorKeys.INVALID_TEMPLATE_REPOSITORY_URL);
        }
        if (exercise.getSolutionBuildPlanId() != null && !continuousIntegration.checkIfBuildPlanExists(exercise.getProjectKey(), exercise.getSolutionBuildPlanId())) {
            throw new BadRequestAlertException("The Solution Build Plan ID seems to be invalid.", "Exercise", ProgrammingExerciseErrorKeys.INVALID_SOLUTION_BUILD_PLAN_ID);
        }
        // getVcsSolutionRepositoryUri() also returns null for an address that cannot be parsed, so whether there is an address is decided on the stored text
        if (StringUtils.isNotEmpty(exercise.getSolutionRepositoryUri()) && !versionControl.repositoryUriIsValid(exercise.getVcsSolutionRepositoryUri())) {
            throw new BadRequestAlertException("The Solution Repository URI seems to be invalid.", "Exercise", ProgrammingExerciseErrorKeys.INVALID_SOLUTION_REPOSITORY_URL);
        }
    }

}
