package de.tum.cit.aet.artemis.programming.util;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;
import static de.tum.cit.aet.artemis.exercise.domain.ExerciseMode.INDIVIDUAL;
import static de.tum.cit.aet.artemis.exercise.domain.ExerciseMode.TEAM;
import static de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage.C;
import static de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage.JAVA;
import static de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage.KOTLIN;
import static de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage.SWIFT;
import static de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseExportService.BUILD_PLAN_FILE_NAME;
import static de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseExportService.EXPORTED_EXERCISE_DETAILS_FILE_PREFIX;
import static de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseExportService.EXPORTED_EXERCISE_PROBLEM_STATEMENT_FILE_PREFIX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.fail;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockStatic;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.jspecify.annotations.NonNull;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.Authority;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.admin.service.export.CourseExamExportService;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.core.config.StaticCodeAnalysisConfigurer;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.core.util.CourseUtilService;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.core.util.RequestUtilService;
import de.tum.cit.aet.artemis.core.util.TestConstants;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.ExamImportDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamImportResultDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamUserRepository;
import de.tum.cit.aet.artemis.exam.service.ExamImportService;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamFactory;
import de.tum.cit.aet.artemis.exam.util.ExamPrepareExercisesTestUtil;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exam.util.InvalidExamExerciseDatesArgumentProvider.InvalidExamExerciseDateConfiguration;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.TeamAssignmentConfig;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participant;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.exercise.test_repository.ParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.fileupload.util.ZipFileTestUtilService;
import de.tum.cit.aet.artemis.jenkins.service.build_plan.JenkinsBuildPlanUtils;
import de.tum.cit.aet.artemis.localci.service.LocalVCLocalCITestService;
import de.tum.cit.aet.artemis.localci.service.ci.ContinuousIntegrationService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.service.vcs.VersionControlService;
import de.tum.cit.aet.artemis.localvc.util.LocalVCTestRepository;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismDetectionConfig;
import de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisCategory;
import de.tum.cit.aet.artemis.programming.domain.build.BuildPhaseCondition;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.LockRepositoryPolicy;
import de.tum.cit.aet.artemis.programming.dto.BuildPlanPhasesDTO;
import de.tum.cit.aet.artemis.programming.dto.CreateProgrammingExerciseDTO;
import de.tum.cit.aet.artemis.programming.dto.ImportProgrammingExerciseRequestDTO;
import de.tum.cit.aet.artemis.programming.exception.VersionControlException;
import de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository;
import de.tum.cit.aet.artemis.programming.repository.BuildPlanRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.repository.StaticCodeAnalysisCategoryRepository;
import de.tum.cit.aet.artemis.programming.repository.SubmissionPolicyRepository;
import de.tum.cit.aet.artemis.programming.service.AutomaticProgrammingExerciseCleanupService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingLanguageFeature;
import de.tum.cit.aet.artemis.programming.service.UriService;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseStudentParticipationTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTaskTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestCaseTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingSubmissionTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.TemplateProgrammingExerciseParticipationTestRepository;

/**
 * Note: this class should be independent of the actual VCS and CIS and contains common test logic for scenarios:
 * 1) Jenkins + LocalVC
 * The local CI + local VC systems require a different setup as there are no requests to external systems and only minimal mocking is necessary.
 */
@Lazy
@Service
@Profile(SPRING_PROFILE_TEST)
public class ProgrammingExerciseTestService {

    private static final Logger log = LoggerFactory.getLogger(ProgrammingExerciseTestService.class);

    @Value("${artemis.version-control.local-vcs-repo-path}")
    private Path localVCBasePath;

    @Value("${artemis.course-archives-path}")
    private Path courseArchivesDirPath;

    @Autowired
    private RequestUtilService request;

    @Autowired
    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private UserTestRepository userRepo;

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleTestRepository;

    @Autowired
    private CourseTestRepository courseRepository;

    @Autowired
    private ExamTestRepository examTestRepository;

    @Autowired
    private StaticCodeAnalysisCategoryRepository staticCodeAnalysisCategoryRepository;

    @Autowired
    private ParticipationService participationService;

    @Autowired
    private ParticipationTestRepository participationRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private ProgrammingSubmissionTestRepository programmingSubmissionRepository;

    @Autowired
    private ZipFileTestUtilService zipFileTestUtilService;

    @Autowired(required = false)
    private AutomaticProgrammingExerciseCleanupService automaticProgrammingExerciseCleanupService;

    @Autowired
    private CourseExamExportService courseExamExportService;

    @Autowired
    private AuxiliaryRepositoryRepository auxiliaryRepositoryRepository;

    @Autowired
    private SubmissionPolicyRepository submissionPolicyRepository;

    @Autowired
    private ProgrammingExerciseTaskTestRepository programmingExerciseTaskRepository;

    @Autowired
    private ProgrammingExerciseTestCaseTestRepository programmingExerciseTestCaseRepository;

    @Autowired
    private UriService uriService;

    @Autowired
    private ProgrammingExerciseStudentParticipationTestRepository programmingExerciseParticipationTestRepository;

    @Autowired
    private ProgrammingExerciseStudentParticipationTestRepository programmingExerciseStudentParticipationRepository;

    @Autowired
    private StudentExamTestRepository studentExamRepository;

    @Autowired
    private ExamUserRepository examUserRepository;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private CourseUtilService courseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private ExerciseUtilService exerciseUtilService;

    @Autowired
    private ProgrammingExerciseParticipationUtilService programmingExerciseParticipationUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private BuildPlanRepository buildPlanRepository;

    @Autowired
    private JsonMapper objectMapper;

    @Autowired
    private ProgrammingExerciseTestRepository programmingExerciseTestRepository;

    @Autowired
    private ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    @Autowired(required = false)
    private ContinuousIntegrationService continuousIntegrationService;

    @Autowired
    private LocalVCLocalCITestService localVCLocalCITestService;

    @Autowired
    private TemplateProgrammingExerciseParticipationTestRepository templateProgrammingExerciseParticipationRepository;

    @Autowired
    private SolutionProgrammingExerciseParticipationRepository solutionProgrammingExerciseParticipationRepository;

    public Course course;

    public ProgrammingExercise exercise;

    /**
     * The build configuration {@link #exercise} is created with. The exercise does not carry it: the configuration is
     * a row of its own that names the exercise, so requests carry both.
     */
    public ProgrammingExerciseBuildConfig buildConfig;

    public ProgrammingExercise examExercise;

    /** The build configuration {@link #examExercise} is created with. */
    public ProgrammingExerciseBuildConfig examBuildConfig;

    public static final int NUMBER_OF_STUDENTS = 5;

    public static final String STUDENT_LOGIN = "student1";

    public static final String TEAM_SHORT_NAME = "team1";

    public LocalVCTestRepository exerciseRepo;

    public LocalVCTestRepository testRepo;

    public LocalVCTestRepository solutionRepo;

    public LocalVCTestRepository auxRepo;

    public LocalVCTestRepository sourceExerciseRepo;

    public LocalVCTestRepository sourceTestRepo;

    public LocalVCTestRepository sourceSolutionRepo;

    public LocalVCTestRepository sourceAuxRepo;

    public LocalVCTestRepository studentRepo;

    public LocalVCTestRepository studentTeamRepo;

    // Injected in the constructor
    private VersionControlService versionControlService;

    // Injected in the constructor
    private MockDelegate mockDelegate;

    private String userPrefix;

    public void setupTestUsers(String userPrefix, int additionalStudents, int additionalTutors, int additionalEditors, int additionalInstructors) {
        this.userPrefix = userPrefix;
        userUtilService.addUsers(userPrefix, NUMBER_OF_STUDENTS + additionalStudents, additionalTutors + 1, additionalEditors + 1, additionalInstructors + 1);
    }

    /**
     * Connects this service to the mocks of the calling test without creating anything. This is enough for tests that only call its helpers with exercises of their own.
     *
     * @param mockDelegate          the calling test, which mocks the continuous integration system
     * @param versionControlService the version control service of the calling test
     */
    public void connect(MockDelegate mockDelegate, VersionControlService versionControlService) throws Exception {
        mockDelegate.resetMockProvider();
        this.mockDelegate = mockDelegate;
        this.versionControlService = versionControlService;
    }

    /**
     * Connects this service to the mocks of the calling test and creates the course, the exam and the repositories that the test methods of this service work on.
     * It is expensive, so call it only for tests that delegate to those methods.
     *
     * @param mockDelegate          the calling test, which mocks the continuous integration system
     * @param versionControlService the version control service of the calling test
     */
    public void setup(MockDelegate mockDelegate, VersionControlService versionControlService) throws Exception {
        connect(mockDelegate, versionControlService);

        course = courseUtilService.addEnrolledEmptyCourse(userPrefix);
        ExerciseGroup exerciseGroup = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, userPrefix);
        examExercise = ProgrammingExerciseFactory.generateProgrammingExerciseForExam(exerciseGroup);
        examBuildConfig = ProgrammingExerciseFactory.generateGradleBuildConfig();
        exercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(7), course);
        buildConfig = ProgrammingExerciseFactory.generateGradleBuildConfig();

        setupRepositories(exercise);
        studentRepo = setupParticipantRepository(exercise, userPrefix + STUDENT_LOGIN, false);
        studentTeamRepo = setupParticipantRepository(exercise, userPrefix + TEAM_SHORT_NAME, false);
    }

    public void tearDown() {
        // Every repository handed out by setupRepositories, setupSourceRepositories and setupParticipantRepository is tracked, so this covers all of them.
        RepositoryExportTestUtil.cleanupTrackedRepositories();
    }

    /**
     * Creates the template, solution, tests and auxiliary repositories of the exercise in LocalVC and stores working copies of them in the main repository fields.
     *
     * @param exercise the exercise whose repositories should be created
     */
    public void setupRepositories(ProgrammingExercise exercise) throws Exception {
        // The base repositories are kept as they are created, rather than deleted and created a second time: they are wired to the exercise under the same slugs, so
        // recreating them only repeated the work.
        var baseRepositories = RepositoryExportTestUtil.createAndWireBaseRepositoriesWithHandles(localVCLocalCITestService, exercise);
        exerciseRepo = baseRepositories.templateRepository();
        testRepo = baseRepositories.testsRepository();
        solutionRepo = baseRepositories.solutionRepository();
        auxRepo = configureRepositoryForSlug(exercise.getProjectKey(), exercise.generateRepositoryName("auxrepo"));
    }

    /**
     * Same as {@link #setupRepositories}, but for the exercise an import test copies from, stored in the source repository fields.
     *
     * @param exercise the source exercise whose repositories should be created
     */
    public void setupSourceRepositories(ProgrammingExercise exercise) throws Exception {
        var baseRepositories = RepositoryExportTestUtil.createAndWireBaseRepositoriesWithHandles(localVCLocalCITestService, exercise);
        sourceExerciseRepo = baseRepositories.templateRepository();
        sourceTestRepo = baseRepositories.testsRepository();
        sourceSolutionRepo = baseRepositories.solutionRepository();
        sourceAuxRepo = configureRepositoryForSlug(exercise.getProjectKey(), exercise.generateRepositoryName("auxrepo"));
    }

    /**
     * Creates the source repositories under explicitly given slugs, for import tests that have to match the slugs of an already created exercise.
     *
     * @param projectKey       the project key of the source exercise
     * @param exerciseRepoName the slug of the template repository
     * @param solutionRepoName the slug of the solution repository
     * @param testRepoName     the slug of the tests repository
     * @param auxRepoName      the slug of the auxiliary repository
     */
    public void setupSourceRepositories(String projectKey, String exerciseRepoName, String solutionRepoName, String testRepoName, String auxRepoName) throws Exception {
        sourceExerciseRepo = configureRepositoryForSlug(projectKey, exerciseRepoName);
        sourceTestRepo = configureRepositoryForSlug(projectKey, testRepoName);
        sourceSolutionRepo = configureRepositoryForSlug(projectKey, solutionRepoName);
        sourceAuxRepo = configureRepositoryForSlug(projectKey, auxRepoName);
    }

    private String repositoryUriOf(LocalVCTestRepository repository) {
        return localVCLocalCITestService.buildLocalVCUri(null, null, repository.projectKey(), repository.repositorySlug());
    }

    /**
     * Creates the repository for the given slug from scratch and returns a working copy of it. An existing repository is removed first, so that a test that re-creates an
     * exercise under the same project key starts from a clean repository.
     */
    private LocalVCTestRepository configureRepositoryForSlug(String projectKey, String repositorySlug) throws Exception {
        var normalizedProjectKey = projectKey.toUpperCase(Locale.ROOT);
        Path projectFolder = localVCBasePath.resolve(normalizedProjectKey);
        Files.createDirectories(projectFolder);
        RepositoryExportTestUtil.safeDeleteDirectory(projectFolder.resolve(repositorySlug + ".git"));
        return RepositoryExportTestUtil.trackRepository(localVCLocalCITestService.createRepositoryWithWorkingCopy(normalizedProjectKey, repositorySlug));
    }

    private void deleteLocalVcProjectIfPresent(ProgrammingExercise programmingExercise) {
        if (programmingExercise == null || localVCBasePath == null) {
            return;
        }
        var projectKey = programmingExercise.getProjectKey();
        if (projectKey == null) {
            return;
        }
        try {
            RepositoryExportTestUtil.deleteLocalVcProjectIfPresent(localVCBasePath, projectKey);
        }
        catch (Exception ex) {
            log.warn("Failed to delete LocalVC project {} before test execution", projectKey, ex);
        }
    }

    /**
     * Creates the repository of a participant (a student or a team) and returns a working copy of it.
     *
     * @param exercise        the exercise the participant works on
     * @param participantName the login of the student or the short name of the team
     * @param practiceMode    whether the practice repository should be created instead of the graded one
     * @return a working copy of the participant's repository
     */
    public LocalVCTestRepository setupParticipantRepository(ProgrammingExercise exercise, String participantName, boolean practiceMode) throws Exception {
        final var projectKey = exercise.getProjectKey();
        String participantRepoName = projectKey.toLowerCase(Locale.ROOT) + "-" + (practiceMode ? "practice-" : "") + participantName;
        return configureRepositoryForSlug(projectKey, participantRepoName);
    }

    public String getDefaultStudentRepositoryUri() {
        return repositoryUriOf(studentRepo);
    }

    // TEST
    public void createProgrammingExercise_sequential_validExercise_created(ProgrammingLanguage programmingLanguage) throws Exception {
        exercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(7), course, programmingLanguage);
        buildConfig = ProgrammingExerciseFactory.generateGradleBuildConfig();
        buildConfig.setSequentialTestRuns(true);
        exercise.setChannelName("testchannel-pe");
        setupRepositories(exercise);
        mockDelegate.mockConnectorRequestsForSetup(exercise, false, false, false);
        validateProgrammingExercise(request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig),
                ProgrammingExercise.class, HttpStatus.CREATED));
    }

    // TEST
    public void createProgrammingExercise_mode_validExercise_created(ExerciseMode mode) throws Exception {
        exercise.setMode(mode);
        exercise.setChannelName("testchannel-pe");
        mockDelegate.mockConnectorRequestsForSetup(exercise, false, false, false);
        validateProgrammingExercise(request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig),
                ProgrammingExercise.class, HttpStatus.CREATED));
    }

    // TEST
    public void createProgrammingExercise_programmingLanguage_validExercise_created(ProgrammingLanguage language, ProgrammingLanguageFeature programmingLanguageFeature)
            throws Exception {
        exercise.setProgrammingLanguage(language);
        exercise.setPackageName(ProgrammingExerciseFactory.generatePackageName(language));
        exercise.setProjectType(programmingLanguageFeature.projectTypes().isEmpty() ? null : programmingLanguageFeature.projectTypes().getFirst());
        mockDelegate.mockConnectorRequestsForSetup(exercise, false, false, false);
        exercise.setChannelName("testchannel-pe");
        assertThat(programmingLanguageFeature.packageNameRequired()).isEqualTo(exercise.getPackageName() != null);
        validateProgrammingExercise(request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig),
                ProgrammingExercise.class, HttpStatus.CREATED));
    }

    /**
     * Centralized setup for preparing a programming exercise for repository export tests.
     * Ensures template/solution/test repositories exist in LocalVC and the exercise contains correct repository URIs.
     *
     * @param programmingExercise the exercise to prepare
     * @return the updated exercise with participations and repository URIs
     */
    public ProgrammingExercise setupExerciseForExport(ProgrammingExercise programmingExercise) throws Exception {
        // Minimal problem statement content with embedded resources like in export tests
        String problemStatement = """
                Problem statement
                ![mountain.jpg](/api/core/files/markdown/test-image.jpg)
                <img src="/api/core/files/markdown/test-image2.jpg" width=\"400\">
                """;
        programmingExercise.setProblemStatement(problemStatement);

        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(programmingExercise);

        if (programmingExercise.getTemplateParticipation() == null) {
            programmingExercise = programmingExerciseParticipationUtilService.addTemplateParticipationForProgrammingExercise(programmingExercise);
        }
        if (programmingExercise.getSolutionParticipation() == null) {
            programmingExercise = programmingExerciseParticipationUtilService.addSolutionParticipationForProgrammingExercise(programmingExercise);
        }

        programmingExercise = programmingExerciseRepository.findWithTemplateAndSolutionParticipationById(programmingExercise.getId()).orElseThrow();

        String projectKey = programmingExercise.getProjectKey();
        String templateRepositorySlug = projectKey.toLowerCase(Locale.ROOT) + "-exercise";
        String solutionRepositorySlug = projectKey.toLowerCase(Locale.ROOT) + "-solution";
        String testsRepositorySlug = projectKey.toLowerCase(Locale.ROOT) + "-tests";

        var templateParticipation = programmingExercise.getTemplateParticipation();
        templateParticipation.setRepositoryUri(localVCLocalCITestService.buildLocalVCUri(null, null, projectKey, templateRepositorySlug));
        templateProgrammingExerciseParticipationRepository.save(templateParticipation);

        var solutionParticipation = programmingExercise.getSolutionParticipation();
        solutionParticipation.setRepositoryUri(localVCLocalCITestService.buildLocalVCUri(null, null, projectKey, solutionRepositorySlug));
        solutionProgrammingExerciseParticipationRepository.save(solutionParticipation);

        programmingExercise.setTestRepositoryUri(localVCLocalCITestService.buildLocalVCUri(null, null, projectKey, testsRepositorySlug));

        // Seed each repository with a file: an export test needs something to export, and a repository only holds what someone pushed to it.
        RepositoryExportTestUtil.writeFilesAndPush(localVCLocalCITestService.createRepositoryWithWorkingCopy(projectKey, templateRepositorySlug),
                Map.of("Template.java", "public class Template {}"), "Add template content");
        RepositoryExportTestUtil.writeFilesAndPush(localVCLocalCITestService.createRepositoryWithWorkingCopy(projectKey, solutionRepositorySlug),
                Map.of("Solution.java", "public class Solution {}"), "Add solution content");
        RepositoryExportTestUtil.writeFilesAndPush(localVCLocalCITestService.createRepositoryWithWorkingCopy(projectKey, testsRepositorySlug),
                Map.of("Tests.java", "public class Tests {}"), "Add tests content");

        return programmingExerciseRepository.save(programmingExercise);
    }

    // TEST
    public void createProgrammingExercise_validExercise_bonusPointsIsNull() throws Exception {
        exercise.setBonusPoints(null);
        mockDelegate.mockConnectorRequestsForSetup(exercise, false, false, false);
        exercise.setChannelName("testchannel-pe");
        var generatedExercise = request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig),
                ProgrammingExercise.class);
        var savedExercise = programmingExerciseRepository.findById(generatedExercise.getId()).orElseThrow();
        assertThat(generatedExercise.getBonusPoints()).isZero();
        assertThat(savedExercise.getBonusPoints()).isZero();
    }

    public void importFromFile_validJavaExercise_isSuccessfullyImported(boolean scaEnabled) throws Exception {
        var course = courseUtilService.addEnrolledEmptyCourse(userPrefix);
        // The client clears the project key before importing from a file, so the server derives it from the target
        // course. Mirror that here, otherwise the connector mocks are primed with the source course's project key.
        exercise.setCourse(course);
        exercise.forceNewProjectKey();
        deleteLocalVcProjectIfPresent(exercise);
        mockDelegate.mockConnectorRequestForImportFromFile(exercise);
        Resource resource = new ClassPathResource("test-data/import-from-file/valid-import.zip");
        if (scaEnabled) {
            exercise.setStaticCodeAnalysisEnabled(true);
        }

        var file = new MockMultipartFile("file", "test.zip", "application/zip", resource.getInputStream());
        exercise.setChannelName("testchannel-pe");
        var importedExercise = request.postWithMultipartFile("/api/programming/courses/" + course.getId() + "/programming-exercises/import-from-file",
                ImportProgrammingExerciseRequestDTO.of(exercise, buildConfig), "programmingExercise", file, ProgrammingExercise.class, HttpStatus.OK);
        assertThat(importedExercise).isNotNull();
        exerciseUtilService.assertHasPermanentConfigurations(importedExercise.getId());
        assertThat(importedExercise.getProgrammingLanguage()).isEqualTo(JAVA);
        assertThat(importedExercise.getMode()).isEqualTo(ExerciseMode.INDIVIDUAL);
        assertThat(importedExercise.getProjectType()).isEqualTo(ProjectType.PLAIN_MAVEN);
        if (scaEnabled) {
            assertThat(importedExercise.isStaticCodeAnalysisEnabled()).isTrue();
        }
        else {
            assertThat(importedExercise.isStaticCodeAnalysisEnabled()).isFalse();
        }
        var savedExercise = programmingExerciseRepository.findById(importedExercise.getId()).orElseThrow();
        assertThat(savedExercise).isNotNull();
        assertThat(savedExercise.getProgrammingLanguage()).isEqualTo(JAVA);
        assertThat(savedExercise.getMode()).isEqualTo(ExerciseMode.INDIVIDUAL);
        assertThat(savedExercise.getProjectType()).isEqualTo(ProjectType.PLAIN_MAVEN);
        if (scaEnabled) {
            assertThat(savedExercise.isStaticCodeAnalysisEnabled()).isTrue();
        }
        else {
            assertThat(savedExercise.isStaticCodeAnalysisEnabled()).isFalse();
        }
        assertThat(importedExercise.getCourseViaExerciseGroupOrCourseMember()).isEqualTo(course);
    }

    public void importFromFile_validExercise_isSuccessfullyImported(ProgrammingLanguage language) throws Exception {
        deleteLocalVcProjectIfPresent(exercise);
        mockDelegate.mockConnectorRequestForImportFromFile(exercise);
        exercise.programmingLanguage(language);
        exercise.setProjectType(null);
        Resource resource = switch (language) {
            case PYTHON -> new ClassPathResource("test-data/import-from-file/valid-import-python.zip");
            case C -> {
                exercise.setProjectType(ProjectType.FACT);
                yield new ClassPathResource("test-data/import-from-file/valid-import-c.zip");
            }
            case HASKELL -> new ClassPathResource("test-data/import-from-file/valid-import-haskell.zip");
            case OCAML -> new ClassPathResource("test-data/import-from-file/valid-import-ocaml.zip");
            case ASSEMBLER -> new ClassPathResource("test-data/import-from-file/valid-import-assembler.zip");
            default -> new ClassPathResource("test-data/import-from-file/valid-import.zip");
        };

        var file = new MockMultipartFile("file", "test.zip", "application/zip", resource.getInputStream());
        exercise.setChannelName("testchannel-pe");
        request.postWithMultipartFile("/api/programming/courses/" + course.getId() + "/programming-exercises/import-from-file",
                ImportProgrammingExerciseRequestDTO.of(exercise, buildConfig), "programmingExercise", file, ProgrammingExercise.class, HttpStatus.OK);
    }

    public void importFromFile_embeddedFiles_embeddedFilesCopied() throws Exception {
        deleteLocalVcProjectIfPresent(exercise);
        String embeddedFileName1 = "Markdown_2023-05-06T16-17-46-410_ad323711.jpg";
        String embeddedFileName2 = "Markdown_2023-05-06T16-17-46-822_b921f475.jpg";
        Path fileSystemPathEmbeddedFile1 = FilePathConverter.getMarkdownFilePath().resolve(embeddedFileName1);
        Path fileSystemPathEmbeddedFile2 = FilePathConverter.getMarkdownFilePath().resolve(embeddedFileName2);
        // clean up to make sure the test doesn't pass because it has passed previously
        if (Files.exists(fileSystemPathEmbeddedFile1)) {
            Files.delete(fileSystemPathEmbeddedFile1);
        }
        if (Files.exists(fileSystemPathEmbeddedFile2)) {
            Files.delete(fileSystemPathEmbeddedFile2);
        }
        mockDelegate.mockConnectorRequestForImportFromFile(exercise);

        Resource resource = new ClassPathResource("test-data/import-from-file/valid-import-embedded-files.zip");
        var file = new MockMultipartFile("file", "test.zip", "application/zip", resource.getInputStream());
        exercise.setChannelName("testchannel-pe");

        request.postWithMultipartFile("/api/programming/courses/" + course.getId() + "/programming-exercises/import-from-file",
                ImportProgrammingExerciseRequestDTO.of(exercise, buildConfig), "programmingExercise", file, ProgrammingExercise.class, HttpStatus.OK);
        assertThat(FilePathConverter.getMarkdownFilePath()).isDirectoryContaining(path -> embeddedFileName1.equals(path.getFileName().toString()))
                .isDirectoryContaining(path -> embeddedFileName2.equals(path.getFileName().toString()));

    }

    public void importFromFile_buildPlanPresent_buildPlanUsed() throws Exception {
        deleteLocalVcProjectIfPresent(exercise);
        mockDelegate.mockConnectorRequestForImportFromFile(exercise);
        var resource = new ClassPathResource("test-data/import-from-file/import-with-build-plan.zip");
        var file = new MockMultipartFile("file", "test.zip", "application/zip", resource.getInputStream());
        exercise.setChannelName("testchannel-pe");
        var importedExercise = request.postWithMultipartFile("/api/programming/courses/" + course.getId() + "/programming-exercises/import-from-file",
                ImportProgrammingExerciseRequestDTO.of(exercise, buildConfig), "programmingExercise", file, ProgrammingExercise.class, HttpStatus.OK);
        var buildPlan = buildPlanRepository.findByProgrammingExercises_Id(importedExercise.getId());
        assertThat(buildPlan).isPresent();
        assertThat(buildPlan.orElseThrow().getBuildPlan()).isEqualTo("my super cool build plan");

    }

    public void importFromFile_missingExerciseDetailsJson_badRequest() throws Exception {
        deleteLocalVcProjectIfPresent(exercise);
        Resource resource = new ClassPathResource("test-data/import-from-file/missing-json.zip");
        var file = new MockMultipartFile("file", "test.zip", "application/zip", resource.getInputStream());
        request.postWithMultipartFile("/api/programming/courses/" + course.getId() + "/programming-exercises/import-from-file",
                ImportProgrammingExerciseRequestDTO.of(exercise, buildConfig), "programmingExercise", file, ProgrammingExercise.class, HttpStatus.BAD_REQUEST);
    }

    public void importFromFile_fileNoZip_badRequest() throws Exception {
        deleteLocalVcProjectIfPresent(exercise);
        Resource resource = new ClassPathResource("test-data/import-from-file/valid-import.zip");
        var file = new MockMultipartFile("file", "test.txt", "application/zip", resource.getInputStream());
        request.postWithMultipartFile("/api/programming/courses/" + course.getId() + "/programming-exercises/import-from-file",
                ImportProgrammingExerciseRequestDTO.of(exercise, buildConfig), "programmingExercise", file, ProgrammingExercise.class, HttpStatus.BAD_REQUEST);
    }

    public void importFromFile_tutor_forbidden() throws Exception {
        deleteLocalVcProjectIfPresent(exercise);
        var file = new MockMultipartFile("file", "test.zip", "application/zip", new byte[0]);
        request.postWithMultipartFile("/api/programming/courses/" + course.getId() + "/programming-exercises/import-from-file",
                ImportProgrammingExerciseRequestDTO.of(exercise, buildConfig), "programmingExercise", file, ProgrammingExercise.class, HttpStatus.FORBIDDEN);
    }

    public void importFromFile_missingRepository_BadRequest() throws Exception {
        deleteLocalVcProjectIfPresent(exercise);
        Resource resource = new ClassPathResource("test-data/import-from-file/missing-repository.zip");
        var file = new MockMultipartFile("file", "test.zip", "application/zip", resource.getInputStream());
        request.postWithMultipartFile("/api/programming/courses/" + course.getId() + "/programming-exercises/import-from-file",
                ImportProgrammingExerciseRequestDTO.of(exercise, buildConfig), "programmingExercise", file, ProgrammingExercise.class, HttpStatus.BAD_REQUEST);
    }

    public void importFromFile_exception_DirectoryDeleted() throws Exception {
        var course = courseUtilService.addEnrolledEmptyCourse(userPrefix);
        // The client clears the project key before importing from a file, so the server derives it from the target course.
        exercise.setCourse(course);
        exercise.forceNewProjectKey();
        deleteLocalVcProjectIfPresent(exercise);
        mockDelegate.mockConnectorRequestForImportFromFile(exercise);
        Resource resource = new ClassPathResource("test-data/import-from-file/valid-import.zip");

        var file = new MockMultipartFile("file", "test.zip", "application/zip", resource.getInputStream());
        exercise.setChannelName("testchannel-pe");
        request.postWithMultipartFile("/api/programming/courses/" + course.getId() + "/programming-exercises/import-from-file",
                ImportProgrammingExerciseRequestDTO.of(exercise, buildConfig), "programmingExercise", file, ProgrammingExercise.class, HttpStatus.OK);
    }

    /**
     * Test that verifies directory cleanup happens even when an exception is thrown during import.
     * This method expects the request to fail with INTERNAL_SERVER_ERROR due to mocked exceptions.
     */
    public void importFromFile_exception_DirectoryDeleted_WithCleanup() throws Exception {
        var course = courseUtilService.addEnrolledEmptyCourse(userPrefix);
        // The client clears the project key before importing from a file, so the server derives it from the target course.
        exercise.setCourse(course);
        exercise.forceNewProjectKey();
        deleteLocalVcProjectIfPresent(exercise);
        mockDelegate.mockConnectorRequestForImportFromFile(exercise);
        Resource resource = new ClassPathResource("test-data/import-from-file/valid-import.zip");

        var file = new MockMultipartFile("file", "test.zip", "application/zip", resource.getInputStream());
        exercise.setChannelName("testchannel-pe");
        request.postWithMultipartFile("/api/programming/courses/" + course.getId() + "/programming-exercises/import-from-file",
                ImportProgrammingExerciseRequestDTO.of(exercise, buildConfig), "programmingExercise", file, ProgrammingExercise.class, HttpStatus.INTERNAL_SERVER_ERROR);
    }

    // TEST
    public void createProgrammingExercise_validExercise_withStaticCodeAnalysis(ProgrammingLanguage language, ProgrammingLanguageFeature programmingLanguageFeature)
            throws Exception {
        exercise.setStaticCodeAnalysisEnabled(true);
        exercise.setProgrammingLanguage(language);
        if (programmingLanguageFeature.packageNameRequired() && language != JAVA && language != KOTLIN) {
            exercise.setPackageName("testPackage");
        }
        // Exclude ProjectType FACT as SCA is not supported
        if (language == C) {
            exercise.setProjectType(ProjectType.GCC);
        }
        else {
            exercise.setProjectType(programmingLanguageFeature.projectTypes().isEmpty() ? null : programmingLanguageFeature.projectTypes().getFirst());
        }
        mockDelegate.mockConnectorRequestsForSetup(exercise, false, false, false);
        exercise.setChannelName("testchannel-pe");
        var generatedExercise = request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig),
                ProgrammingExercise.class, HttpStatus.CREATED);

        exercise.setId(generatedExercise.getId());
        assertThat(exercise).isEqualTo(generatedExercise);
        var staticCodeAnalysisCategories = staticCodeAnalysisCategoryRepository.findByExerciseId(generatedExercise.getId());
        var defaultCategories = StaticCodeAnalysisConfigurer.staticCodeAnalysisConfiguration().get(exercise.getProgrammingLanguage()).stream()
                .map(s -> s.toStaticCodeAnalysisCategory(exercise)).collect(Collectors.toSet());
        assertThat(staticCodeAnalysisCategories).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id", "exercise").containsExactlyInAnyOrderElementsOf(defaultCategories);
        StaticCodeAnalysisConfigurer.staticCodeAnalysisConfiguration().get(exercise.getProgrammingLanguage()).forEach(config -> config.categoryMappings().forEach(mapping -> {
            assertThat(mapping.tool()).isNotNull();
            assertThat(mapping.category()).isNotNull();
        }));
    }

    // TEST
    public void createProgrammingExercise_failToCreateProjectInCi() throws Exception {
        deleteLocalVcProjectIfPresent(exercise);
        exercise.setMode(ExerciseMode.INDIVIDUAL);
        exercise.setChannelName("testchannel-pe");
        mockDelegate.mockConnectorRequestsForSetup(exercise, true, false, false);
        doThrow(new InternalServerErrorException("error")).when(continuousIntegrationService).createBuildPlanForExercise(any(), anyString(), any(), any(), any());
        var programmingExercise = request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig),
                ProgrammingExercise.class, HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(programmingExercise).isNull();
    }

    // TEST
    public void createProgrammingExerciseForExam_validExercise_created() throws Exception {
        setupRepositories(examExercise);

        mockDelegate.mockConnectorRequestsForSetup(examExercise, false, false, false);
        final var generatedExercise = request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(examExercise, examBuildConfig),
                ProgrammingExercise.class, HttpStatus.CREATED);

        examExercise.setId(generatedExercise.getId());
        assertThat(examExercise).isEqualTo(generatedExercise);
        final Exam loadedExam = examTestRepository.findWithExerciseGroupsAndExercisesById(examExercise.getExam().getId()).orElseThrow();
        assertThat(loadedExam.getNumberOfExercisesInExam()).isEqualTo(1);
    }

    // TEST
    public void createProgrammingExerciseForExam_withoutBuildPlanConfiguration_setsAfterDueDateForResultPhases() throws Exception {
        String uniqueSuffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT);
        examExercise.setShortName("SHORT" + uniqueSuffix);
        examExercise.setTitle("Title " + uniqueSuffix);
        examBuildConfig.setBuildPlanConfiguration(null);
        mockDelegate.mockConnectorRequestsForSetup(examExercise, false, false, false);

        final var generatedExercise = request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(examExercise, examBuildConfig),
                ProgrammingExercise.class, HttpStatus.CREATED);
        var generatedBuildConfig = programmingExerciseUtilService.buildConfigOf(generatedExercise);
        assertThat(generatedBuildConfig.getBuildPlanConfiguration()).isNotBlank();

        final var phasesDto = BuildPlanPhasesDTO.fromBuildPlanConfiguration(generatedBuildConfig.getBuildPlanConfiguration());
        final var resultPhases = phasesDto.phases().stream().filter(phase -> phase.resultPaths() != null && !phase.resultPaths().isEmpty()).toList();
        assertThat(resultPhases).isNotEmpty();
        assertThat(resultPhases).allMatch(phase -> phase.condition() == BuildPhaseCondition.AFTER_DUE_DATE);
    }

    // TEST
    public void createProgrammingExerciseForExam_invalidExercise_dates(InvalidExamExerciseDateConfiguration dates) throws Exception {
        setupRepositories(examExercise);
        mockDelegate.mockConnectorRequestsForSetup(examExercise, false, false, false);

        request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(dates.applyTo(examExercise), examBuildConfig),
                ProgrammingExercise.class, HttpStatus.BAD_REQUEST);
    }

    // TEST
    public void createProgrammingExerciseForExam_DatesSet() throws Exception {
        setupRepositories(examExercise);
        mockDelegate.mockConnectorRequestsForSetup(examExercise, false, false, false);
        ZonedDateTime someMoment = ZonedDateTime.of(2000, 6, 15, 0, 0, 0, 0, ZoneId.of("Z"));
        examExercise.setDueDate(someMoment);

        request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(examExercise, examBuildConfig), ProgrammingExercise.class,
                HttpStatus.BAD_REQUEST);
    }

    private AuxiliaryRepository addAuxiliaryRepositoryToProgrammingExercise(ProgrammingExercise sourceExercise) {
        AuxiliaryRepository repository = programmingExerciseUtilService.addAuxiliaryRepositoryToExercise(sourceExercise);
        String auxRepoName = sourceExercise.generateRepositoryName("auxrepo");
        try {
            sourceAuxRepo = configureRepositoryForSlug(sourceExercise.getProjectKey(), auxRepoName);
        }
        catch (Exception e) {
            throw new IllegalStateException("Failed to configure auxiliary repository for project " + sourceExercise.getProjectKey(), e);
        }
        var url = new LocalVCRepositoryUri(repositoryUriOf(sourceAuxRepo)).toString();
        repository.setRepositoryUri(url);
        return auxiliaryRepositoryRepository.save(repository);
    }

    // TEST
    public void importExercise_created(ProgrammingLanguage programmingLanguage, boolean recreateBuildPlans, boolean addAuxRepos) throws Exception {
        boolean staticCodeAnalysisEnabled = programmingLanguage == JAVA || programmingLanguage == SWIFT;
        // Setup exercises for import
        ProgrammingExercise sourceExercise = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndStaticCodeAnalysisCategories(programmingLanguage,
                userPrefix);
        sourceExercise.setPlagiarismDetectionConfig(PlagiarismDetectionConfig.createDefault());
        sourceExercise.setStaticCodeAnalysisEnabled(staticCodeAnalysisEnabled);
        sourceExercise = programmingExerciseRepository.save(sourceExercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(sourceExercise);
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(sourceExercise);
        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);
        Course targetCourse = courseUtilService.addEnrolledEmptyCourse(userPrefix);
        ProgrammingExercise exerciseToBeImported = ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("ImportTitle", "imported", sourceExercise, targetCourse);
        exerciseToBeImported.setStaticCodeAnalysisEnabled(staticCodeAnalysisEnabled);
        if (addAuxRepos) {
            addAuxiliaryRepositoryToProgrammingExercise(sourceExercise);
        }
        // Mock requests
        setupSourceRepositories(sourceExercise);
        setupRepositories(exerciseToBeImported);
        mockDelegate.mockConnectorRequestsForImport(sourceExercise, exerciseToBeImported, recreateBuildPlans, addAuxRepos);
        setupMocksForConsistencyChecksOnImport(sourceExercise);

        // Create request parameters
        var params = new LinkedMultiValueMap<String, String>();
        params.add("recreateBuildPlans", String.valueOf(recreateBuildPlans));

        // Import the exercise and load all referenced entities
        var importResponse = request.postWithResponseBody("/api/programming/programming-exercises/import?sourceExerciseId=" + sourceExercise.getId(), exerciseToBeImported,
                ProgrammingExercise.class, params, HttpStatus.OK);

        // Traced read contract of the import response: the client navigates to the new exercise and renders it from
        // the nested course, so id, title, the discriminator and the nested course identity are needed.
        assertThat(importResponse.getId()).isNotNull();
        exerciseUtilService.assertHasPermanentConfigurations(importResponse.getId());
        assertThat(importResponse.getTitle()).isEqualTo("ImportTitle");
        assertThat(importResponse.getShortName()).isEqualTo("imported");
        assertThat(importResponse.getProgrammingLanguage()).isEqualTo(programmingLanguage);
        assertThat(importResponse.getCourseViaExerciseGroupOrCourseMember().getId()).isEqualTo(targetCourse.getId());
        assertThat(importResponse.getCourseViaExerciseGroupOrCourseMember().getTitle()).isEqualTo(targetCourse.getTitle());
        assertThat(importResponse.getCourseViaExerciseGroupOrCourseMember().getShortName()).isEqualTo(targetCourse.getShortName());

        if (addAuxRepos) {
            // The auxiliary repositories are rebuilt from the source exercise: assert the rows and their back
            // reference from a fresh query, a parent-side assertion passes while the foreign key column is null.
            var persistedAuxiliaryRepositories = auxiliaryRepositoryRepository.findByExerciseId(importResponse.getId());
            assertThat(persistedAuxiliaryRepositories).hasSameSizeAs(auxiliaryRepositoryRepository.findByExerciseId(sourceExercise.getId()));
            assertThat(persistedAuxiliaryRepositories).allSatisfy(auxiliaryRepository -> {
                assertThat(auxiliaryRepository.getName()).isNotBlank();
                assertThat(auxiliaryRepository.getExercise().getId()).isEqualTo(importResponse.getId());
            });
        }

        var importedExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(importResponse);

        if (staticCodeAnalysisEnabled) {
            // Assert correct creation of static code analysis categories
            var importedCategoryIds = importedExercise.getStaticCodeAnalysisCategories().stream().map(StaticCodeAnalysisCategory::getId).collect(Collectors.toSet());
            var sourceCategoryIds = sourceExercise.getStaticCodeAnalysisCategories().stream().map(StaticCodeAnalysisCategory::getId).collect(Collectors.toSet());
            assertThat(importedCategoryIds).doesNotContainAnyElementsOf(sourceCategoryIds);
            assertThat(importedExercise.getStaticCodeAnalysisCategories()).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id", "exercise")
                    .containsExactlyInAnyOrderElementsOf(sourceExercise.getStaticCodeAnalysisCategories());
        }

        // Assert correct creation of test cases
        var importedTestCaseIds = importedExercise.getTestCases().stream().map(ProgrammingExerciseTestCase::getId).collect(Collectors.toSet());
        var sourceTestCaseIds = sourceExercise.getTestCases().stream().map(ProgrammingExerciseTestCase::getId).collect(Collectors.toSet());
        assertThat(importedTestCaseIds).doesNotContainAnyElementsOf(sourceTestCaseIds);
        assertThat(importedExercise.getTestCases()).usingRecursiveFieldByFieldElementComparator()
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("id", "exercise", "tasks").containsExactlyInAnyOrderElementsOf(sourceExercise.getTestCases());

        // Assert creation of new build plan ids
        assertThat(importedExercise.getSolutionParticipation().getBuildPlanId()).isNotBlank().isNotEqualTo(sourceExercise.getSolutionParticipation().getBuildPlanId());
        assertThat(importedExercise.getTemplateParticipation().getBuildPlanId()).isNotBlank().isNotEqualTo(sourceExercise.getTemplateParticipation().getBuildPlanId());
    }

    public void updateBuildPlanURL() throws Exception {
        try (MockedStatic<JenkinsBuildPlanUtils> mockedUtils = mockStatic(JenkinsBuildPlanUtils.class)) {
            ArgumentCaptor<String> toBeReplacedCaptor = ArgumentCaptor.forClass(String.class);
            ArgumentCaptor<String> replacementCaptor = ArgumentCaptor.forClass(String.class);
            mockedUtils.when(() -> JenkinsBuildPlanUtils.replaceScriptParameters(any(), toBeReplacedCaptor.capture(), replacementCaptor.capture())).thenCallRealMethod();

            boolean staticCodeAnalysisEnabled = true;
            // Setup exercises for import
            ProgrammingExercise sourceExercise = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndStaticCodeAnalysisCategories(JAVA, userPrefix);
            sourceExercise.setStaticCodeAnalysisEnabled(staticCodeAnalysisEnabled);
            var sourceBuildConfig = programmingExerciseUtilService.buildConfigOf(sourceExercise);
            sourceBuildConfig.generateAndSetBuildPlanAccessSecret();
            programmingExerciseUtilService.addTestCasesToProgrammingExercise(sourceExercise);
            programmingExerciseBuildConfigRepository.save(sourceBuildConfig);
            sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);
            ProgrammingExercise exerciseToBeImported = ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("ImportTitle", "imported", sourceExercise,
                    courseUtilService.addEnrolledEmptyCourse(userPrefix));
            exerciseToBeImported.setStaticCodeAnalysisEnabled(staticCodeAnalysisEnabled);

            // Mock requests
            setupSourceRepositories(sourceExercise);
            setupRepositories(exerciseToBeImported);
            mockDelegate.mockConnectorRequestsForImport(sourceExercise, exerciseToBeImported, false, false);
            setupMocksForConsistencyChecksOnImport(sourceExercise);

            // Create request parameters
            var params = new LinkedMultiValueMap<String, String>();
            params.add("recreateBuildPlans", String.valueOf(false));

            // Import the exercise and load all referenced entities
            var importedExercise = request.postWithResponseBody("/api/programming/programming-exercises/import?sourceExerciseId=" + sourceExercise.getId(), exerciseToBeImported,
                    ProgrammingExercise.class, params, HttpStatus.OK);

            // other calls are for repository URI replacements, we only care about build plan URL replacements
            List<String> toBeReplacedURLs = toBeReplacedCaptor.getAllValues().subList(0, 2);
            List<String> replacementURLs = replacementCaptor.getAllValues().subList(0, 2);

            // The build plan access secret is a server-side credential and is not part of the response contract, so it
            // is read back from the database instead of from the response.
            String importedBuildPlanAccessSecret = programmingExerciseBuildConfigRepository.findByProgrammingExerciseId(importedExercise.getId()).orElseThrow()
                    .getBuildPlanAccessSecret();
            assertThat(sourceBuildConfig.getBuildPlanAccessSecret()).isNotEqualTo(importedBuildPlanAccessSecret);
            assertThat(toBeReplacedURLs.getFirst()).contains(sourceBuildConfig.getBuildPlanAccessSecret());
            assertThat(toBeReplacedURLs.get(1)).contains(sourceBuildConfig.getBuildPlanAccessSecret());
            assertThat(replacementURLs.getFirst()).contains(importedBuildPlanAccessSecret);
            assertThat(replacementURLs.get(1)).contains(importedBuildPlanAccessSecret);
        }
    }

    // TEST
    public void importExercise_enablePlanFails() throws Exception {
        // Setup exercises for import
        ProgrammingExercise sourceExercise = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndStaticCodeAnalysisCategories(userPrefix);
        // programmingExerciseUtilService.addTestCasesToProgrammingExercise(sourceExercise);
        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);
        ProgrammingExercise exerciseToBeImported = ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("ImportTitle", "imported", sourceExercise,
                courseUtilService.addEnrolledEmptyCourse(userPrefix));

        // Mock requests
        mockDelegate.mockImportProgrammingExerciseWithFailingEnablePlan(sourceExercise, exerciseToBeImported, true, true);
        setupSourceRepositories(sourceExercise);
        setupRepositories(exerciseToBeImported);
        setupMocksForConsistencyChecksOnImport(sourceExercise);

        // Create request
        var params = new LinkedMultiValueMap<String, String>();
        params.add("recreateBuildPlans", "false");
        request.postWithResponseBody("/api/programming/programming-exercises/import?sourceExerciseId=" + sourceExercise.getId(), exerciseToBeImported, ProgrammingExercise.class,
                params, HttpStatus.INTERNAL_SERVER_ERROR);
    }

    // TEST
    public void importExercise_planDoesntExist() throws Exception {
        // Setup exercises for import
        ProgrammingExercise sourceExercise = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndStaticCodeAnalysisCategories(userPrefix);
        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);
        ProgrammingExercise exerciseToBeImported = ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("ImportTitle", "imported", sourceExercise,
                courseUtilService.addEnrolledEmptyCourse(userPrefix));

        // Mock requests
        mockDelegate.mockImportProgrammingExerciseWithFailingEnablePlan(sourceExercise, exerciseToBeImported, false, false);
        setupSourceRepositories(sourceExercise);
        setupRepositories(exerciseToBeImported);
        setupMocksForConsistencyChecksOnImport(sourceExercise);

        // Create request
        var params = new LinkedMultiValueMap<String, String>();
        params.add("recreateBuildPlans", "false");
        request.postWithResponseBody("/api/programming/programming-exercises/import?sourceExerciseId=" + sourceExercise.getId(), exerciseToBeImported, ProgrammingExercise.class,
                params, HttpStatus.INTERNAL_SERVER_ERROR);
    }

    // TEST
    public void testImportProgrammingExercise_team_modeChange() throws Exception {
        // Setup exercises for import
        ProgrammingExercise sourceExercise = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndStaticCodeAnalysisCategories(userPrefix);
        sourceExercise.setMode(ExerciseMode.INDIVIDUAL);
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(sourceExercise);
        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);
        sourceExercise.setCourse(sourceExercise.getCourseViaExerciseGroupOrCourseMember());
        programmingExerciseRepository.save(sourceExercise);
        programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);

        ProgrammingExercise exerciseToBeImported = ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("ImportTitle", "imported", sourceExercise,
                courseUtilService.addEnrolledEmptyCourse(userPrefix));
        exerciseToBeImported.setMode(TEAM);
        var teamAssignmentConfig = new TeamAssignmentConfig();
        teamAssignmentConfig.setMinTeamSize(1);
        teamAssignmentConfig.setMaxTeamSize(10);
        exerciseToBeImported.setTeamAssignmentConfig(teamAssignmentConfig);

        // Mock requests
        setupSourceRepositories(sourceExercise);
        setupRepositories(exerciseToBeImported);
        mockDelegate.mockConnectorRequestsForImport(sourceExercise, exerciseToBeImported, false, false);
        setupMocksForConsistencyChecksOnImport(sourceExercise);

        exerciseToBeImported = request.postWithResponseBody("/api/programming/programming-exercises/import?sourceExerciseId=" + sourceExercise.getId(), exerciseToBeImported,
                ProgrammingExercise.class, HttpStatus.OK);
        assertThat(exerciseToBeImported.getMode()).isEqualTo(TEAM);
        assertThat(exerciseToBeImported.getTeamAssignmentConfig().getMinTeamSize()).isEqualTo(teamAssignmentConfig.getMinTeamSize());
        assertThat(exerciseToBeImported.getTeamAssignmentConfig().getMaxTeamSize()).isEqualTo(teamAssignmentConfig.getMaxTeamSize());
        assertThat(teamRepository.findAllByExerciseIdWithEagerStudents(exerciseToBeImported, null)).isEmpty();

        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);
        assertThat(sourceExercise.getMode()).isEqualTo(ExerciseMode.INDIVIDUAL);
        assertThat(sourceExercise.getTeamAssignmentConfig()).isNull();
        assertThat(teamRepository.findAllByExerciseIdWithEagerStudents(sourceExercise, null)).isEmpty();
    }

    // TEST
    public void testImportProgrammingExercise_individual_modeChange() throws Exception {
        // Setup exercises for import
        ProgrammingExercise sourceExercise = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndStaticCodeAnalysisCategories(userPrefix);
        sourceExercise.setMode(TEAM);
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(sourceExercise);
        programmingExerciseRepository.save(sourceExercise);
        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);
        var teamAssignmentConfig = new TeamAssignmentConfig();
        teamAssignmentConfig.setMinTeamSize(1);
        teamAssignmentConfig.setMaxTeamSize(10);
        sourceExercise.setTeamAssignmentConfig(teamAssignmentConfig);
        sourceExercise.setCourse(sourceExercise.getCourseViaExerciseGroupOrCourseMember());
        programmingExerciseRepository.save(sourceExercise);
        var team = new Team();
        team.setShortName("testImportProgrammingExercise_individual_modeChange");
        teamRepository.save(sourceExercise, team);
        programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);

        ProgrammingExercise exerciseToBeImported = ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("ImportTitle", "imported", sourceExercise,
                courseUtilService.addEnrolledEmptyCourse(userPrefix));
        exerciseToBeImported.setMode(ExerciseMode.INDIVIDUAL);

        // Mock requests
        setupSourceRepositories(sourceExercise);
        setupRepositories(exerciseToBeImported);
        mockDelegate.mockConnectorRequestsForImport(sourceExercise, exerciseToBeImported, false, false);
        setupMocksForConsistencyChecksOnImport(sourceExercise);

        exerciseToBeImported = request.postWithResponseBody("/api/programming/programming-exercises/import?sourceExerciseId=" + sourceExercise.getId(), exerciseToBeImported,
                ProgrammingExercise.class, HttpStatus.OK);

        assertThat(exerciseToBeImported.getMode()).isEqualTo(ExerciseMode.INDIVIDUAL);
        assertThat(exerciseToBeImported.getTeamAssignmentConfig()).isNull();
        assertThat(teamRepository.findAllByExerciseIdWithEagerStudents(exerciseToBeImported, null)).isEmpty();

        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);
        assertThat(sourceExercise.getMode()).isEqualTo(TEAM);
        assertThat(teamRepository.findAllByExerciseIdWithEagerStudents(sourceExercise, null)).hasSize(1);
    }

    // TEST
    public void testImportProgrammingExercise_scaChange() throws Exception {
        // Setup exercises for import
        ProgrammingExercise sourceExercise = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndStaticCodeAnalysisCategories(userPrefix);
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(sourceExercise);
        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);
        ProgrammingExercise exerciseToBeImported = ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("ImportTitle", "imported", sourceExercise,
                courseUtilService.addEnrolledEmptyCourse(userPrefix));

        // Mock requests
        mockDelegate.mockConnectorRequestsForImport(sourceExercise, exerciseToBeImported, true, false);
        setupMocksForConsistencyChecksOnImport(sourceExercise);

        // Create request
        var params = new LinkedMultiValueMap<String, String>();
        params.add("recreateBuildPlans", "true");
        exerciseToBeImported = request.postWithResponseBody("/api/programming/programming-exercises/import?sourceExerciseId=" + sourceExercise.getId(), exerciseToBeImported,
                ProgrammingExercise.class, params, HttpStatus.OK);

        // Assertions
        assertThat(exerciseToBeImported.isStaticCodeAnalysisEnabled()).isTrue();
        assertThat(exerciseToBeImported.getStaticCodeAnalysisCategories()).isEmpty();
        assertThat(exerciseToBeImported.getMaxStaticCodeAnalysisPenalty()).isNull();
    }

    public void testImportProgrammingExercise_scaChange_activated() throws Exception {
        // Setup exercises for import
        ProgrammingExercise sourceExercise = (ProgrammingExercise) programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(false, userPrefix).getExercises()
                .iterator().next();
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(sourceExercise);
        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);
        ProgrammingExercise exerciseToBeImported = ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("ImportTitle", "imported", sourceExercise,
                courseUtilService.addEnrolledEmptyCourse(userPrefix));
        exerciseToBeImported.setStaticCodeAnalysisEnabled(true);
        exerciseToBeImported.setMaxStaticCodeAnalysisPenalty(80);

        // Mock requests
        mockDelegate.mockConnectorRequestsForImport(sourceExercise, exerciseToBeImported, true, false);
        setupSourceRepositories(sourceExercise);
        setupRepositories(exerciseToBeImported);
        setupMocksForConsistencyChecksOnImport(sourceExercise);

        // Create request
        var params = new LinkedMultiValueMap<String, String>();
        params.add("recreateBuildPlans", "true");
        exerciseToBeImported = request.postWithResponseBody("/api/programming/programming-exercises/import?sourceExerciseId=" + sourceExercise.getId(), exerciseToBeImported,
                ProgrammingExercise.class, params, HttpStatus.OK);

        // Assertions
        var staticCodeAnalysisCategories = staticCodeAnalysisCategoryRepository.findByExerciseId(exerciseToBeImported.getId());
        assertThat(exerciseToBeImported.isStaticCodeAnalysisEnabled()).isTrue();
        ProgrammingExercise finalSourceExercise = sourceExercise;
        var defaultCategories = StaticCodeAnalysisConfigurer.staticCodeAnalysisConfiguration().get(sourceExercise.getProgrammingLanguage()).stream()
                .map(s -> s.toStaticCodeAnalysisCategory(finalSourceExercise)).collect(Collectors.toSet());
        assertThat(staticCodeAnalysisCategories).usingRecursiveFieldByFieldElementComparatorOnFields("name", "state", "penalty", "maxPenalty")
                .containsExactlyInAnyOrderElementsOf(defaultCategories);
        assertThat(exerciseToBeImported.getMaxStaticCodeAnalysisPenalty()).isEqualTo(80);
    }

    public void testImportProgrammingExerciseLockRepositorySubmissionPolicyChange() throws Exception {
        // Setup exercises for import
        ProgrammingExercise sourceExercise = (ProgrammingExercise) programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(false, userPrefix).getExercises()
                .iterator().next();
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(sourceExercise);
        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);
        ProgrammingExercise exerciseToBeImported = ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("ImportTitle", "imported", sourceExercise,
                courseUtilService.addEnrolledEmptyCourse(userPrefix));

        var submissionPolicy = new LockRepositoryPolicy();
        submissionPolicy.setSubmissionLimit(5);
        exerciseToBeImported.setSubmissionPolicy(submissionPolicy);

        // Mock requests
        setupSourceRepositories(sourceExercise);
        setupRepositories(exerciseToBeImported);
        mockDelegate.mockConnectorRequestsForImport(sourceExercise, exerciseToBeImported, false, false);
        setupMocksForConsistencyChecksOnImport(sourceExercise);

        exerciseToBeImported = request.postWithResponseBody("/api/programming/programming-exercises/import?sourceExerciseId=" + sourceExercise.getId(), exerciseToBeImported,
                ProgrammingExercise.class, HttpStatus.OK);

        assertThat(exerciseToBeImported.getSubmissionPolicy().getClass()).isEqualTo(LockRepositoryPolicy.class);
        assertThat(exerciseToBeImported.getSubmissionPolicy().getSubmissionLimit()).isEqualTo(5);

        // The request carries a policy without an id and the import saves it once: the new exercise must own exactly
        // one row. A duplicate insert stays invisible to every assertion on the response. The count is scoped to this
        // exercise, because the policy table is shared with every test running in parallel.
        assertThat(submissionPolicyRepository.findAllByProgrammingExerciseIds(Set.of(exerciseToBeImported.getId()))).hasSize(1);
        var persistedPolicy = submissionPolicyRepository.findByProgrammingExerciseId(exerciseToBeImported.getId());
        assertThat(persistedPolicy).isNotNull();
        assertThat(persistedPolicy.getId()).isEqualTo(exerciseToBeImported.getSubmissionPolicy().getId());
        assertThat(persistedPolicy.getSubmissionLimit()).isEqualTo(5);
        assertThat(persistedPolicy.isActive()).isTrue();

        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);
        assertThat(sourceExercise.getSubmissionPolicy()).isNull();
    }

    public void testImportProgrammingExerciseNoneSubmissionPolicyChange() throws Exception {
        // Setup exercises for import
        ProgrammingExercise sourceExercise = (ProgrammingExercise) programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(false, userPrefix).getExercises()
                .iterator().next();
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(sourceExercise);
        var submissionPolicy = new LockRepositoryPolicy();
        submissionPolicy.setSubmissionLimit(5);
        submissionPolicy.setProgrammingExercise(sourceExercise);
        submissionPolicy.setActive(true);
        programmingExerciseUtilService.addSubmissionPolicyToExercise(submissionPolicy, sourceExercise);
        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);

        ProgrammingExercise exerciseToBeImported = ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("ImportTitle", "imported", sourceExercise,
                courseUtilService.addEnrolledEmptyCourse(userPrefix));
        exerciseToBeImported.setSubmissionPolicy(null);

        // Mock requests
        setupSourceRepositories(sourceExercise);
        setupRepositories(exerciseToBeImported);
        mockDelegate.mockConnectorRequestsForImport(sourceExercise, exerciseToBeImported, false, false);
        setupMocksForConsistencyChecksOnImport(sourceExercise);

        exerciseToBeImported = request.postWithResponseBody("/api/programming/programming-exercises/import?sourceExerciseId=" + sourceExercise.getId(), exerciseToBeImported,
                ProgrammingExercise.class, HttpStatus.OK);

        assertThat(exerciseToBeImported.getSubmissionPolicy()).isNull();

        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);
        assertThat(sourceExercise.getSubmissionPolicy()).isNotNull();
    }

    /**
     * Method to test the correct import of a programming exercise into an exam during an exam import
     * For more Information see {@link ExamImportService}
     */
    public void importProgrammingExerciseAsPartOfExamImport() throws Exception {
        // Setup existing exam and exercise
        Exam sourceExam = examUtilService.addExamWithExerciseGroup(course, true);

        ProgrammingExercise sourceExercise = programmingExerciseUtilService.addProgrammingExerciseToExam(sourceExam, 0);
        sourceExercise.setStaticCodeAnalysisEnabled(false);
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(sourceExercise);
        sourceExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(sourceExercise);

        // Setup to be imported exam and exercise
        Exam targetExam = ExamFactory.generateExam(course);
        ExerciseGroup targetExerciseGroup = ExamFactory.generateExerciseGroup(true, targetExam);
        ProgrammingExercise exerciseToBeImported = ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("ImportTitle", "imported", sourceExercise, course);
        // Exam Exercise has no course
        exerciseToBeImported.setCourse(null);
        exerciseToBeImported.setExerciseGroup(targetExerciseGroup);
        targetExerciseGroup.addExercise(exerciseToBeImported);
        exerciseToBeImported.forceNewProjectKey();
        // The Id of the sourceExercise is used to retrieve it from the database
        exerciseToBeImported.setId(sourceExercise.getId());

        // Mock requests
        setupSourceRepositories(sourceExercise);
        setupRepositories(exerciseToBeImported);
        mockDelegate.mockGetCiProjectMissing(exerciseToBeImported);
        mockDelegate.mockConnectorRequestsForImport(sourceExercise, exerciseToBeImported, false, false);
        Path targetProjectFolder = localVCBasePath.resolve(exerciseToBeImported.getProjectKey());
        RepositoryExportTestUtil.safeDeleteDirectory(targetProjectFolder);
        // Import the exam
        targetExam.setChannelName("testchannel-imported");
        // The import response carries only the imported exam's id/title; re-fetch the persisted exam graph to assert it.
        Long importedExamId = request.postWithResponseBody("/api/exam/courses/" + course.getId() + "/exam-import", ExamImportDTO.of(targetExam, course.getId()),
                ExamImportResultDTO.class, HttpStatus.CREATED).exam().id();
        final Exam received = examTestRepository.findWithExerciseGroupsAndExercisesByIdOrElseThrow(importedExamId);

        // Extract the programming exercise from the exam
        Exercise exerciseReceived = received.getExerciseGroups().getFirst().getExercises().stream().findFirst().orElseThrow();
        // Additionally, get the programming exercise from the server
        var importedExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences((ProgrammingExercise) exerciseReceived);

        assertThat(importedExercise.getId()).isNotNull();
        assertThat(importedExercise.getTitle()).isEqualTo(exerciseReceived.getTitle());
        // Check server-exercise
        assertThat(importedExercise.getTitle()).isEqualTo(exerciseToBeImported.getTitle());
        assertThat(importedExercise.getShortName()).isEqualTo(exerciseToBeImported.getShortName());
        assertThat(importedExercise.getExerciseGroup()).isNotEqualTo(targetExam.getExerciseGroups().getFirst());
        // Check exercise send to client after importing
        assertThat(exerciseReceived.getTitle()).isEqualTo(exerciseToBeImported.getTitle());
        assertThat(exerciseReceived.getShortName()).isEqualTo(exerciseToBeImported.getShortName());
        assertThat(exerciseReceived.getExerciseGroup()).isNotEqualTo(targetExam.getExerciseGroups().getFirst());

        // Assert correct creation of test cases
        var importedTestCaseIds = importedExercise.getTestCases().stream().map(ProgrammingExerciseTestCase::getId).toList();
        var sourceTestCaseIds = sourceExercise.getTestCases().stream().map(ProgrammingExerciseTestCase::getId).toList();
        assertThat(importedTestCaseIds).doesNotContainAnyElementsOf(sourceTestCaseIds);
        assertThat(importedExercise.getTestCases()).usingRecursiveFieldByFieldElementComparator()
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("id", "exercise", "tasks").containsExactlyInAnyOrderElementsOf(sourceExercise.getTestCases());
    }

    // TEST
    public void createProgrammingExercise_validExercise_structureOracle() throws Exception {
        mockDelegate.mockConnectorRequestsForSetup(exercise, false, false, false);
        exercise.setChannelName("testchannel-pe");

        final var generatedExercise = request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig),
                ProgrammingExercise.class, HttpStatus.CREATED);
        String response = request.putWithResponseBody("/api/programming/programming-exercises/" + generatedExercise.getId() + "/generate-tests", generatedExercise, String.class,
                HttpStatus.OK);
        assertThat(response).startsWith("Successfully generated the structure oracle");

        List<RevCommit> testRepoCommits = testRepo.workingCopyCommits();
        assertThat(testRepoCommits).hasSize(2);

        assertThat(testRepoCommits.getFirst().getFullMessage()).isEqualTo("Update the structure oracle file.");
        List<DiffEntry> changes = getChanges(testRepo.workingCopy().getRepository(), testRepoCommits.getFirst());
        assertThat(changes).hasSize(1);
        assertThat(changes.getFirst().getChangeType()).isEqualTo(DiffEntry.ChangeType.MODIFY);
        assertThat(changes.getFirst().getOldPath()).endsWith("test.json");

        // Second time leads to a bad request because the file did not change
        var expectedHeaders = new HashMap<String, String>();
        expectedHeaders.put("X-artemisApp-alert", "Did not update the oracle because there have not been any changes to it.");
        request.putWithResponseBody("/api/programming/programming-exercises/" + generatedExercise.getId() + "/generate-tests", generatedExercise, String.class,
                HttpStatus.BAD_REQUEST, expectedHeaders);
        assertThat(response).startsWith("Successfully generated the structure oracle");
    }

    // TEST
    public void createProgrammingExercise_noTutors_created() throws Exception {
        mockDelegate.mockConnectorRequestsForSetup(exercise, false, false, false);
        exercise.setChannelName("testchannel-pe");
        final var generatedExercise = request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig),
                ProgrammingExercise.class, HttpStatus.CREATED);
        validateProgrammingExercise(generatedExercise);
    }

    // TEST
    public void startProgrammingExercise_correctInitializationState(ExerciseMode exerciseMode) throws Exception {
        setupCourseWithProgrammingExercise(exerciseMode);
        var user = userRepo.findOneByLogin(userPrefix + STUDENT_LOGIN).orElseThrow();
        Participant participant = user;
        if (exerciseMode == TEAM) {
            participant = setupTeam(user);
        }
        mockDelegate.mockConnectorRequestsForStartParticipation(exercise, participant.getParticipantIdentifier(), participant.getParticipants(), true);
        final var path = "/api/exercise/exercises/" + exercise.getId() + "/participations";
        final var participation = request.postWithResponseBody(path, null, ProgrammingExerciseStudentParticipation.class, HttpStatus.CREATED);
        assertThat(participation.getInitializationState()).as("Participation should be initialized").isEqualTo(InitializationState.INITIALIZED);
    }

    // TEST
    public void startProgrammingExercise_correctInitializationState() throws Exception {
        var user = userUtilService.createAndSaveUser("edx_student1");
        user.setInternal(true);
        user = userRepo.save(user);

        final Course course = setupCourseWithProgrammingExercise(ExerciseMode.INDIVIDUAL);
        userUtilService.enrollUserInCourse(user, course, CourseRole.STUDENT);
        Participant participant = user;

        mockDelegate.mockConnectorRequestsForStartParticipation(exercise, participant.getParticipantIdentifier(), participant.getParticipants(), true);

        final var path = "/api/exercise/exercises/" + exercise.getId() + "/participations";
        final var participation = request.postWithResponseBody(path, null, ProgrammingExerciseStudentParticipation.class, HttpStatus.CREATED);
        assertThat(participation.getInitializationState()).as("Participation should be initialized").isEqualTo(InitializationState.INITIALIZED);
    }

    public void startProgrammingExercise(Boolean offlineIde) throws Exception {
        exercise.setAllowOnlineEditor(true);
        exercise.setAllowOfflineIde(offlineIde);
        exercise = saveWithBuildConfig(exercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);

        startProgrammingExercise_correctInitializationState(INDIVIDUAL);
    }

    private Course setupCourseWithProgrammingExercise(ExerciseMode exerciseMode) {
        final var course = exercise.getCourseViaExerciseGroupOrCourseMember();
        exercise.setMode(exerciseMode);
        saveWithBuildConfig(exercise);
        programmingExerciseParticipationUtilService.addTemplateParticipationForProgrammingExercise(exercise);
        programmingExerciseParticipationUtilService.addSolutionParticipationForProgrammingExercise(exercise);
        return course;
    }

    // TEST
    public void resumeProgrammingExercise_doesNotExist(ExerciseMode exerciseMode) throws Exception {
        setupCourseWithProgrammingExercise(exerciseMode);
        request.putWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations/-1/resume-programming-participation", null,
                ProgrammingExerciseStudentParticipation.class, HttpStatus.NOT_FOUND);
    }

    // TEST
    public void resumeProgrammingExercise_correctInitializationState(ExerciseMode exerciseMode) throws Exception {
        var participation = createStudentParticipationWithSubmission(exerciseMode);

        // These will be updated when the participation is resumed.
        participation.setInitializationState(InitializationState.INACTIVE);
        participation.setBuildPlanId(null);
        programmingExerciseStudentParticipationRepository.saveAndFlush(participation);

        var participant = participation.getParticipant();
        mockDelegate.mockConnectorRequestsForResumeParticipation(exercise, participant.getParticipantIdentifier(), participant.getParticipants(), true);

        participation = request.putWithResponseBody(
                "/api/exercise/exercises/" + exercise.getId() + "/participations/" + participation.getId() + "/resume-programming-participation", null,
                ProgrammingExerciseStudentParticipation.class, HttpStatus.OK);

        assertThat(participation.getInitializationState()).as("Participation should be initialized").isEqualTo(InitializationState.INITIALIZED);
        assertThat(participation.getBuildPlanId()).as("Build Plan Id should be set")
                .isEqualTo(exercise.getProjectKey().toUpperCase(Locale.ROOT) + "-" + participant.getParticipantIdentifier().toUpperCase(Locale.ROOT));
    }

    // TEST TODO Enable
    public void resumeProgrammingExerciseByPushingIntoRepo_correctInitializationState(ExerciseMode exerciseMode, Object body) throws Exception {
        var participation = createStudentParticipationWithSubmission(exerciseMode);
        var participant = participation.getParticipant();

        mockDelegate.mockConnectorRequestsForResumeParticipation(exercise, participant.getParticipantIdentifier(), participant.getParticipants(), true);
        mockDelegate.mockNotifyPush(participation);

        // These will be updated when pushing a commit
        participation.setInitializationState(InitializationState.INACTIVE);
        participation.setBuildPlanId(null);
        programmingExerciseStudentParticipationRepository.saveAndFlush(participation);

        // Mock REST Call from the VCS for a new programming submission (happens as part of the webhook after pushing code to git)
        request.postWithoutLocation("/api/programming/public/programming-submissions/" + participation.getId(), body, HttpStatus.OK, new HttpHeaders());

        // Fetch updated participation and assert
        ProgrammingExerciseStudentParticipation updatedParticipation = (ProgrammingExerciseStudentParticipation) participationRepository.findByIdElseThrow(participation.getId());
        assertThat(updatedParticipation.getInitializationState()).as("Participation should be initialized").isEqualTo(InitializationState.INITIALIZED);
        assertThat(updatedParticipation.getBuildPlanId()).as("Build Plan Id should be set")
                .isEqualTo(exercise.getProjectKey().toUpperCase(Locale.ROOT) + "-" + participant.getParticipantIdentifier().toUpperCase(Locale.ROOT));
    }

    // TEST
    public void resumeProgrammingExerciseByTriggeringBuild_correctInitializationState(ExerciseMode exerciseMode, SubmissionType submissionType) throws Exception {
        var participation = createStudentParticipationWithSubmission(exerciseMode);
        var participant = participation.getParticipant();

        mockDelegate.mockTriggerParticipationBuild(participation);
        // We need to mock the call again because we are triggering the build twice in order to verify that the submission isn't re-created
        mockDelegate.mockTriggerParticipationBuild(participation);

        // These will be updated when triggering a build
        participation.setInitializationState(InitializationState.INACTIVE);
        participation.setBuildPlanId(null);
        programmingExerciseStudentParticipationRepository.saveAndFlush(participation);

        // Construct trigger-build url and execute request
        submissionType = submissionType == null ? SubmissionType.MANUAL : submissionType;
        String url = "/api/programming/programming-submissions/" + participation.getId() + "/trigger-build?submissionType=" + submissionType.name();
        request.postWithoutLocation(url, null, HttpStatus.OK, new HttpHeaders());

        // Fetch updated participation and assert
        ProgrammingExerciseStudentParticipation updatedParticipation = (ProgrammingExerciseStudentParticipation) participationRepository.findByIdElseThrow(participation.getId());
        assertThat(updatedParticipation.getInitializationState()).as("Participation should be initialized").isEqualTo(InitializationState.INITIALIZED);
        assertThat(updatedParticipation.getBuildPlanId()).as("Build Plan Id should be set")
                .isEqualTo(exercise.getProjectKey().toUpperCase(Locale.ROOT) + "-" + participant.getParticipantIdentifier().toUpperCase(Locale.ROOT));

        // Trigger the build again and make sure no new submission is created
        request.postWithoutLocation(url, null, HttpStatus.OK, new HttpHeaders());
        var submissions = submissionRepository.findAllByParticipationId(participation.getId());
        assertThat(submissions).hasSize(1);
    }

    // TEST
    public void resumeProgrammingExerciseByTriggeringFailedBuild_correctInitializationState(ExerciseMode exerciseMode, boolean buildPlanExists) throws Exception {
        var participation = createStudentParticipationWithSubmission(exerciseMode);
        var participant = participation.getParticipant();

        mockDelegate.mockTriggerFailedBuild(participation);
        // We need to mock the call again because we are triggering the build twice in order to verify that the submission isn't re-created
        mockDelegate.mockTriggerFailedBuild(participation);

        // These will be updated triggering a failed build
        participation.setInitializationState(InitializationState.INACTIVE);
        participation.setBuildPlanId(!buildPlanExists ? null : participation.getBuildPlanId());
        programmingExerciseStudentParticipationRepository.saveAndFlush(participation);

        if (!buildPlanExists) {
            mockDelegate.mockConnectorRequestsForResumeParticipation(exercise, participant.getParticipantIdentifier(), participant.getParticipants(), true);
            participation = request.putWithResponseBody(
                    "/api/exercise/exercises/" + exercise.getId() + "/participations/" + participation.getId() + "/resume-programming-participation", null,
                    ProgrammingExerciseStudentParticipation.class, HttpStatus.OK);
        }

        // Construct trigger-build url and execute request
        String url = "/api/programming/participations/" + participation.getId() + "/trigger-failed-build";
        request.postWithoutLocation(url, null, HttpStatus.OK, new HttpHeaders());

        // Fetch updated participation and assert
        ProgrammingExerciseStudentParticipation updatedParticipation = (ProgrammingExerciseStudentParticipation) participationRepository.findByIdElseThrow(participation.getId());
        assertThat(updatedParticipation.getInitializationState()).as("Participation should be initialized").isEqualTo(InitializationState.INITIALIZED);
        assertThat(updatedParticipation.getBuildPlanId()).as("Build Plan Id should be set")
                .isEqualTo(exercise.getProjectKey().toUpperCase(Locale.ROOT) + "-" + participant.getParticipantIdentifier().toUpperCase(Locale.ROOT));

        // Trigger the build again and make sure no new submission is created
        request.postWithoutLocation(url, null, HttpStatus.OK, new HttpHeaders());
        var submissions = submissionRepository.findAllByParticipationId(participation.getId());
        assertThat(submissions).hasSize(1);
    }

    // TEST
    public void resumeProgrammingExerciseByTriggeringInstructorBuild_correctInitializationState(ExerciseMode exerciseMode) throws Exception {
        var participation = createStudentParticipationWithSubmission(exerciseMode);
        var participant = participation.getParticipant();

        mockDelegate.mockTriggerInstructorBuildAll(participation);
        // We need to mock the call again because we are triggering the build twice in order to verify that the submission isn't re-created
        mockDelegate.mockTriggerInstructorBuildAll(participation);

        // These will be updated triggering a failed build
        participation.setInitializationState(InitializationState.INACTIVE);
        participation.setBuildPlanId(null);
        programmingExerciseStudentParticipationRepository.saveAndFlush(participation);

        var url = "/api/programming/programming-exercises/" + exercise.getId() + "/trigger-instructor-build-all";
        request.postWithoutLocation(url, null, HttpStatus.OK, new HttpHeaders());
        await().timeout(20, TimeUnit.SECONDS).until(() -> programmingExerciseRepository.findWithTemplateAndSolutionParticipationCategoriesById(exercise.getId()).isPresent()
                && participationRepository.findByIdElseThrow(participation.getId()).getInitializationState().hasCompletedState(InitializationState.INITIALIZED));

        // Fetch updated participation and assert
        ProgrammingExerciseStudentParticipation updatedParticipation = (ProgrammingExerciseStudentParticipation) participationRepository.findByIdElseThrow(participation.getId());
        assertThat(updatedParticipation.getInitializationState()).as("Participation should be initialized").isEqualTo(InitializationState.INITIALIZED);
        assertThat(updatedParticipation.getBuildPlanId()).as("Build Plan Id should be set")
                .isEqualTo(exercise.getProjectKey().toUpperCase(Locale.ROOT) + "-" + participant.getParticipantIdentifier().toUpperCase(Locale.ROOT));

        // Trigger the build again and make sure no new submission is created
        request.postWithoutLocation(url, null, HttpStatus.OK, new HttpHeaders());
        var submissions = submissionRepository.findAllByParticipationId(participation.getId());
        assertThat(submissions).hasSize(1);
    }

    public void exportInstructorAuxiliaryRepository_forbidden() throws Exception {
        generateProgrammingExerciseForExport();
        var auxRepo = addAuxiliaryRepositoryToProgrammingExercise(exercise);
        var url = "/api/programming/programming-exercises/" + exercise.getId() + "/export-instructor-auxiliary-repository?repositoryId=" + auxRepo.getId();
        request.get(url, HttpStatus.FORBIDDEN, String.class);
    }

    // Test
    public void exportInstructorRepositories_forbidden() throws Exception {
        exportInstructorRepository(RepositoryType.TEMPLATE, exerciseRepo, HttpStatus.FORBIDDEN);
        exportInstructorRepository(RepositoryType.SOLUTION, solutionRepo, HttpStatus.FORBIDDEN);
        exportInstructorRepository(RepositoryType.TESTS, testRepo, HttpStatus.FORBIDDEN);
    }

    private String exportInstructorRepository(RepositoryType repositoryType, LocalVCTestRepository localRepository, HttpStatus expectedStatus) throws Exception {
        generateProgrammingExerciseForExport();

        setupMockRepo(localRepository, repositoryType, "some-file.java");

        var url = "/api/programming/programming-exercises/" + exercise.getId() + "/export-instructor-repository/" + repositoryType.name();
        return request.get(url, expectedStatus, String.class);
    }

    private String exportStudentRequestedRepository(HttpStatus expectedStatus, boolean includeTests) throws Exception {
        generateProgrammingExerciseForExport();

        // The endpoint exports the solution repository, or the tests repository when tests are included, so those are the
        // ones that need a commit, and they need it in the bare repository the exercise actually points at. Seeding the
        // template repository of a different project key instead left the exported repository without any commit, which
        // used to produce a zero-byte archive that this test accepted as a successful export.
        String projectKey = exercise.getProjectKey();
        seedBareRepositoryWithCommit(projectKey, exercise.generateRepositoryName(RepositoryType.SOLUTION), "some-file.java");
        if (includeTests) {
            seedBareRepositoryWithCommit(projectKey, exercise.generateRepositoryName(RepositoryType.TESTS), "some-test-file.java");
        }

        var url = "/api/programming/programming-exercises/" + exercise.getId() + "/export-student-requested-repository?includeTests=" + includeTests;
        return request.get(url, expectedStatus, String.class);
    }

    /**
     * Creates a bare LocalVC repository at the given slug holding a single committed file, so that an export of it has
     * something to archive.
     */
    private void seedBareRepositoryWithCommit(String projectKey, String repositorySlug, String filename) throws Exception {
        RepositoryExportTestUtil.seedBareRepository(localVCLocalCITestService, projectKey, repositorySlug, git -> {
            try {
                Path file = git.getRepository().getWorkTree().toPath().resolve(filename);
                FileUtils.writeStringToFile(file.toFile(), "// " + filename, StandardCharsets.UTF_8);
                git.add().addFilepattern(filename).call();
                GitService.commit(git).setMessage("Added " + filename).call();
            }
            catch (IOException | GitAPIException e) {
                throw new UncheckedIOException(new IOException("Could not seed " + repositorySlug, e));
            }
        });
    }

    /**
     * Attempts to export a student repository and verifies that the file is (or is not) returned.
     *
     * @param authorized Whether to expect that the user is authorized.
     */
    public void exportStudentRepository(boolean authorized) throws Exception {
        HttpStatus expectedStatus = authorized ? HttpStatus.OK : HttpStatus.FORBIDDEN;
        generateProgrammingExerciseForExport();
        var participation = createStudentParticipationWithSubmission(INDIVIDUAL);
        var url = "/api/programming/programming-exercises/" + exercise.getId() + "/export-student-repository?participationId=" + participation.getId();
        String zip = request.get(url, expectedStatus, String.class);
        if (expectedStatus.is2xxSuccessful()) {
            assertThat(zip).isNotNull();
        }
        else {
            assertThat(zip).isNull();
        }
    }

    // Test

    /**
     * Test that the export of the instructor material works as expected with a build plan included (relevant for Jenkins setups).
     *
     * @throws Exception if the export fails
     */
    public void exportProgrammingExerciseInstructorMaterial_shouldReturnFileWithBuildplan() throws Exception {
        exportProgrammingExerciseInstructorMaterial_shouldReturnFile(false, true);
    }

    /**
     * Test that the export of the instructor material works as expected.
     *
     * @param saveEmbeddedFiles whether embedded files should be saved or not, not saving them simulates that embedded files are no longer stored on the file system
     * @throws Exception if the export fails
     */
    public void exportProgrammingExerciseInstructorMaterial_shouldReturnFile(boolean saveEmbeddedFiles, boolean shouldIncludeBuildplan) throws Exception {
        var zipFile = exportProgrammingExerciseInstructorMaterial(HttpStatus.OK, false, saveEmbeddedFiles, shouldIncludeBuildplan);
        // Assure that the zip folder is already created and not 'in creation' which would lead to a failure when extracting it in the next step
        // Also check that the file has some content (at least 1000 bytes) to ensure it's not empty/corrupted
        await().atMost(30, TimeUnit.SECONDS).until(() -> zipFile.exists() && zipFile.length() > 1000);
        assertThat(zipFile).isNotNull();
        waitForZipFileToBeCompleteElseFail(zipFile);

        String embeddedFileName1 = "Markdown_2023-05-06T16-17-46-410_ad323711.jpg";
        String embeddedFileName2 = "Markdown_2023-05-06T16-17-46-822_b921f475.jpg";
        // delete the files to not only make a test pass because a previous test run succeeded
        Path embeddedFilePath1 = FilePathConverter.getMarkdownFilePath().resolve(embeddedFileName1);
        Path embeddedFilePath2 = FilePathConverter.getMarkdownFilePath().resolve(embeddedFileName2);
        if (Files.exists(embeddedFilePath1)) {
            Files.delete(embeddedFilePath1);
        }
        if (Files.exists(embeddedFilePath2)) {
            Files.delete(embeddedFilePath2);
        }
        // Recursively unzip the exported file, to make sure there is no erroneous content
        Path extractedZipDir = zipFileTestUtilService.extractZipFileRecursively(zipFile.getAbsolutePath());

        // Check that the contents we created exist in the unzipped exported folder
        try (var files = Files.walk(extractedZipDir)) {
            List<Path> listOfIncludedFiles = files.filter(Files::isRegularFile).map(Path::getFileName).toList();
            assertThat(listOfIncludedFiles).anyMatch((filename) -> filename.toString().matches(".*-exercise.zip"))
                    .anyMatch((filename) -> filename.toString().matches(".*-solution.zip")).anyMatch((filename) -> filename.toString().matches(".*-tests.zip"))
                    .anyMatch((filename) -> filename.toString().matches(EXPORTED_EXERCISE_PROBLEM_STATEMENT_FILE_PREFIX + ".*.md"))
                    .anyMatch((filename) -> filename.toString().matches(EXPORTED_EXERCISE_DETAILS_FILE_PREFIX + ".*.json"));
            if (saveEmbeddedFiles) {
                assertThat(listOfIncludedFiles).anyMatch((filename) -> filename.toString().equals(embeddedFileName1))
                        .anyMatch((filename) -> filename.toString().equals(embeddedFileName2));
            }
            if (shouldIncludeBuildplan) {
                assertThat(listOfIncludedFiles).anyMatch((filename) -> BUILD_PLAN_FILE_NAME.equals(filename.toString()));
                Path buildPlanPath = listOfIncludedFiles.stream().filter(file -> BUILD_PLAN_FILE_NAME.equals(file.getFileName().toString())).findFirst().orElseThrow();
                String buildPlanContent = Files.readString(extractedZipDir.resolve(buildPlanPath), StandardCharsets.UTF_8);
                assertThat(buildPlanContent).isEqualTo("my build plan");
            }
            else {
                assertThat(listOfIncludedFiles).noneMatch((filename) -> BUILD_PLAN_FILE_NAME.equals(filename.toString()));
            }
        }

        RepositoryExportTestUtil.safeDeleteDirectory(extractedZipDir);
        FileUtils.delete(zipFile);
    }

    /**
     * Waits for a zip file to be fully written to disk by validating its structure.
     * <b>This is critical for slow CI environments where the file might exist but still be in the process of being written.</b>
     * The method validates the ZIP by attempting to open it, which checks for the End of Central Directory Record (EOCD)
     * that is written last in ZIP files.
     *
     * @param zipFile the zip file to wait for
     * @throws InterruptedException if the thread is interrupted while waiting
     */
    private void waitForZipFileToBeCompleteElseFail(File zipFile) throws InterruptedException {
        final int maxAttempts = 20;
        final int waitTimeMs = 500;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            if (!zipFile.exists()) {
                log.debug("Zip file does not exist yet, waiting... (attempt {}/{})", attempt, maxAttempts);
                Thread.sleep(waitTimeMs);
                continue;
            }

            // Try to open the ZIP file - this validates the complete structure including EOCD
            try (var ignored = new ZipFile(zipFile)) {
                log.info("Zip file is valid and complete after {} attempts (size: {} bytes)", attempt, zipFile.length());
                return;
            }
            catch (IOException exception) {
                log.debug("Zip file not yet valid (attempt {}/{}): {}", attempt, maxAttempts, exception.getMessage());
                Thread.sleep(waitTimeMs);
            }
        }

        fail("Zip file is not complete after " + maxAttempts + " attempts (final size: " + zipFile.length() + " bytes)");
    }

    public void exportProgrammingExerciseInstructorMaterial_withTeamConfig() throws Exception {
        TeamAssignmentConfig teamAssignmentConfig = new TeamAssignmentConfig();
        teamAssignmentConfig.setMinTeamSize(1);
        teamAssignmentConfig.setMaxTeamSize(10);
        exercise.setMode(ExerciseMode.TEAM);
        exercise = saveWithBuildConfig(exercise);
        exerciseUtilService.saveTeamAssignmentConfig(exercise, teamAssignmentConfig);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);

        var zipFile = exportProgrammingExerciseInstructorMaterial(HttpStatus.OK, false, false, false);
        // Assure, that the zip folder is already created and not 'in creation' which would lead to a failure when extracting it in the next step
        await().until(zipFile::exists);
        assertThat(zipFile).isNotNull();

        waitForZipFileToBeCompleteElseFail(zipFile);

        // Recursively unzip the exported file, to make sure there is no erroneous content
        Path extractedZipDir = zipFileTestUtilService.extractZipFileRecursively(zipFile.getAbsolutePath());

        try (var files = Files.walk(extractedZipDir)) {
            // Only test the correctly exported team assignment, other properties are tested above
            var json = files.filter(Files::isRegularFile).filter(file -> file.getFileName().toString().matches(EXPORTED_EXERCISE_DETAILS_FILE_PREFIX + ".*.json")).findFirst();
            assertThat(json).isPresent();

            // read the file the way the import from file and the sharing import read it
            var exportedExercise = objectMapper.readValue(json.get().toFile(), ImportProgrammingExerciseRequestDTO.class);
            assertThat(exportedExercise.teamAssignmentConfig()).isNotNull();
            assertThat(exportedExercise.teamAssignmentConfig().id()).isNull();
            assertThat(exportedExercise.teamAssignmentConfig().minTeamSize()).isEqualTo(1);
            assertThat(exportedExercise.teamAssignmentConfig().maxTeamSize()).isEqualTo(10);
        }

        RepositoryExportTestUtil.safeDeleteDirectory(extractedZipDir);
        FileUtils.delete(zipFile);
    }

    public void exportProgrammingExerciseInstructorMaterial_problemStatementNull_success() throws Exception {
        var zipFile = exportProgrammingExerciseInstructorMaterial(HttpStatus.OK, true, false, false);
        // Assure that the zip folder is already created and not 'in creation' which would lead to a failure when extracting it in the next step
        // Also check that the file has some content (at least 1000 bytes) to ensure it's not empty/corrupted
        await().atMost(30, TimeUnit.SECONDS).until(() -> zipFile.exists() && zipFile.length() > 1000);
        assertThat(zipFile).isNotNull();
        waitForZipFileToBeCompleteElseFail(zipFile);
        Path extractedZipDir = zipFileTestUtilService.extractZipFileRecursively(zipFile.getAbsolutePath());

        // Check that the contents we created exist in the unzipped exported folder
        try (var files = Files.walk(extractedZipDir)) {
            List<Path> listOfIncludedFiles = files.filter(Files::isRegularFile).map(Path::getFileName).toList();
            assertThat(listOfIncludedFiles).anyMatch((filename) -> filename.toString().matches(".*-exercise.zip"))
                    .anyMatch((filename) -> filename.toString().matches(".*-solution.zip")).anyMatch((filename) -> filename.toString().matches(".*-tests.zip"))
                    .anyMatch((filename) -> filename.toString().matches(EXPORTED_EXERCISE_DETAILS_FILE_PREFIX + ".*.json"));

        }

        RepositoryExportTestUtil.safeDeleteDirectory(extractedZipDir);
        FileUtils.delete(zipFile);
    }

    // Test
    public void exportProgrammingExerciseInstructorMaterial_problemStatementShouldContainTestNames() throws Exception {
        generateProgrammingExerciseForExport(false, false);
        exercise = saveWithBuildConfig(exercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);
        var tests = programmingExerciseUtilService.addTestCasesToProgrammingExercise(exercise);
        var test = tests.getFirst();
        exercise.setProblemStatement("[task][name](<testid>%s</testid>)".formatted(test.getId()));
        exercise = saveWithBuildConfig(exercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);

        createAndCommitDummyFileInLocalRepository(exerciseRepo, "Template.java");
        createAndCommitDummyFileInLocalRepository(solutionRepo, "Solution.java");
        createAndCommitDummyFileInLocalRepository(testRepo, "Tests.java");

        var url = "/api/programming/programming-exercises/" + exercise.getId() + "/export-instructor-exercise";
        var zipFile = request.getFile(url, HttpStatus.OK, new LinkedMultiValueMap<>());
        assertThat(zipFile).isNotNull();
        await().until(zipFile::exists);
        Path extractedZipDir = zipFileTestUtilService.extractZipFileRecursively(zipFile.getAbsolutePath());

        ImportProgrammingExerciseRequestDTO exportedExercise;
        try (var files = Files.walk(extractedZipDir)) {
            var exerciseDetailsFile = files.filter(Files::isRegularFile).filter(file -> file.getFileName().toString().matches(EXPORTED_EXERCISE_DETAILS_FILE_PREFIX + ".*\\.json"))
                    .findFirst().orElseThrow();
            exportedExercise = objectMapper.readValue(exerciseDetailsFile.toFile(), ImportProgrammingExerciseRequestDTO.class);
        }

        assertThat(exportedExercise.problemStatement()).isEqualTo("[task][name](%s)".formatted(test.getTestName()));

        RepositoryExportTestUtil.safeDeleteDirectory(extractedZipDir);
        FileUtils.delete(zipFile);
    }

    // Test
    public void exportProgrammingExerciseInstructorMaterial_forbidden() throws Exception {
        exportProgrammingExerciseInstructorMaterial(HttpStatus.FORBIDDEN, false, false, false);
    }

    /**
     * export programming exercise instructor material
     *
     * @param expectedStatus         the expected http status, e.g. 200 OK
     * @param problemStatementNull   whether the problem statement should be null or not
     * @param saveEmbeddedFiles      whether embedded files should be saved or not, not saving them simulates that embedded files are no longer stored on the file system
     * @param shouldIncludeBuildplan whether the build plan should be included in the export or not
     * @return the zip file
     * @throws Exception if the export fails
     */
    public File exportProgrammingExerciseInstructorMaterial(HttpStatus expectedStatus, boolean problemStatementNull, boolean saveEmbeddedFiles, boolean shouldIncludeBuildplan)
            throws Exception {
        var originalProblemStatement = exercise.getProblemStatement();
        log.info("Original problem statement before export: {}", originalProblemStatement);
        if (problemStatementNull) {
            generateProgrammingExerciseWithProblemStatementNullForExport();
        }
        else {
            generateProgrammingExerciseForExport(saveEmbeddedFiles, shouldIncludeBuildplan);
            if (originalProblemStatement != null) {
                log.info("Restoring custom problem statement for exercise {}", exercise.getId());
                exercise.setProblemStatement(originalProblemStatement);
                exercise = saveWithBuildConfig(exercise);
                programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);
            }
        }
        return exportProgrammingExerciseInstructorMaterial(expectedStatus);
    }

    private File exportProgrammingExerciseInstructorMaterial(HttpStatus expectedStatus) throws Exception {
        createAndCommitDummyFileInLocalRepository(exerciseRepo, "Template.java");
        createAndCommitDummyFileInLocalRepository(solutionRepo, "Solution.java");
        createAndCommitDummyFileInLocalRepository(testRepo, "Tests.java");

        // Verify that the exercise has proper repository URIs before export
        // This helps diagnose issues when exports fail
        verifyExerciseRepositoryUrisAreSet();

        // Wait for repositories to be fully clonable (not just exist on disk)
        // This prevents 503 errors caused by Git operations failing on repos that
        // aren't fully ready for cloning on slow CI systems
        waitForRepositoriesToBeClonable();

        var url = "/api/programming/programming-exercises/" + exercise.getId() + "/export-instructor-exercise";
        var zipFile = request.getFile(url, expectedStatus, new LinkedMultiValueMap<>());
        if (zipFile != null) {
            log.info("Exported instructor material zip at {}", zipFile.getAbsolutePath());
        }
        return zipFile;
    }

    /**
     * Waits for all exercise repositories (template, solution, tests) to be fully ready for cloning.
     * This addresses race conditions where Git clone operations fail with 503 errors because
     * the repositories aren't fully flushed to disk yet.
     */
    private void waitForRepositoriesToBeClonable() {
        var freshExercise = programmingExerciseRepository.findWithTemplateAndSolutionParticipationById(exercise.getId()).orElseThrow();

        // Wait for each repository to be clonable
        waitForSingleRepositoryToBeClonable(freshExercise.getTemplateRepositoryUri(), "template");
        waitForSingleRepositoryToBeClonable(freshExercise.getSolutionRepositoryUri(), "solution");
        waitForSingleRepositoryToBeClonable(freshExercise.getTestRepositoryUri(), "test");
    }

    /**
     * Waits for a single repository to be fully ready for cloning operations.
     *
     * @param repositoryUri the URI of the repository
     * @param repoType      the type of repository (for logging)
     */
    private void waitForSingleRepositoryToBeClonable(String repositoryUri, String repoType) {
        try {
            var localVcUri = new de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri(repositoryUri);
            Path repoPath = localVcUri.getLocalRepositoryPath(localVCBasePath);

            await().atMost(15, TimeUnit.SECONDS).pollInterval(200, TimeUnit.MILLISECONDS).until(() -> {
                try {
                    // Verify the repository can be opened and has valid refs
                    try (Git git = Git.open(repoPath.toFile())) {
                        var repo = git.getRepository();
                        // Check HEAD exists and is valid
                        var headRef = repo.resolve("HEAD");
                        if (headRef == null) {
                            return false;
                        }
                        // Try to parse the commit to ensure it's valid
                        try (var revWalk = new org.eclipse.jgit.revwalk.RevWalk(repo)) {
                            revWalk.parseCommit(headRef);
                        }
                        // Check that the default branch exists
                        var branches = git.branchList().call();
                        if (branches.isEmpty()) {
                            return false;
                        }
                        return true;
                    }
                }
                catch (Exception e) {
                    log.debug("Repository {} not ready yet: {}", repoType, e.getMessage());
                    return false;
                }
            });
            log.debug("Repository {} at {} is ready for cloning", repoType, repoPath);
        }
        catch (Exception e) {
            log.warn("Timeout waiting for {} repository to be clonable: {}", repoType, e.getMessage());
        }
    }

    /**
     * Verifies that the exercise has all repository URIs properly set and that the
     * corresponding LocalVC repositories exist on disk. This helps catch configuration
     * issues early and provides clear error messages for debugging.
     */
    private void verifyExerciseRepositoryUrisAreSet() {
        // Reload exercise to get the latest state from DB
        var freshExercise = programmingExerciseRepository.findWithTemplateAndSolutionParticipationById(exercise.getId()).orElseThrow();

        // Check that repository URIs are set on the exercise
        assertThat(freshExercise.getTemplateRepositoryUri()).as("Template repository URI should be set").isNotNull().isNotBlank();
        assertThat(freshExercise.getSolutionRepositoryUri()).as("Solution repository URI should be set").isNotNull().isNotBlank();
        assertThat(freshExercise.getTestRepositoryUri()).as("Test repository URI should be set").isNotNull().isNotBlank();

        // Verify that the LocalVC bare repositories exist on disk
        verifyLocalVcRepositoryExists(freshExercise.getTemplateRepositoryUri(), "template");
        verifyLocalVcRepositoryExists(freshExercise.getSolutionRepositoryUri(), "solution");
        verifyLocalVcRepositoryExists(freshExercise.getTestRepositoryUri(), "test");

        log.info("All repository URIs verified for exercise {}: template={}, solution={}, test={}", freshExercise.getId(), freshExercise.getTemplateRepositoryUri(),
                freshExercise.getSolutionRepositoryUri(), freshExercise.getTestRepositoryUri());
    }

    /**
     * Verifies that a LocalVC repository exists at the path derived from the given URI.
     *
     * @param repositoryUri the repository URI
     * @param repoType      the type of repository (for error messages)
     */
    private void verifyLocalVcRepositoryExists(String repositoryUri, String repoType) {
        try {
            var localVcUri = new de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri(repositoryUri);
            Path repoPath = localVcUri.getLocalRepositoryPath(localVCBasePath);
            assertThat(Files.exists(repoPath)).as("LocalVC %s repository should exist at %s", repoType, repoPath).isTrue();
            assertThat(Files.exists(repoPath.resolve("HEAD"))).as("LocalVC %s repository should have HEAD file", repoType).isTrue();
        }
        catch (Exception e) {
            fail("Failed to verify %s repository URI %s: %s", repoType, repositoryUri, e.getMessage());
        }
    }

    private void generateProgrammingExerciseWithProblemStatementNullForExport() {
        exercise.setProblemStatement(null);
        // Use saveAndFlush to ensure data is committed before the HTTP request
        exercise = saveWithBuildConfig(exercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);
        exercise = programmingExerciseParticipationUtilService.addTemplateParticipationForProgrammingExercise(exercise);
        exercise = programmingExerciseParticipationUtilService.addSolutionParticipationForProgrammingExercise(exercise);
        exercise = programmingExerciseRepository.findWithTemplateAndSolutionParticipationById(exercise.getId()).orElseThrow();

        // Explicitly set the repository URIs to match where setupRepositories created the bare repos.
        // This ensures consistency between the participation URIs and the actual repo locations.
        String projectKey = exercise.getProjectKey();
        String templateRepositorySlug = projectKey.toLowerCase(Locale.ROOT) + "-exercise";
        String solutionRepositorySlug = projectKey.toLowerCase(Locale.ROOT) + "-solution";
        String testsRepositorySlug = projectKey.toLowerCase(Locale.ROOT) + "-tests";

        var templateParticipation = exercise.getTemplateParticipation();
        templateParticipation.setRepositoryUri(localVCLocalCITestService.buildLocalVCUri(null, null, projectKey, templateRepositorySlug));
        templateProgrammingExerciseParticipationRepository.saveAndFlush(templateParticipation);

        var solutionParticipation = exercise.getSolutionParticipation();
        solutionParticipation.setRepositoryUri(localVCLocalCITestService.buildLocalVCUri(null, null, projectKey, solutionRepositorySlug));
        solutionProgrammingExerciseParticipationRepository.saveAndFlush(solutionParticipation);

        exercise.setTestRepositoryUri(localVCLocalCITestService.buildLocalVCUri(null, null, projectKey, testsRepositorySlug));
        exercise = saveWithBuildConfig(exercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);
    }

    private void generateProgrammingExerciseForExport() throws IOException {
        generateProgrammingExerciseForExport(false, false);
    }

    private void generateProgrammingExerciseForExport(boolean saveEmbeddedFiles, boolean shouldIncludeBuildPlan) throws IOException {
        String embeddedFileName1 = "Markdown_2023-05-06T16-17-46-410_ad323711.jpg";
        String embeddedFileName2 = "Markdown_2023-05-06T16-17-46-822_b921f475.jpg";
        exercise.setProblemStatement("""
                Problem statement
                ![mountain.jpg](/api/core/files/markdown/%s)
                <img src="/api/core/files/markdown/%s" width="400">
                """.formatted(embeddedFileName1, embeddedFileName2));
        if (saveEmbeddedFiles) {
            FileUtils.copyToFile(new ClassPathResource("test-data/repository-export/" + embeddedFileName1).getInputStream(),
                    FilePathConverter.getMarkdownFilePath().resolve(embeddedFileName1).toFile());
            FileUtils.copyToFile(new ClassPathResource("test-data/repository-export/" + embeddedFileName2).getInputStream(),
                    FilePathConverter.getMarkdownFilePath().resolve(embeddedFileName2).toFile());
        }
        // Use saveAndFlush to ensure data is committed before the HTTP request
        exercise = saveWithBuildConfig(exercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);
        if (shouldIncludeBuildPlan) {
            buildPlanRepository.setBuildPlanForExercise("my build plan", exercise);
        }
        exercise = programmingExerciseParticipationUtilService.addTemplateParticipationForProgrammingExercise(exercise);
        exercise = programmingExerciseParticipationUtilService.addSolutionParticipationForProgrammingExercise(exercise);
        exercise = programmingExerciseRepository.findWithTemplateAndSolutionParticipationById(exercise.getId()).orElseThrow();

        // Explicitly set the repository URIs to match where setupRepositories created the bare repos.
        // This ensures consistency between the participation URIs and the actual repo locations.
        String projectKey = exercise.getProjectKey();
        String templateRepositorySlug = projectKey.toLowerCase(Locale.ROOT) + "-exercise";
        String solutionRepositorySlug = projectKey.toLowerCase(Locale.ROOT) + "-solution";
        String testsRepositorySlug = projectKey.toLowerCase(Locale.ROOT) + "-tests";

        var templateParticipation = exercise.getTemplateParticipation();
        templateParticipation.setRepositoryUri(localVCLocalCITestService.buildLocalVCUri(null, null, projectKey, templateRepositorySlug));
        templateProgrammingExerciseParticipationRepository.saveAndFlush(templateParticipation);

        var solutionParticipation = exercise.getSolutionParticipation();
        solutionParticipation.setRepositoryUri(localVCLocalCITestService.buildLocalVCUri(null, null, projectKey, solutionRepositorySlug));
        solutionProgrammingExerciseParticipationRepository.saveAndFlush(solutionParticipation);

        exercise.setTestRepositoryUri(localVCLocalCITestService.buildLocalVCUri(null, null, projectKey, testsRepositorySlug));
        exercise = saveWithBuildConfig(exercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);
    }

    private void setupMockRepo(LocalVCTestRepository localRepo, RepositoryType repoType, String fileName) throws GitAPIException, IOException {
        createAndCommitDummyFileInLocalRepository(localRepo, fileName);
    }

    // Test
    public void testArchiveCourseWithProgrammingExercise() throws Exception {
        course.setEndDate(ZonedDateTime.now().minusMinutes(4));
        course.setCourseArchivePath(null);
        course.setExercises(Set.of(exercise));
        courseRepository.save(course);

        // Create a programming exercise with solution, template, tests participation and build config
        exercise = saveWithBuildConfig(exercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);
        exercise = programmingExerciseParticipationUtilService.addTemplateParticipationForProgrammingExercise(exercise);
        exercise = programmingExerciseParticipationUtilService.addSolutionParticipationForProgrammingExercise(exercise);
        exercise.setProblemStatement("Lorem Ipsum");
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(exercise);

        // Add student participation
        exercise = programmingExerciseRepository.findWithTemplateAndSolutionParticipationById(exercise.getId()).orElseThrow();
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, userPrefix + STUDENT_LOGIN);

        createAndCommitDummyFileInLocalRepository(studentRepo, "HelloWorld.java");
        createAndCommitDummyFileInLocalRepository(exerciseRepo, "Template.java");
        createAndCommitDummyFileInLocalRepository(solutionRepo, "Solution.java");
        createAndCommitDummyFileInLocalRepository(testRepo, "Tests.java");

        // Verify that repository URIs are properly set before triggering archive
        verifyExerciseRepositoryUrisAreSet();

        request.put("/api/course/courses/" + course.getId() + "/archive", null, HttpStatus.OK);
        await().until(() -> courseRepository.findById(course.getId()).orElseThrow().getCourseArchivePath() != null);

        var updatedCourse = courseRepository.findByIdElseThrow(course.getId());
        assertThat(updatedCourse.getCourseArchivePath()).isNotEmpty();
        // extract archive content and check that all expected files exist.
        Path courseArchivePath = courseArchivesDirPath.resolve(updatedCourse.getCourseArchivePath());
        Path extractedArchiveDir = zipFileTestUtilService.extractZipFileRecursively(courseArchivePath.toString());
        try (var files = Files.walk(extractedArchiveDir)) {
            assertThat(files).map(Path::getFileName).anyMatch((filename) -> filename.toString().matches(".*-exercise"))
                    .anyMatch((filename) -> filename.toString().matches(".*-solution")).anyMatch((filename) -> filename.toString().matches(".*-tests"))
                    .anyMatch((filename) -> filename.toString().matches(EXPORTED_EXERCISE_PROBLEM_STATEMENT_FILE_PREFIX + ".*.md"))
                    .anyMatch((filename) -> filename.toString().matches(EXPORTED_EXERCISE_DETAILS_FILE_PREFIX + ".*.json"))
                    .anyMatch((filename) -> filename.toString().matches(".*student1"));
        }
    }

    // TEST - Validates that course export continues gracefully when one participation repo is missing/corrupted
    public void testExportCourseCannotExportSingleParticipationMissingRepo() throws Exception {
        createCourseWithProgrammingExerciseAndParticipationWithFiles();
        testExportCourseWithFaultyParticipationCannotGetOrCheckoutRepository();
    }

    private void testExportCourseWithFaultyParticipationCannotGetOrCheckoutRepository() throws IOException, GitAPIException {
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, userPrefix + "student2");

        // Delete the LocalVC bare repository to trigger real checkout failure (instead of mocking)
        // This tests that the export service gracefully handles missing/broken repos and continues with others
        RepositoryExportTestUtil.deleteStudentBareRepo(participation.getProgrammingExercise(), userPrefix + "student2", localVCBasePath);

        course = courseRepository.findByIdWithExercisesAndExerciseDetailsAndLecturesElseThrow(course.getId());
        List<String> errors = new ArrayList<>();
        var optionalExportedCourse = courseExamExportService.exportCourseForArchive(course, courseArchivesDirPath, errors, Map.of());
        assertThat(optionalExportedCourse).isPresent();

        // Extract the archive
        Path archivePath = optionalExportedCourse.get();
        Path extractedArchiveDir = zipFileTestUtilService.extractZipFileRecursively(archivePath.toString());

        // Check that the dummy files we created exist in the archive
        try (var files = Files.walk(extractedArchiveDir)) {
            var filenames = files.filter(Files::isRegularFile).map(Path::getFileName).toList();
            assertThat(filenames).contains(Path.of("Template.java"), Path.of("Solution.java"), Path.of("Tests.java"), Path.of("HelloWorld.java"));
        }

        RepositoryExportTestUtil.safeDeleteDirectory(extractedArchiveDir);
        FileUtils.delete(archivePath.toFile());
    }

    private void createCourseWithProgrammingExerciseAndParticipationWithFiles() throws GitAPIException, IOException {
        course.setEndDate(ZonedDateTime.now().minusMinutes(4));
        course.setCourseArchivePath(null);
        course.setExercises(Set.of(exercise));
        course = courseRepository.save(course);

        // Create a programming exercise with solution, template, and tests participations
        exercise = saveWithBuildConfig(exercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);
        exercise = programmingExerciseParticipationUtilService.addTemplateParticipationForProgrammingExercise(exercise);
        exercise = programmingExerciseParticipationUtilService.addSolutionParticipationForProgrammingExercise(exercise);
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(exercise);

        // Add student participation
        exercise = programmingExerciseRepository.findWithTemplateAndSolutionParticipationById(exercise.getId()).orElseThrow();
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, userPrefix + STUDENT_LOGIN);

        createAndCommitDummyFileInLocalRepository(studentRepo, "HelloWorld.java");
        createAndCommitDummyFileInLocalRepository(exerciseRepo, "Template.java");
        createAndCommitDummyFileInLocalRepository(solutionRepo, "Solution.java");
        createAndCommitDummyFileInLocalRepository(testRepo, "Tests.java");
    }

    public List<StudentExam> prepareStudentExamsForConduction(String testPrefix, ZonedDateTime examVisibleDate, ZonedDateTime examStartDate, ZonedDateTime examEndDate,
            Set<User> registeredStudents, List<LocalVCTestRepository> studentRepos) throws Exception {

        final var course = courseUtilService.addEnrolledEmptyCourse(testPrefix);
        var exam = examUtilService.addExam(course, examVisibleDate, examStartDate, examEndDate);
        exam = examUtilService.addExerciseGroupsAndExercisesToExam(exam, true);

        // register users
        Set<ExamUser> registeredExamUsers = new HashSet<>();
        exam = examTestRepository.save(exam);
        for (var user : registeredStudents) {
            var registeredExamUser = new ExamUser();
            registeredExamUser.setUser(user);
            registeredExamUser.setExam(exam);
            registeredExamUser = examUserRepository.save(registeredExamUser);
            exam.addExamUser(registeredExamUser);
            registeredExamUsers.add(registeredExamUser);
        }
        exam.setExamUsers(registeredExamUsers);
        exam.setNumberOfExercisesInExam(exam.getExerciseGroups().size());
        exam.setRandomizeExerciseOrder(false);
        exam.setNumberOfCorrectionRoundsInExam(2);
        exam = examTestRepository.save(exam);

        // generate individual student exams (the endpoint now returns a slim, exam-masked projection)
        List<StudentExamDTO> generatedStudentExams = request.postListWithResponseBody("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/generate-student-exams",
                Optional.empty(), StudentExamDTO.class, HttpStatus.OK);
        assertThat(generatedStudentExams).hasSize(exam.getExamUsers().size());
        assertThat(studentExamRepository.findByExamId(exam.getId())).hasSize(registeredStudents.size());
        // Re-fetch the managed student exams (with exercises; exam + user are eager) so callers can read the full graph.
        List<StudentExam> studentExams = studentExamRepository.findAllWithExercisesByExamId(exam.getId()).stream().sorted(Comparator.comparing(StudentExam::getId))
                .collect(Collectors.toCollection(ArrayList::new));

        // start exercises
        Set<Long> peIds = exam.getExerciseGroups().get(6).getExercises().stream().map(Exercise::getId).collect(Collectors.toSet());
        List<ProgrammingExercise> programmingExercises = programmingExerciseTestRepository.findAllWithTemplateAndSolutionParticipationByIdIn(peIds);
        exam.getExerciseGroups().get(6).setExercises(new HashSet<>(programmingExercises));

        for (var exercise : programmingExercises) {
            setupRepositories(exercise);
        }

        for (var programmingExercise : programmingExercises) {
            for (var user : registeredStudents) {
                mockDelegate.mockConnectorRequestsForStartParticipation(programmingExercise, user.getParticipantIdentifier(), Set.of(user), true);
            }
        }

        int noGeneratedParticipations = ExamPrepareExercisesTestUtil.prepareExerciseStart(request, exam, course);
        assertThat(noGeneratedParticipations).as("for each of the %d students there should be %d exercises", registeredStudents.size(), exam.getExerciseGroups().size())
                .isEqualTo(registeredStudents.size() * exam.getExerciseGroups().size());

        mockDelegate.resetMockProvider();

        return studentExams;
    }

    /**
     * Creates a dummy file in the repository and commits it locally
     * without pushing it.
     *
     * @param localRepository the repository
     * @param filename        the file to create
     * @throws IOException     when the file cannot be created
     * @throws GitAPIException when git can't add or commit the file
     */
    private void createAndCommitDummyFileInLocalRepository(LocalVCTestRepository localRepository, String filename) throws IOException, GitAPIException {
        var file = Path.of(localRepository.workingCopyPath().toString(), filename);
        if (!Files.exists(file)) {
            Files.createFile(file);
        }
        localRepository.workingCopy().add().addFilepattern(file.getFileName().toString()).call();
        GitService.commit(localRepository.workingCopy()).setMessage("Added testfile").call();
        localRepository.workingCopy().push().setRemote("origin").call();

        // Wait for the bare repository to be fully ready for cloning
        // This prevents race conditions on slow CI systems where the export service
        // might try to clone the repo before it's fully written to disk
        waitForBareRepositoryReady(localRepository);
    }

    /**
     * Waits for a bare repository to be fully ready for cloning operations.
     * This addresses flaky test failures caused by race conditions where the export service
     * tries to clone a repository immediately after a push, but the repository files
     * aren't fully flushed to disk yet on slow CI systems.
     *
     * @param localRepository the local repository whose bare repo should be verified
     */
    private void waitForBareRepositoryReady(LocalVCTestRepository localRepository) {
        await().atMost(60, TimeUnit.SECONDS).pollInterval(100, TimeUnit.MILLISECONDS).until(() -> {
            try {
                // Try to open the bare repository and resolve HEAD
                // This verifies the repo is accessible and has a valid HEAD reference
                try (Git git = Git.open(localRepository.bareRepositoryPath().toFile())) {
                    var headRef = git.getRepository().resolve("HEAD");
                    if (headRef == null) {
                        log.debug("Bare repository HEAD is null, waiting...");
                        return false;
                    }
                    // Verify we can read the commit object
                    try (var revWalk = new org.eclipse.jgit.revwalk.RevWalk(git.getRepository())) {
                        revWalk.parseCommit(headRef);
                    }
                    return true;
                }
            }
            catch (Exception e) {
                log.debug("Bare repository not ready yet: {}", e.getMessage());
                return false;
            }
        });
    }

    // Test
    public void testDownloadCourseArchiveAsInstructor() throws Exception {
        // Archive the course and wait until it's complete
        testArchiveCourseWithProgrammingExercise();

        // Download the archive
        var archive = request.getFile("/api/course/courses/" + course.getId() + "/download-archive", HttpStatus.OK, new LinkedMultiValueMap<>());
        assertThat(archive).isNotNull();
        assertThat(archive).exists();

        // Extract the archive
        Path extractedArchiveDir = zipFileTestUtilService.extractZipFileRecursively(archive.getAbsolutePath());

        // Check that the dummy files that exist by default in a local repository exist in the archive
        try (var files = Files.walk(extractedArchiveDir)) {
            var filenames = files.filter(Files::isRegularFile).map(Path::getFileName).map(Path::toString).toList();
            assertThat(filenames).contains("report.csv", "exportErrors.txt");
            assertThat(filenames).anyMatch(name -> name.startsWith("Exercise-Details-") && name.endsWith(".json"));
            assertThat(filenames).anyMatch(name -> name.startsWith("Problem-Statement-") && name.endsWith(".md"));
            assertThat(filenames).anyMatch(name -> name.endsWith("-exercise.zip"));
            assertThat(filenames).anyMatch(name -> name.endsWith("-solution.zip"));
            assertThat(filenames).anyMatch(name -> name.endsWith("-tests.zip"));
        }

        RepositoryExportTestUtil.safeDeleteDirectory(extractedArchiveDir);
        FileUtils.delete(archive);
    }

    private ProgrammingExerciseStudentParticipation createStudentParticipationWithSubmission(ExerciseMode exerciseMode) {
        setupCourseWithProgrammingExercise(exerciseMode);
        User user = userRepo.findOneByLogin(userPrefix + STUDENT_LOGIN).orElseThrow();

        ProgrammingExerciseStudentParticipation participation;
        if (exerciseMode == TEAM) {
            var team = setupTeam(user);
            participation = participationUtilService.addTeamParticipationForProgrammingExercise(exercise, team);
            // prepare for the mock scenario, so that the empty commit will work properly
            var localVCRepositoryUri = new LocalVCRepositoryUri(repositoryUriOf(studentTeamRepo)).getURI().toString();
            participation.setRepositoryUri(localVCRepositoryUri);
        }
        else {
            participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, user.getParticipantIdentifier());
            // prepare for the mock scenario, so that the empty commit will work properly
            var localVCRepositoryUri = new LocalVCRepositoryUri(repositoryUriOf(studentRepo)).getURI().toString();
            participation.setRepositoryUri(localVCRepositoryUri);
        }

        ProgrammingSubmission submission = new ProgrammingSubmission();
        submission.setSubmissionDate(ZonedDateTime.now().minusMinutes(4));
        submission.setSubmitted(true);
        submission.setCommitHash(TestConstants.COMMIT_HASH_STRING);
        submission.setType(SubmissionType.MANUAL);
        participationUtilService.addSubmission(participation, submission);

        return participation;
    }

    @NonNull
    private Team setupTeam(User user) {
        // create a team for the user (necessary condition before starting an exercise)
        Set<User> students = Set.of(user);
        Team team = new Team().name("Team 1").shortName(userPrefix + TEAM_SHORT_NAME).exercise(exercise).students(students);
        team = teamRepository.save(exercise, team);
        assertThat(team.getStudents()).as("Student was correctly added to team").hasSize(1);
        return team;
    }

    // TEST
    public void repositoryAccessIsAdded_whenStudentIsAddedToTeam() throws Exception {
        setupTeamExercise();

        // Create a team with students
        Set<User> students = new HashSet<>(userRepo.findAllByUserPrefix(userPrefix + "student"));
        Team team = new Team().name("Team 1").shortName(userPrefix + TEAM_SHORT_NAME).exercise(exercise).students(students);
        team = teamRepository.save(exercise, team);

        assertThat(team.getStudents()).as("Students were correctly added to team").hasSize(NUMBER_OF_STUDENTS).hasSameSizeAs(students);

        mockDelegate.mockConnectorRequestsForStartParticipation(exercise, team.getParticipantIdentifier(), team.getStudents(), true);

        // Add a new student to the team
        User newStudent = userUtilService.generateAndSaveActivatedUsers(userPrefix + "new-student", Set.of(new Authority(Role.STUDENT.getAuthority())), 1).getFirst();
        newStudent = userRepo.save(newStudent);
        userUtilService.enrollUserInCourse(newStudent, course, CourseRole.STUDENT);
        team.addStudents(newStudent);

        // Start participation with original team
        participationService.startExercise(exercise, team, false);

        // Update team with new student after participation has already started
        Team serverTeam = request.putWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/teams/" + team.getId(), team, Team.class, HttpStatus.OK);
        assertThat(serverTeam.getStudents()).as("Team students were updated correctly").hasSize(NUMBER_OF_STUDENTS + 1); // new student was added
    }

    // TEST
    public void repositoryAccessIsRemoved_whenStudentIsRemovedFromTeam() throws Exception {
        setupTeamExercise();

        // Create a team with students
        Set<User> students = new HashSet<>(userRepo.findAllByUserPrefix(userPrefix + "student"));
        Team team = new Team().name("Team 1").shortName(userPrefix + TEAM_SHORT_NAME).exercise(exercise).students(students);
        team = teamRepository.save(exercise, team);

        assertThat(team.getStudents()).as("Students were correctly added to team").hasSize(NUMBER_OF_STUDENTS).hasSameSizeAs(students);

        mockDelegate.mockConnectorRequestsForStartParticipation(exercise, team.getParticipantIdentifier(), team.getStudents(), true);

        // Remove the first student from the team
        User firstStudent = students.iterator().next();
        team.removeStudents(firstStudent);

        // Start participation with original team
        participationService.startExercise(exercise, team, false);

        // Update team with removed student
        Team serverTeam = request.putWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/teams/" + team.getId(), team, Team.class, HttpStatus.OK);
        assertThat(serverTeam.getStudents()).as("Team students were updated correctly").hasSize(NUMBER_OF_STUDENTS - 1); // first student was removed
    }

    // TEST
    public void copyRepository_testNotCreatedError() throws Exception {
        Team team = setupTeamForBadRequestForStartExercise();
        deleteTeamRepository(team);

        // Start participation
        assertThatExceptionOfType(VersionControlException.class).isThrownBy(() -> participationService.startExercise(exercise, team, false))
                .matches(exception -> !exception.getMessage().isEmpty());
    }

    /**
     * Removes the team's repository, which the shared setup pre-creates on disk (setupParticipantRepository).
     * <p>
     * Tests that make the repository copy fail have to model a NEW participation whose repository is created for the first time, so the target repository must not exist
     * beforehand. Otherwise starting the exercise hands back the repository that is already there and never reaches the copy at all.
     */
    private void deleteTeamRepository(Team team) throws Exception {
        RepositoryExportTestUtil.deleteStudentBareRepo(exercise, team.getShortName(), localVCBasePath);
        String teamRepoSlug = exercise.getProjectKey().toLowerCase(Locale.ROOT) + "-" + (userPrefix + TEAM_SHORT_NAME).toLowerCase(Locale.ROOT);
        versionControlService.deleteRepository(versionControlService.getCloneRepositoryUri(exercise.getProjectKey(), teamRepoSlug));
    }

    // TEST
    public void copyRepository_selfHealsBrokenTargetRepository(boolean unborn) throws Exception {
        Team team = setupTeamForBadRequestForStartExercise();

        // Replace the healthy team repository created by the shared setup with a broken one
        String teamRepoSlug = exercise.getProjectKey().toLowerCase(Locale.ROOT) + "-" + (userPrefix + TEAM_SHORT_NAME).toLowerCase(Locale.ROOT);
        LocalVCRepositoryUri targetRepoUri = versionControlService.getCloneRepositoryUri(exercise.getProjectKey(), teamRepoSlug);
        versionControlService.deleteRepository(targetRepoUri);
        Path targetPath = targetRepoUri.getLocalRepositoryPath(localVCBasePath);
        if (unborn) {
            // an unborn bare repository: created, but it never received its initial branch (e.g. after a failed ref update)
            Git.init().setDirectory(targetPath.toFile()).setBare(true).call().close();
        }
        else {
            // a corrupt skeleton as left behind by a partially failed deletion: directories without HEAD or config
            Files.createDirectories(targetPath.resolve("refs").resolve("heads"));
            Files.createDirectories(targetPath.resolve("objects"));
        }

        mockDelegate.mockConnectorRequestsForStartParticipation(exercise, team.getParticipantIdentifier(), team.getStudents(), true);

        // Starting the exercise must replace the broken repository instead of failing on it forever
        var participation = participationService.startExercise(exercise, team, false);

        assertThat(participation.getInitializationState()).isEqualTo(InitializationState.INITIALIZED);
        try (Repository targetRepository = new FileRepositoryBuilder().setBare().setGitDir(targetPath.toFile()).setMustExist(true).build()) {
            assertThat(targetRepository.getRefDatabase().getRefsByPrefix(Constants.R_HEADS)).as("the broken repository should have been recreated with the default branch")
                    .isNotEmpty();
        }
    }

    // TEST
    public void copyRepository_withAHealthyExistingTarget_reusesIt() throws Exception {
        Team team = setupTeamForBadRequestForStartExercise();

        // The shared setup pre-creates a healthy team repository (with an initial commit). Starting the exercise when the repository is already there has to hand that
        // repository back rather than copy over it: that is both the recovery path of a start that failed after the copy, and what the request that loses a race on the
        // "Start exercise" button runs into (issue #13870).
        String teamRepoSlug = exercise.getProjectKey().toLowerCase(Locale.ROOT) + "-" + (userPrefix + TEAM_SHORT_NAME).toLowerCase(Locale.ROOT);
        LocalVCRepositoryUri targetRepoUri = versionControlService.getCloneRepositoryUri(exercise.getProjectKey(), teamRepoSlug);
        Path targetPath = targetRepoUri.getLocalRepositoryPath(localVCBasePath);
        assertThat(targetPath).as("precondition: the target repository exists before the copy").exists();

        mockDelegate.mockConnectorRequestsForStartParticipation(exercise, team.getParticipantIdentifier(), team.getStudents(), true);

        var participation = participationService.startExercise(exercise, team, false);

        assertThat(participation.getInitializationState()).isEqualTo(InitializationState.INITIALIZED);
        try (Repository targetRepository = new FileRepositoryBuilder().setBare().setGitDir(targetPath.toFile()).setMustExist(true).build()) {
            assertThat(targetRepository.getRefDatabase().getRefsByPrefix(Constants.R_HEADS)).as("the repository that was already there is kept as it is").isNotEmpty();
        }
    }

    @NonNull
    private Team setupTeamForBadRequestForStartExercise() {
        setupTeamExercise();

        // Create a team with students
        var student1 = userUtilService.getUserByLogin(userPrefix + "student1");
        Team team = new Team().name("Team 1").shortName(userPrefix + TEAM_SHORT_NAME).exercise(exercise).students(Set.of(student1));
        team = teamRepository.save(exercise, team);

        assertThat(team.getStudents()).as("Student1 was correctly added to team").hasSize(1);

        return team;
    }

    /**
     * Stores an exercise together with a build configuration. The exercise does not carry it - the configuration is a
     * row of its own that names the exercise - so it is written once the exercise exists, unless it already has one.
     *
     * @param programmingExercise the exercise to store
     * @return the stored exercise
     */
    private ProgrammingExercise saveWithBuildConfig(ProgrammingExercise programmingExercise) {
        var savedExercise = programmingExerciseRepository.saveAndFlush(programmingExercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(savedExercise);
        return savedExercise;
    }

    private void setupTeamExercise() {
        exercise.setMode(TEAM);
        exercise = saveWithBuildConfig(exercise);
        programmingExerciseParticipationUtilService.addTemplateParticipationForProgrammingExercise(exercise);
        programmingExerciseParticipationUtilService.addSolutionParticipationForProgrammingExercise(exercise);
    }

    // TEST
    public void configureRepository_testBadRequestError() throws Exception {
        Team team = setupTeamForBadRequestForStartExercise();
        deleteTeamRepository(team);

        // Start participation
        assertThatExceptionOfType(VersionControlException.class).isThrownBy(() -> participationService.startExercise(exercise, team, false))
                .matches(exception -> !exception.getMessage().isEmpty());

    }

    // TEST
    public void automaticCleanupBuildPlans() throws Exception {
        String testPrefix = "cleanup";
        userUtilService.addUsers(userPrefix + testPrefix, 12, 0, 0, 0);

        // this is needed so that the participations that are currently in the repository get ignored by findAllWithBuildPlanIdWithResults().
        // Otherwise participations with an unexpected buildPlanId are retrieved when calling cleanupBuildPlansOnContinuousIntegrationServer() below
        programmingExerciseParticipationTestRepository.updateBuildPlanIdOfAll(null);

        exercise = saveWithBuildConfig(exercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);
        examExercise = programmingExerciseRepository.save(examExercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(examExercise);

        var exercise2 = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(5), ZonedDateTime.now().minusDays(4), course);
        exercise2.setBuildAndTestStudentSubmissionsAfterDueDate(ZonedDateTime.now().plusDays(1));
        exercise2 = programmingExerciseRepository.save(exercise2);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise2);

        var exercise3 = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(5), ZonedDateTime.now().minusDays(4), course);
        exercise3.setBuildAndTestStudentSubmissionsAfterDueDate(ZonedDateTime.now().minusDays(3));
        exercise3 = programmingExerciseRepository.save(exercise3);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise3);

        var exercise4 = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(5), ZonedDateTime.now().minusDays(4), course);
        exercise4 = programmingExerciseRepository.save(exercise4);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise4);

        // Note participationXa will always be cleaned up, while participationXb will NOT be cleaned up

        // SuccessfulLatestResultAfter1Days
        var participation1a = createProgrammingParticipationWithSubmissionAndResult(exercise, testPrefix + "student1", 100D, ZonedDateTime.now().minusDays(2), true);
        var participation1b = createProgrammingParticipationWithSubmissionAndResult(exercise, testPrefix + "student2", 100D, ZonedDateTime.now().minusHours(6), true);
        // UnsuccessfulLatestResultAfter5Days
        var participation2a = createProgrammingParticipationWithSubmissionAndResult(exercise, testPrefix + "student3", 80D, ZonedDateTime.now().minusDays(6), true);
        var participation2b = createProgrammingParticipationWithSubmissionAndResult(exercise, testPrefix + "student4", 80D, ZonedDateTime.now().minusDays(4), true);
        // NoResultAfter3Days
        var participation3a = createProgrammingParticipationWithSubmissionAndResult(exercise, testPrefix + "student5", 80D, ZonedDateTime.now().minusDays(6), false);
        participation3a.setInitializationDate(ZonedDateTime.now().minusDays(4));
        var participation3b = createProgrammingParticipationWithSubmissionAndResult(exercise, testPrefix + "student6", 80D, ZonedDateTime.now().minusDays(6), false);
        participation3b.setInitializationDate(ZonedDateTime.now().minusDays(2));

        var participation4b = createProgrammingParticipationWithSubmissionAndResult(examExercise, testPrefix + "student7", 80D, ZonedDateTime.now().minusDays(6), false);
        var participation5b = createProgrammingParticipationWithSubmissionAndResult(examExercise, testPrefix + "student8", 80D, ZonedDateTime.now().minusDays(6), false);
        participation5b.setBuildPlanId(null);

        var participation6b = createProgrammingParticipationWithSubmissionAndResult(examExercise, testPrefix + "student9", 80D, ZonedDateTime.now().minusDays(6), false);
        participation6b.setParticipant(null);

        var participation7a = createProgrammingParticipationWithSubmissionAndResult(exercise3, testPrefix + "student10", 80D, ZonedDateTime.now().minusDays(4), true);
        var participation7b = createProgrammingParticipationWithSubmissionAndResult(exercise2, testPrefix + "student11", 80D, ZonedDateTime.now().minusDays(4), true);

        var participation8a = createProgrammingParticipationWithSubmissionAndResult(exercise4, testPrefix + "student12", 100D, ZonedDateTime.now().minusDays(6), true);

        programmingExerciseStudentParticipationRepository.saveAll(Set.of(participation3a, participation3b, participation5b, participation6b));
        await().untilAsserted(
                () -> assertThat(programmingExerciseStudentParticipationRepository.findAllWithBuildPlanIdWithResults()).containsExactlyInAnyOrderElementsOf(List.of(participation1a,
                        participation1b, participation2a, participation2b, participation3a, participation3b, participation4b, participation7a, participation7b, participation8a)));

        mockDelegate.mockDeleteBuildPlan(exercise.getProjectKey(), exercise.getProjectKey() + "-" + participation1a.getParticipantIdentifier().toUpperCase(Locale.ROOT), false);
        mockDelegate.mockDeleteBuildPlan(exercise.getProjectKey(), exercise.getProjectKey() + "-" + participation2a.getParticipantIdentifier().toUpperCase(Locale.ROOT), false);
        mockDelegate.mockDeleteBuildPlan(exercise.getProjectKey(), exercise.getProjectKey() + "-" + participation3a.getParticipantIdentifier().toUpperCase(Locale.ROOT), false);
        mockDelegate.mockDeleteBuildPlan(exercise3.getProjectKey(), exercise3.getProjectKey() + "-" + participation7a.getParticipantIdentifier().toUpperCase(Locale.ROOT), false);
        mockDelegate.mockDeleteBuildPlan(exercise4.getProjectKey(), exercise4.getProjectKey() + "-" + participation8a.getParticipantIdentifier().toUpperCase(Locale.ROOT), false);

        automaticProgrammingExerciseCleanupService.cleanup(); // this call won't do it, because of the missing profile, we execute it anyway to cover at least some code
        automaticProgrammingExerciseCleanupService.cleanupBuildPlansOnContinuousIntegrationServer();

        assertThat(programmingExerciseStudentParticipationRepository.findByIdElseThrow(participation1a.getId()).getBuildPlanId()).isNull();
        assertThat(programmingExerciseStudentParticipationRepository.findByIdElseThrow(participation1b.getId()).getBuildPlanId()).isNotNull();

        assertThat(programmingExerciseStudentParticipationRepository.findByIdElseThrow(participation2a.getId()).getBuildPlanId()).isNull();
        assertThat(programmingExerciseStudentParticipationRepository.findByIdElseThrow(participation2b.getId()).getBuildPlanId()).isNotNull();

        assertThat(programmingExerciseStudentParticipationRepository.findByIdElseThrow(participation3a.getId()).getBuildPlanId()).isNull();
        assertThat(programmingExerciseStudentParticipationRepository.findByIdElseThrow(participation3b.getId()).getBuildPlanId()).isNotNull();

        assertThat(programmingExerciseStudentParticipationRepository.findByIdElseThrow(participation4b.getId()).getBuildPlanId()).isNotNull();
        assertThat(programmingExerciseStudentParticipationRepository.findByIdElseThrow(participation5b.getId()).getBuildPlanId()).isNull(); // was already null before
        assertThat(programmingExerciseStudentParticipationRepository.findByIdElseThrow(participation6b.getId()).getBuildPlanId()).isNotNull();

        assertThat(programmingExerciseStudentParticipationRepository.findByIdElseThrow(participation7a.getId()).getBuildPlanId()).isNull();
        assertThat(programmingExerciseStudentParticipationRepository.findByIdElseThrow(participation7b.getId()).getBuildPlanId()).isNotNull();

        assertThat(programmingExerciseStudentParticipationRepository.findByIdElseThrow(participation8a.getId()).getBuildPlanId()).isNull();
    }

    private ProgrammingExerciseStudentParticipation createProgrammingParticipationWithSubmissionAndResult(ProgrammingExercise exercise, String studentLogin, double score,
            ZonedDateTime submissionDate, boolean withResult) {
        var programmingSubmission = ParticipationFactory.generateProgrammingSubmission(true, "abcde", SubmissionType.MANUAL);
        programmingSubmission = programmingExerciseUtilService.addProgrammingSubmission(exercise, programmingSubmission, userPrefix + studentLogin);
        if (withResult) {
            participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, submissionDate, programmingSubmission, score >= 100D, true, 100D);
        }
        return (ProgrammingExerciseStudentParticipation) programmingSubmission.getParticipation();
    }

    // TEST
    public void automaticCleanupGitRepositories() {
        var startDate = ZonedDateTime.now().minusWeeks(15L);
        var endDate = startDate.plusDays(5L);
        exercise.setReleaseDate(startDate);
        exercise.setDueDate(endDate);
        exercise = saveWithBuildConfig(exercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);
        exercise.getCourseViaExerciseGroupOrCourseMember().setStartDate(startDate);
        exercise.getCourseViaExerciseGroupOrCourseMember().setEndDate(endDate);
        courseRepository.save(exercise.getCourseViaExerciseGroupOrCourseMember());

        examExercise = programmingExerciseRepository.save(examExercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(examExercise);
        examExercise.getExerciseGroup().getExam().setStartDate(startDate);
        examExercise.getExerciseGroup().getExam().setEndDate(endDate);
        examTestRepository.save(examExercise.getExerciseGroup().getExam());

        var createdExercise = programmingExerciseRepository.findById(exercise.getId());
        assertThat(createdExercise).isPresent();
        var createdExamExercise = programmingExerciseRepository.findById(examExercise.getId());
        assertThat(createdExamExercise).isPresent();

        createProgrammingParticipationWithSubmissionAndResult(exercise, "student1", 100D, ZonedDateTime.now().minusDays(2L), false);
        createProgrammingParticipationWithSubmissionAndResult(exercise, "student2", 80D, ZonedDateTime.now().minusDays(6L), false);

        createProgrammingParticipationWithSubmissionAndResult(examExercise, "student3", 100D, ZonedDateTime.now().minusDays(2L), false);
        createProgrammingParticipationWithSubmissionAndResult(examExercise, "student4", 80D, ZonedDateTime.now().minusDays(6L), false);

        automaticProgrammingExerciseCleanupService.cleanupGitWorkingCopiesOnArtemisServer();
    }

    private void validateProgrammingExercise(ProgrammingExercise generatedExercise) {
        exercise.setId(generatedExercise.getId());
        exerciseUtilService.assertHasPermanentConfigurations(generatedExercise.getId());
        exercise.setTemplateParticipation(generatedExercise.getTemplateParticipation());
        exercise.setSolutionParticipation(generatedExercise.getSolutionParticipation());
        assertThat(exercise).isEqualTo(generatedExercise);
        var templateSubmissions = submissionRepository.findAllByParticipationId(exercise.getTemplateParticipation().getId());
        assertThat(templateSubmissions).hasSize(1);
        Optional<ProgrammingSubmission> templateSubmission = programmingSubmissionRepository.findById(templateSubmissions.getFirst().getId());
        assertThat(templateSubmission.isPresent()).isTrue();
        assertThat(templateSubmission.get().getType()).isEqualTo(SubmissionType.INSTRUCTOR);
        var solutionSubmissions = submissionRepository.findAllByParticipationId(exercise.getSolutionParticipation().getId());
        assertThat(solutionSubmissions).hasSize(1);
        Optional<ProgrammingSubmission> solutionSubmission = programmingSubmissionRepository.findById(solutionSubmissions.getFirst().getId());
        assertThat(solutionSubmission.isPresent()).isTrue();
        assertThat(solutionSubmission.get().getType()).isEqualTo(SubmissionType.INSTRUCTOR);
        assertThat(programmingExerciseRepository.findById(exercise.getId())).isPresent();
    }

    private List<DiffEntry> getChanges(Repository repository, RevCommit commit) throws Exception {
        try (ObjectReader reader = repository.newObjectReader()) {
            CanonicalTreeParser oldTreeIter = new CanonicalTreeParser();
            oldTreeIter.reset(reader, commit.getParents()[0].getTree());
            CanonicalTreeParser newTreeIter = new CanonicalTreeParser();
            newTreeIter.reset(reader, commit.getTree());

            // finally get the list of changed files
            try (Git git = new Git(repository)) {
                List<DiffEntry> diffs = git.diff().setNewTree(newTreeIter).setOldTree(oldTreeIter).call();
                for (DiffEntry entry : diffs) {
                    log.debug("Entry: {}", entry.toString());
                }
                return diffs;
            }
        }
    }

    // TEST
    public void importProgrammingExerciseFromCourseToCourse_exampleSolutionPublicationDate() throws Exception {
        Course course1 = courseUtilService.addEnrolledEmptyCourse(userPrefix);
        Course course2 = courseUtilService.addEnrolledEmptyCourse(userPrefix);

        ProgrammingExercise sourceExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course1, false);
        ProgrammingExercise exerciseToBeImported = ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("ImportTitle", "Imported", sourceExercise, course2);

        exerciseToBeImported.setExampleSolutionPublicationDate(sourceExercise.getDueDate().plusDays(1));

        // Mock requests
        setupSourceRepositories(sourceExercise);
        setupRepositories(exerciseToBeImported);
        mockDelegate.mockConnectorRequestsForImport(sourceExercise, exerciseToBeImported, false, false);
        setupMocksForConsistencyChecksOnImport(sourceExercise);

        ProgrammingExercise newProgrammingExercise = request.postWithResponseBody("/api/programming/programming-exercises/import?sourceExerciseId=" + sourceExercise.getId(),
                exerciseToBeImported, ProgrammingExercise.class, HttpStatus.OK);
        assertThat(newProgrammingExercise.getExampleSolutionPublicationDate()).as("programming example solution publication date was correctly set to null in the response")
                .isNull();

        ProgrammingExercise newProgrammingExerciseFromDatabase = programmingExerciseRepository.findById(newProgrammingExercise.getId()).orElseThrow();
        assertThat(newProgrammingExerciseFromDatabase.getExampleSolutionPublicationDate())
                .as("programming example solution publication date was correctly set to null in the database").isNull();
    }

    // TEST
    public void createProgrammingExercise_setInvalidExampleSolutionPublicationDate_badRequest() throws Exception {
        final var baseTime = ZonedDateTime.now();

        exercise.setAssessmentDueDate(null);

        exercise.setReleaseDate(baseTime.plusHours(1));
        exercise.setDueDate(baseTime.plusHours(3));
        exercise.setExampleSolutionPublicationDate(baseTime.plusHours(2));

        mockDelegate.mockConnectorRequestsForSetup(exercise, false, false, false);

        request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig), ProgrammingExercise.class,
                HttpStatus.BAD_REQUEST);

        exercise.setReleaseDate(baseTime.plusHours(3));
        exercise.setDueDate(null);
        exercise.setExampleSolutionPublicationDate(baseTime.plusHours(2));

        request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig), ProgrammingExercise.class,
                HttpStatus.BAD_REQUEST);

        exercise.setIncludedInOverallScore(IncludedInOverallScore.NOT_INCLUDED);
        exercise.setReleaseDate(baseTime.plusHours(1));
        exercise.setDueDate(baseTime.plusHours(3));
        exercise.setExampleSolutionPublicationDate(baseTime.plusHours(2));

        request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig), ProgrammingExercise.class,
                HttpStatus.BAD_REQUEST);

        exercise.setExampleSolutionPublicationDate(exercise.getDueDate());

        request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig), ProgrammingExercise.class,
                HttpStatus.BAD_REQUEST);

        exercise.setReleaseDate(baseTime.plusHours(1));
        exercise.setDueDate(baseTime.plusHours(2));
        exercise.setAssessmentDueDate(baseTime.plusHours(4));
        exercise.setExampleSolutionPublicationDate(baseTime.plusHours(3));

        request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig), ProgrammingExercise.class,
                HttpStatus.BAD_REQUEST);

        exercise.setExampleSolutionPublicationDate(exercise.getAssessmentDueDate());

        request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig), ProgrammingExercise.class,
                HttpStatus.BAD_REQUEST);
    }

    // TEST
    public void createProgrammingExercise_setValidExampleSolutionPublicationDate() throws Exception {
        final var baseTime = ZonedDateTime.now();

        exercise.setAssessmentDueDate(baseTime.plusHours(3));

        exercise.setReleaseDate(baseTime.plusHours(1));
        exercise.setDueDate(baseTime.plusHours(2));
        var exampleSolutionPublicationDate = baseTime.plusHours(4);
        exercise.setExampleSolutionPublicationDate(exampleSolutionPublicationDate);
        exercise.setChannelName("testchannel-pe");
        mockDelegate.mockConnectorRequestsForSetup(exercise, false, false, false);

        var result = request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig), ProgrammingExercise.class,
                HttpStatus.CREATED);
        assertThat(result.getExampleSolutionPublicationDate()).isCloseTo(exampleSolutionPublicationDate, within(1, ChronoUnit.MILLIS));
    }

    // TEST
    public void createProgrammingExercise_invalidPlagiarismDetectionConfig_badRequest() throws Exception {
        exercise.setChannelName("test-programming-channel");

        var config = new PlagiarismDetectionConfig();
        config.setSimilarityThreshold(-1); // invalid: below 0
        config.setMinimumScore(50);
        config.setMinimumSize(50);
        config.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(7);
        exercise.setPlagiarismDetectionConfig(config);

        mockDelegate.mockConnectorRequestsForSetup(exercise, false, false, false);
        request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig), ProgrammingExercise.class,
                HttpStatus.BAD_REQUEST);

        // Test invalid minimumScore
        config.setSimilarityThreshold(50);
        config.setMinimumScore(101); // invalid: above 100
        request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig), ProgrammingExercise.class,
                HttpStatus.BAD_REQUEST);

        // Test invalid minimumSize
        config.setMinimumScore(50);
        config.setMinimumSize(-1); // invalid: negative
        request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig), ProgrammingExercise.class,
                HttpStatus.BAD_REQUEST);

        // Test invalid response period
        config.setMinimumSize(50);
        config.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(32); // invalid: above 31
        request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(exercise, buildConfig), ProgrammingExercise.class,
                HttpStatus.BAD_REQUEST);
    }

    // TEST
    public void updateProgrammingExercise_invalidPlagiarismDetectionConfig_badRequest() throws Exception {
        exercise = saveWithBuildConfig(exercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(exercise);

        // Test updating with invalid plagiarism config
        var config = new PlagiarismDetectionConfig();
        config.setSimilarityThreshold(101); // invalid: above 100
        config.setMinimumScore(50);
        config.setMinimumSize(50);
        config.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(7);
        exercise.setPlagiarismDetectionConfig(config);

        request.putWithResponseBody("/api/programming/programming-exercises",
                de.tum.cit.aet.artemis.programming.dto.UpdateProgrammingExerciseDTO.of(exercise, programmingExerciseUtilService.buildConfigOf(exercise)), ProgrammingExercise.class,
                HttpStatus.BAD_REQUEST);

        // Test invalid response period lower bound
        config.setSimilarityThreshold(50);
        config.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(6); // invalid: below 7
        request.putWithResponseBody("/api/programming/programming-exercises",
                de.tum.cit.aet.artemis.programming.dto.UpdateProgrammingExerciseDTO.of(exercise, programmingExerciseUtilService.buildConfigOf(exercise)), ProgrammingExercise.class,
                HttpStatus.BAD_REQUEST);
    }

    // TEST
    public void exportSolutionRepository_shouldReturnFileOrForbidden() throws Exception {
        // Test example solution publication date not set.
        exercise.setExampleSolutionPublicationDate(null);
        saveWithBuildConfig(exercise);

        exportStudentRequestedRepository(HttpStatus.FORBIDDEN, false);

        // Test example solution publication date in the past.
        exercise.setExampleSolutionPublicationDate(ZonedDateTime.now().minusHours(1));
        saveWithBuildConfig(exercise);

        String zip = exportStudentRequestedRepository(HttpStatus.OK, false);
        assertThat(zip).isNotNull();

        // Test include tests but not allowed
        exportStudentRequestedRepository(HttpStatus.FORBIDDEN, true);

        // Test include tests
        exercise.setReleaseTestsWithExampleSolution(true);
        saveWithBuildConfig(exercise);

        zip = exportStudentRequestedRepository(HttpStatus.OK, true);
        assertThat(zip).isNotNull();

        // Test example solution publication date in the future.
        exercise.setExampleSolutionPublicationDate(ZonedDateTime.now().plusHours(1));
        saveWithBuildConfig(exercise);

        exportStudentRequestedRepository(HttpStatus.FORBIDDEN, false);
    }

    // TEST
    public void exportExamSolutionRepository_shouldReturnFileOrForbidden() throws Exception {
        Exam exam = examExercise.getExerciseGroup().getExam();
        // the working time of the attempt is over, so that the example solution date alone decides
        exam.setVisibleDate(ZonedDateTime.now().minusHours(6));
        exam.setStartDate(ZonedDateTime.now().minusHours(5));
        exam.setEndDate(ZonedDateTime.now().minusHours(3));
        exam.setWorkingTime(2 * 60 * 60);
        exam = examTestRepository.save(exam);
        examUtilService.addStudentExamWithUser(exam, userRepo.getUser());
        exercise = examExercise;

        // Test example solution publication date not set.
        exam.setExampleSolutionPublicationDate(null);
        examTestRepository.save(exam);

        exportStudentRequestedRepository(HttpStatus.FORBIDDEN, false);

        // Test example solution publication date in the past.
        exam.setExampleSolutionPublicationDate(ZonedDateTime.now().minusHours(1));
        examTestRepository.save(exam);

        String zip = exportStudentRequestedRepository(HttpStatus.OK, false);
        assertThat(zip).isNotNull();

        // Test include tests but not allowed
        exportStudentRequestedRepository(HttpStatus.FORBIDDEN, true);

        // Test include tests
        exercise.setReleaseTestsWithExampleSolution(true);
        saveWithBuildConfig(exercise);

        zip = exportStudentRequestedRepository(HttpStatus.OK, true);
        assertThat(zip).isNotNull();

        // Test example solution publication date in the future.
        exam.setExampleSolutionPublicationDate(ZonedDateTime.now().plusHours(1));
        examTestRepository.save(exam);

        exportStudentRequestedRepository(HttpStatus.FORBIDDEN, false);
    }

    private void setupMocksForConsistencyChecksOnImport(ProgrammingExercise sourceExercise) throws Exception {
        var programmingExercise = programmingExerciseRepository.findWithTemplateAndSolutionParticipationAndAuxiliaryRepositoriesById(sourceExercise.getId()).orElseThrow();
        mockDelegate.mockCheckIfBuildPlanExists(programmingExercise.getProjectKey(), programmingExercise.getTemplateBuildPlanId(), true, false);
        mockDelegate.mockCheckIfBuildPlanExists(programmingExercise.getProjectKey(), programmingExercise.getSolutionBuildPlanId(), true, false);
    }
}
